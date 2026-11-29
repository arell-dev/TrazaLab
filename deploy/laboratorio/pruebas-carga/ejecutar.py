"""Verifica el arranque y los datos sintéticos en una red Docker interna."""

import json
import hashlib
import os
import secrets
import subprocess
import tempfile
import time
import uuid
from pathlib import Path

RAIZ = Path(__file__).resolve().parents[3]
PRUEBAS = Path(__file__).resolve().parent
NOMBRE = "trazalab-ensayo-" + uuid.uuid4().hex[:12]
RED, BASE, APP, CLIENTE = (NOMBRE + sufijo for sufijo in ("-red", "-db", "-app", "-cliente"))
IMAGEN = NOMBRE + ":local"
RECURSOS = []
DESTINO_BASE = "/run/secrets/postgres"
DESTINO_APP = "/run/secrets/trazalab-db"


def docker(*args, entrada=None):
    proceso = subprocess.run(["docker", *args], input=entrada, text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    if proceso.returncode:
        raise RuntimeError("Docker falló en " + args[0] + ".")
    return proceso.stdout.strip()


def esperar(comprobar, segundos):
    limite = time.monotonic() + segundos
    while time.monotonic() < limite:
        if comprobar():
            return
        time.sleep(2)
    raise RuntimeError("Servicio temporal no quedó listo dentro del plazo.")


def disponible(*args, entrada=None):
    try:
        docker(*args, entrada=entrada)
        return True
    except RuntimeError:
        return False


def limpiar():
    pendientes = []
    for tipo, nombre in reversed(RECURSOS):
        try:
            if tipo == "container":
                docker("rm", "-f", nombre)
            elif tipo == "network":
                docker("network", "rm", nombre)
            else:
                docker("image", "rm", nombre)
        except RuntimeError:
            pendientes.append(nombre)
    if pendientes:
        raise RuntimeError("Recursos temporales pendientes: " + ", ".join(pendientes))


def preparar_secretos(temporal):
    raices = Path(temporal)
    clave = secrets.token_urlsafe(24)
    postgres = raices / "postgres"
    aplicacion = raices / "trazalab"
    postgres.mkdir()
    aplicacion.mkdir()
    (postgres / "password").write_text(clave, encoding="utf-8")
    (aplicacion / "spring.datasource.url").write_text(f"jdbc:postgresql://{BASE}:5432/ensayo", encoding="utf-8")
    (aplicacion / "spring.datasource.username").write_text("ensayo", encoding="utf-8")
    (aplicacion / "spring.datasource.password").write_text(clave, encoding="utf-8")
    return postgres, aplicacion


def validar_aislamiento():
    participantes = {BASE: DESTINO_BASE, APP: DESTINO_APP, CLIENTE: None}
    red = json.loads(docker("network", "inspect", RED))[0]
    if not red["Internal"] or set(red["Containers"]) != {docker("inspect", "--format", "{{.Id}}", nombre) for nombre in participantes}:
        raise RuntimeError("La red temporal no está aislada o tiene participantes inesperados.")
    for nombre, destino in participantes.items():
        datos = json.loads(docker("inspect", nombre))[0]
        redes = datos["NetworkSettings"]
        if set(redes["Networks"]) != {RED}:
            raise RuntimeError("Un contenedor temporal tiene una red adicional.")
        if redes["Ports"] and any(redes["Ports"].values()):
            raise RuntimeError("Un contenedor temporal expone puertos.")
        montajes = [(dato["Type"], dato["Destination"], dato["RW"]) for dato in datos["Mounts"]]
        if montajes != ([("bind", destino, False)] if destino else []):
            raise RuntimeError("Un contenedor temporal tiene un montaje inesperado o modificable.")


def principal():
    if not (RAIZ / "target" / "trazalab-0.0.1-SNAPSHOT.jar").is_file():
        raise RuntimeError("Compila primero el JAR con Maven.")
    if os.environ.get("DOCKER_HOST") or os.environ.get("DOCKER_CONTEXT"):
        raise RuntimeError("Quita DOCKER_HOST y DOCKER_CONTEXT para usar únicamente el daemon local.")
    endpoint = docker("context", "inspect", "--format", "{{.Endpoints.docker.Host}}")
    if endpoint not in ("npipe:////./pipe/dockerDesktopLinuxEngine", "npipe:////./pipe/docker_engine", "unix:///var/run/docker.sock"):
        raise RuntimeError("El contexto Docker no apunta a un daemon local admitido.")
    docker("build", "--tag", IMAGEN, str(RAIZ))
    RECURSOS.append(("image", IMAGEN))
    revision = subprocess.run(["git", "-C", str(RAIZ), "rev-parse", "HEAD"], text=True, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
    cambios = subprocess.run(["git", "-C", str(RAIZ), "status", "--porcelain"], text=True, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
    jar = RAIZ / "target" / "trazalab-0.0.1-SNAPSHOT.jar"
    print(json.dumps({"revision_git": revision.stdout.strip() if revision.returncode == 0 else None, "cambios_locales": bool(cambios.stdout) if cambios.returncode == 0 else None, "sha256_jar": hashlib.sha256(jar.read_bytes()).hexdigest(), "imagen_app_id": docker("image", "inspect", "--format", "{{.Id}}", IMAGEN)}))
    docker("network", "create", "--internal", RED)
    RECURSOS.append(("network", RED))
    with tempfile.TemporaryDirectory(prefix="trazalab-carga-") as temporal:
        secreto_db, secreto_app = preparar_secretos(temporal)
        base_id = docker("create", "--name", BASE, "--network", RED,
                         "--tmpfs", "/var/lib/postgresql/data:rw,nosuid,size=512m",
                         "--mount", f"type=bind,source={secreto_db},target={DESTINO_BASE},readonly",
                         "-e", "POSTGRES_USER=ensayo", "-e", "POSTGRES_DB=ensayo",
                         "-e", f"POSTGRES_PASSWORD_FILE={DESTINO_BASE}/password", "postgres:16")
        RECURSOS.append(("container", base_id))
        docker("start", base_id)
        esperar(lambda: disponible("exec", BASE, "pg_isready", "-h", "127.0.0.1", "-U", "ensayo"), 60)
        app_id = docker("create", "--name", APP, "--network", RED,
                        "--mount", f"type=bind,source={secreto_app},target={DESTINO_APP},readonly",
                        "-e", f"SPRING_CONFIG_IMPORT=configtree:{DESTINO_APP}/", IMAGEN)
        RECURSOS.append(("container", app_id))
        docker("start", app_id)
        cliente_id = docker("create", "--name", CLIENTE, "--network", RED, "python:3.12-alpine", "sleep", "600")
        RECURSOS.append(("container", cliente_id))
        docker("start", cliente_id)
        print(json.dumps({"imagen_postgresql_id": docker("inspect", "--format", "{{.Image}}", BASE), "imagen_cliente_id": docker("inspect", "--format", "{{.Image}}", CLIENTE)}))
        validar_aislamiento()
        sondeo = "import sys, urllib.request; urllib.request.urlopen(sys.argv[1], timeout=3).read()"
        esperar(lambda: disponible("exec", CLIENTE, "python", "-c", sondeo, f"http://{APP}:8080/api/health"), 180)
        consulta = "SELECT count(*) FROM flyway_schema_history WHERE success AND version='12';"
        if docker("exec", "-i", BASE, "psql", "-U", "ensayo", "-d", "ensayo", "-At", entrada=consulta) != "1":
            raise RuntimeError("Flyway no aplicó la migración V12 esperada.")
        historial = (PRUEBAS / "datos-sinteticos.sql").read_text(encoding="utf-8")
        docker("exec", "-i", BASE, "psql", "-U", "ensayo", "-d", "ensayo", "-v", "ON_ERROR_STOP=1", entrada=historial)
        consulta_historial = """
            SELECT (SELECT count(*) FROM computadora WHERE codigo_qr LIKE 'QR-TEST-%'),
                   (SELECT count(*) FROM incidencia WHERE descripcion LIKE 'Incidencia sintetica %'),
                   (SELECT count(*) FROM falla WHERE descripcion_tecnica = 'Falla sintetica'),
                   (SELECT count(*) FROM mantenimiento WHERE descripcion = 'Mantenimiento sintetico'),
                   (SELECT count(*) FROM componente WHERE numero_serie LIKE 'COMP-TEST-%'),
                   (SELECT count(*) FROM computadora_componente JOIN componente USING (componente_id)
                    WHERE componente.numero_serie LIKE 'COMP-TEST-%');
        """
        recuentos = docker("exec", "-i", BASE, "psql", "-U", "ensayo", "-d", "ensayo", "-At", "-v", "ON_ERROR_STOP=1", entrada=consulta_historial)
        if recuentos != "20|60|60|60|20|20":
            raise RuntimeError("El historial sintético no tiene los recuentos esperados.")
        print(json.dumps({"equipos": 20, "incidencias": 60, "fallas": 60, "mantenimientos": 60, "componentes": 20, "asignaciones": 20}))
        print("Arranque con V12, salud y datos sintéticos comprobados. La carga autenticada requiere adaptar cliente.py a WebAuthn.")


if __name__ == "__main__":
    try:
        principal()
    finally:
        limpiar()
