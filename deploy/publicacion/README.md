# Publicación y despliegue

Los workflows están en .github/workflows/ci.yml y release.yml. La publicación se inicia al subir una etiqueta Git vX.Y.Z. El workflow vuelve a verificar el commit etiquetado, prepara la imagen comprobada y solicita el despliegue en EC2 mediante OIDC y Systems Manager (SSM).

## Publicar una versión

1. Integra los cambios en `main` y espera que la CI termine correctamente. Un push a `main` ejecuta CI, pero no despliega.
2. Elige una versión SemVer mayor que la última Release estable y apunta la etiqueta a un commit integrado en `main`. La última Release estable es `v0.2.30`.
3. Desde `main`, crea y publica una etiqueta Git firmada:

    ```powershell
    git switch main
    git pull --ff-only origin main
    git tag -s vX.Y.Z -m "vX.Y.Z"
    git tag -v vX.Y.Z
    git push origin vX.Y.Z
    ```

No crees la GitHub Release manualmente. La etiqueta dispara release.yml; primero corre Maven/Testcontainers, construye la imagen Docker y ejecuta el smoke test con PostgreSQL 16. Si todo pasa, publica el digest en ECR, inicia EC2 si está detenida y solicita por SSM el despliegue en K3s. El documento de despliegue comprueba el respaldo y la restauración, el rollout y los endpoints /health, /db-health y /api/health. GitHub crea la Release solo después de confirmar el éxito en AWS.

Las versiones deben seguir vX.Y.Z, sin ceros iniciales. Se busca el primer componente distinto respecto de la última Release: debe ser mayor; los componentes superiores se conservan y los inferiores se reinician a cero. Se permiten saltos en el componente elegido, por ejemplo `v0.0.1` a `v0.0.11`, luego `v0.0.12`, o `v0.0.1` a `v0.1.0`. La primera publicación sigue siendo `v0.0.1`. El workflow valida la etiqueta contra la última GitHub Release estable y el commit debe pertenecer a main.

La versión Maven conserva `0.0.1-SNAPSHOT`; `release.yml` toma la versión de la etiqueta Git. No cambies la versión Maven para publicar una etiqueta.

Antes de etiquetar por primera vez la versión con WebAuthn, completa el ensayo de migración y restauración con PostgreSQL, enrola una cuenta administradora y una operativa y prueba el acceso por el origen HTTPS de ensayo. Prepara los [Secrets y la configuración de K3s](../README.md#configuración-de-seguridad-de-k3s) y los [controles del proxy](../k3s/caddy/README.md). Instala primero en EC2 el helper de respaldo actualizado, compatible con ambos modos de inicialización PostgreSQL. Aplica y valida los manifiestos en una ventana coordinada y actualiza la huella aprobada solo después de revisar los cambios. El flujo SSM cambia la imagen y exige que la huella local coincida con la de la etiqueta. Conserva la copia anterior a la migración y recuerda que restaurar la imagen anterior deja las migraciones aplicadas.

## Si ocurre un error

- Revisa el job, el paso, el resumen del run y, si se envió, el CommandId y la salida de SSM. Un run fallido de GitHub no demuestra por sí solo que el despliegue en AWS haya fallado: puede fallar un paso posterior.
- Si se confirma que el flujo falló antes de enviar SSM, no cambió el clúster por ese intento. Corrige la causa; para reintentar la misma etiqueta, ejecuta release.yml con workflow_dispatch desde main e indica la etiqueta existente.
- La etiqueta ECR de versión es inmutable. Si ya existe, el workflow corregido reutiliza y comprueba su digest; no reconstruye ni reemplaza esa versión. No muevas etiquetas Git ni borres o sobrescribas etiquetas ECR para ocultar un fallo.
- Si SSM recibió el comando, el estado es incierto o existe una marca de despliegue pendiente, no hagas otro reintento todavía. Comprueba SSM, EC2, el Deployment y el digest, PostgreSQL, su PVC y los datos respaldados; reconcilia el estado con el procedimiento de operación antes de decidir.
- Si hace falta cambiar el código después de etiquetar, no apuntes la etiqueta existente a otro commit. Resuelve primero el estado de AWS y la secuencia de versiones; documenta qué digest corresponde a cada artefacto.

## Validaciones automatizadas

La CI comprueba las reglas de versionado, que la etiqueta apunte a un commit integrado en `main`, que la publicación espere a los jobs `validar` y `verificar`, la cola de publicaciones, el encendido de EC2 y las respuestas de SSM. También valida la sintaxis de los scripts Bash y ejecuta pruebas aisladas de respaldo, huella, concurrencia, interrupción, ECR, rollout y salud. Estas pruebas no modifican AWS ni Kubernetes.

Las plantillas `deploy/arranque/cloudformation/infraestructura.yaml` y `deploy/arranque/cloudformation/alojamiento.yaml` pasaron `cfn-lint` 1.61.0 y `cloudformation.ValidateTemplate` para `us-east-2` el 21/11/2026. La primera requiere `CAPABILITY_IAM` para crear o actualizar el stack. La validación no desplegó recursos ni comprueba parámetros concretos de una futura ejecución.

Para repetir las barreras del despliegue en PowerShell:

```powershell
$repo = (Resolve-Path -LiteralPath '.').Path
docker run --rm --network none --user 0:0 `
  --mount "type=bind,source=$repo,target=/prueba,readonly" `
  --entrypoint bash postgres:16 `
  /prueba/deploy/publicacion/pruebas/probar-bloqueos-despliegue.sh
```

## Coordinación de operaciones

Los actores usan la tabla `trazalab-operacion`, definida en `arranque/cloudformation/infraestructura.yaml` y desplegada en AWS. La escritura condicional permite un solo permiso activo. No hay vencimiento automático: ante estado incierto, el permiso queda retenido para reconciliación manual. La regla EventBridge de transiciones EC2 también está desplegada y habilitada.

- El panel conserva arranque mientras EC2 está pending; la transición confirmada a running lo libera.
- GitHub Actions adquiere despliegue antes de iniciar EC2 y lo conserva hasta la confirmación satisfactoria de SSM. Si el inicio o SSM queda incierto, detén los reintentos y reconcilia el estado.
- El documento SSM verifica el permiso despliegue y pasa el InstanceId autorizado al helper. Antes del respaldo, este valida el PVC, el PV y el montaje; si las réplicas quedaron en cero tras un apagado previo, activa PostgreSQL y después TrazaLab mientras conserva el permiso despliegue.
- El respaldo se ejecuta dentro de ese mismo permiso y del bloqueo local. No hay un actor de respaldo independiente.
- El worker adquiere apagado y lo conserva hasta que EventBridge confirma stopped. Un evento solo se acepta después de comprobar cuenta, región, instancia y estado real.
- Al iniciar EC2, el temporizador local de recuperación intenta restaurar los servicios hasta 30 veces, con un minuto entre intentos. Se detiene al confirmar servicios activos o al requerir conciliación manual. En la instancia activa, la recuperación se verificó antes de habilitar el apagado automático.

La plantilla IAM del rol GitHub está en `iam/politica-github-aws.json`; la política del rol EC2 está en `../apagado/iam/politica-instancia.json`. El 23/11/2026 el temporizador de inactividad se habilitó en EC2 y se comprobó un apagado automático, seguido de una recuperación de PostgreSQL y TrazaLab. El reinicio de esa prueba se solicitó mediante la API de AWS, sin validar el inicio desde el panel en esa sesión.

## Historial operativo del panel

La mejora del PR #28 configura el grupo de CloudWatch Logs de la Lambda del panel con retención de 30 días. `GET /historial` requiere una sesión Cognito del grupo `operadores`. Los operadores consultan hasta 1000 eventos recientes de solicitudes de encendido, transiciones EC2 y disponibilidad observada por HTTPS. El panel agrupa estos eventos por día.

Cuando SSM confirma el éxito del despliegue, el workflow guarda la versión, el commit, el digest, la fecha y el identificador SSM en el elemento `trazalab-ultimo-despliegue` de la tabla existente. También intenta registrar el evento en el grupo de CloudWatch. El elemento conserva el último despliegue registrado aunque los eventos caduquen a los 30 días. Es una confirmación histórica, sujeta a la fecha mostrada, y no una lectura directa del estado actual de Kubernetes.

Si alguno de estos registros falla, el resumen del workflow muestra una advertencia y la publicación continúa con el resultado ya confirmado por SSM. Revisa SSM, el digest y la instancia antes de reconciliar los metadatos; un registro anterior puede estar desactualizado. Si no hay un elemento corroborado, el panel debe mostrar la versión como desconocida.

El 23/11/2026 se aplicó la plantilla del PR #28 en la pila `trazalab-panel-control`, se configuraron 30 días de retención y se publicó el panel. El rol de la Lambda consulta el grupo y lee únicamente la clave de metadatos asignada. El rol de publicación tiene una política independiente para escribir esa clave y el flujo `despliegues-verificados`. Se corroboró la imagen `v0.0.11` con SSM, ECR y el commit de la etiqueta antes de inicializar el último despliegue verificado. La consulta autenticada del historial y los datos de versión se comprobaron en el panel publicado.

## Entorno y estado publicado

TrazaLab corre en K3s con PostgreSQL 16 persistente y Caddy en EC2. El panel CloudFront permanece disponible para solicitar el encendido; no se habilitó el apagado automático. La publicación mantiene la cuenta en el plan Free y no requiere AWS Organizations.

### v0.0.1

La release v0.0.1 se publicó y desplegó correctamente en el run [44958085145](https://github.com/arell-dev/TrazaLab/actions/runs/44958085145), desde el commit 946145e. Reutilizó el digest ECR sha256:2e80cd6eadebe5a3bd2063354838be30b408d861c1c7eea95f5c7f1d88d7d5b4; el comando SSM 70417665-f7e0-4aba-903f-4ca7fa839c12 terminó en Success. El run comprobó respaldo y restauración PostgreSQL, rollout y los tres endpoints. La inspección posterior confirmó TrazaLab, PostgreSQL y Caddy listos, y la PVC Bound de 10 GiB.

### v0.1.0

La release estable `v0.1.0` se publicó el 29/11/2026 desde `baa636e30f2fc2be77586188efb24620f5cc84f1`. El workflow inicial `46294246503` encontró que el helper instalado no exportaba la identidad de instancia requerida por el helper de respaldo. SSM `9a73576a-b974-40a1-8e90-31614990fade` falló antes de respaldar o cambiar la imagen. Se actualizó el helper y se verificó en una restauración aislada la migración Flyway V7 a V13. El reintento `46295188085` reutilizó el digest inmutable `sha256:0884b58290198f9338e3554d4bc313b0e385e6b0c831680bb3413ad2f2a911cd` y terminó correctamente. SSM `c0f68cf9-3106-49ad-917b-b1a4fb11a525` confirmó un respaldo cifrado restaurable con SHA-256 `af4b1273adb3fc090836a246176d456b602feb556a1fc9556cb3e2c7af708505`, rollout de TrazaLab y PostgreSQL, Flyway V13 y los tres endpoints internos sanos. El panel registró el commit, versión, digest y CommandId. La verificación final observó la PVC `Bound`, PV `Retain` y los tres servicios listos antes del apagado automático de EC2. La etiqueta Git está firmada y verificada.

### v0.2.0

La release estable `v0.2.0` se publicó desde el commit integrado `e4edf6ef90e9f55e0f598c761ce7a7b8915876ab`, mediante [el run 46578167902](https://github.com/arell-dev/TrazaLab/actions/runs/46578167902). CI, Maven/Testcontainers, compilación del panel, Docker y smoke test con PostgreSQL 16 finalizaron correctamente. ECR publicó la imagen inmutable `sha256:67404362b3affce673ddb175ff31d13acc9b2274bbed810e24e518dfed26d4e1`; SSM `cb5804da-7a11-4832-a6c3-ed9ab2550e91` terminó en `Success`. El comando verificó y restauró un respaldo cifrado, completó los rollouts de PostgreSQL y TrazaLab y confirmó `/health`, `/db-health` y `/api/health`. Después, las tres rutas públicas respondieron HTTP 200. La Release [v0.2.0](https://github.com/arell-dev/TrazaLab/releases/tag/v0.2.0) se creó tras la confirmación de AWS.

### v0.2.2

La release estable `v0.2.2` se publicó el 01/12/2026 desde el commit integrado `22d2881c30b11de3bc0264e58b20dae1d9330435`, mediante [el run 46618371090](https://github.com/arell-dev/TrazaLab/actions/runs/46618371090). La CI, Maven/Testcontainers, la compilación del panel, Docker y el smoke test con PostgreSQL 16 finalizaron correctamente. ECR publicó el digest inmutable `sha256:c4e42f833498efc456c4e4a81b9acc2addf81759ecc5794d30a1e92935c1ebdf`; el comando SSM `7c93a0bb-f168-4f57-918e-4e7ee96fec43` confirmó el despliegue y el workflow creó la Release [v0.2.2](https://github.com/arell-dev/TrazaLab/releases/tag/v0.2.2) después de verificar AWS. La versión Maven permaneció en `0.0.1-SNAPSHOT`.

### v0.2.21

La [release v0.2.21](https://github.com/arell-dev/TrazaLab/releases/tag/v0.2.21) se publicó el 01/12/2026 desde el commit `fddbe2be8579b48e49d0e8e5284319c91aac0c16`. GitHub informó un bypass de la regla de creación de etiqueta al publicarla.

**Síntoma.** El [primer run 46624840858](https://github.com/arell-dev/TrazaLab/actions/runs/46624840858) falló en la comprobación condicional del coordinador, antes de iniciar EC2 o enviar el comando SSM.

**Causa confirmada y límite.** La condición `attribute_not_exists(pk)` impide adquirir el permiso cuando ya existe una operación coordinada, para evitar operaciones simultáneas. Una lectura posterior mostró el coordinador libre y la instancia detenida. No se identificaron el dueño de la operación anterior ni el mecanismo por el que se liberó el bloqueo.

Los registros de CloudWatch en `/trazalab/panel/operaciones` muestran el cierre de TrazaLab a las 10:23:26 UTC y de PostgreSQL a las 10:23:29 UTC; EC2 notificó la transición a `stopping` a las 10:24:35 UTC y a `stopped` a las 10:24:36 UTC. El conflicto ocurrió a las 10:24:18 UTC. Esta secuencia es compatible con un apagado en curso, pero no identifica al titular del coordinador ni confirma cuándo se liberó.

**Solución.** Tras comprobar que el coordinador estaba libre, se ejecutó el [reintento 46626517723](https://github.com/arell-dev/TrazaLab/actions/runs/46626517723) con la misma etiqueta. Este reutilizó el digest `sha256:10c4f7f6ddec87a15271688b6598438e3500269adae5e170fca17b5c80507895` y terminó correctamente.

**Comprobación.** SSM `9981a770-8ecf-401f-8bce-4ba6db4d9d8c` terminó en `Success` con código 0. Verificó y restauró el respaldo cifrado, completó los rollouts de PostgreSQL y TrazaLab y confirmó los tres endpoints.

### v0.2.30

La [Release v0.2.30](https://github.com/arell-dev/TrazaLab/releases/tag/v0.2.30) se publicó el 01/12/2026 desde el commit integrado y firmado `306dbb7e1f6cf69bf01af977d67d17a2db3d0d80`. La validación, Maven/Testcontainers, la compilación del panel, Docker y el smoke test con PostgreSQL 16 terminaron correctamente. ECR conservó la etiqueta inmutable `v0.2.30` en el digest `sha256:405070cbcf95cb17baa8f788b47def4e37ad8e368f456c7f800dfec2de833593`.

El primer run [46672680633](https://github.com/arell-dev/TrazaLab/actions/runs/46672680633) se detuvo en SSM antes de cambiar Kubernetes: la huella local no coincidía con la aprobada en EC2. La comparación `v0.2.21..v0.2.30` confirmó que el único cambio bajo `deploy/k3s` era una línea documental en `caddy/README.md`; no cambiaron manifiestos YAML, scripts ni servicios. Tras verificar el estado intacto del clúster, se actualizó de forma condicional la huella revisada y se liberó el coordinador únicamente para la sesión fallida. El reintento se ejecutó desde `main` con la etiqueta existente; no se movió ni recreó.

El run [46675934560](https://github.com/arell-dev/TrazaLab/actions/runs/46675934560) terminó correctamente. SSM `6f1da293-9108-430b-9d76-ed5af2009ea1` generó el respaldo cifrado `s3://trazalab-recuperacion-970909363773-us-east-2/respaldos/trazalab/2026/12/01T151832Z-95930e78fe0547e5a2bff73a4a3489aa.dump`, versión `_FXjZB2XztsKGMztHUiW4Lr0JD_TyLS1`, SHA-256 `e2930aa7d5b342013d565776f5516c4685ee7d9727d01fcfca9b88376be62f27`; el helper descargó y restauró esa versión en aislamiento. Desplegó el digest indicado y verificó `/health`, `/db-health` y `/api/health`. El estado final registra `v0.2.30`, no tiene marca pendiente, mantiene TrazaLab y PostgreSQL con una réplica lista y conserva la PVC `Bound` con política `Retain`.

El plan AWS Backup diario del volumen EBS es independiente de ese `pg_dump`: su próxima ejecución aparece para el 02/12/2026 a las 02:00 de Lima. Al cierre no había trabajos ni puntos de recuperación de esa programación; el primer snapshot automático y su restauración aún no se habían comprobado.

### Validación desde la red universitaria

La validación desde la red universitaria comprobó que el panel y la aplicación son accesibles, y que funcionan el inicio de sesión y la consulta de datos. El encendido real desde el panel sigue pendiente de comprobación.
