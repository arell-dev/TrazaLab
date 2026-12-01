# TrazaLab

## Integrantes

- Barrutia Ojeda Mauricio
- Guevara Guerrero Ashley
- Jiménez Chinchay Mateo Sebastián
- Mendoza Sacsa Zamira Luana

TrazaLab registra la trazabilidad técnica de computadoras de laboratorio. La aplicación web centraliza incidencias, diagnósticos, mantenimientos y reportes; el monitoreo complementa ese historial.

## Capacidades disponibles

| Capacidad | Descripción |
|---|---|
| Registro de incidencias | Asistente de tres pasos, revisión previa y atribución a la cuenta autenticada. |
| Diagnóstico | Sugiere comprobaciones a partir del síntoma. El personal técnico documenta la causa, la evidencia y, cuando corresponde, el tipo de falla confirmada. |
| Consulta de incidencias | Filtros por equipo, estado, causa y archivo, detalle y páginas de 25 registros. |
| Exportación | Descarga el informe técnico en PDF y el detalle de recurrencias en CSV o Excel. |
| Mantenimientos | Historial paginado y filtrable, detalle y asistente para intervenciones preventivas o correctivas y acciones de componentes. |
| Reportes | Consulta actividad, causas, fallas y seguimiento correctivo y preventivo. Actualiza el informe al cambiar el periodo, el QR o la categoría general. Una recurrencia requiere dos o más fallas confirmadas del mismo tipo en el equipo. |
| Acceso | Usa contraseña y permite registrar WebAuthn para verificar accesos desde navegadores nuevos. Las sesiones web se guardan en PostgreSQL y se pueden revocar. |
| API de consulta | Búsqueda, verificación e historial de computadoras y consulta de equipo para mantenimiento mediante JWT de cinco minutos. |
| Monitor | Vincula o autoriza PCs desde Ajustes y recibe observaciones del agente por una API dedicada. La vista de monitoreo presenta información y conectividad de los equipos. |
| Logging de aplicación | Escribe eventos de operación mediante SLF4J y Logback. |

El mantenimiento vinculado cierra la incidencia y conserva el estado operativo del equipo. El correctivo requiere una falla confirmada de ese equipo. El personal técnico puede archivar las incidencias cerradas con un motivo. Los registros archivados siguen disponibles en el historial y en la ficha técnica.

## Cuentas de acceso

El login, los roles y la autoría usan la tabla `usuario`. Para crear cuentas, cambiar roles, activar o desactivar accesos y actualizar contraseñas, sigue [Administración de cuentas en PostgreSQL](database/README.md#administrar-cuentas-de-acceso).

La persona inicia sesión con su contraseña y configura su llave FIDO2 o passkey desde `/usuarios/seguridad`. Después de registrarla, el navegador queda reconocido y los accesos desde navegadores nuevos requieren la llave. Allí también puede gestionar sus sesiones y emitir un token para la API después de una comprobación WebAuthn reciente. El procedimiento de [recuperación y rotación](docs/Seguridad%20y%20Limites.md) describe las acciones del operador.

## Arquitectura

El código Java se organiza por capacidades en `usuarios`, `trazabilidad`, `reportes` y `monitor`. Cada módulo reúne sus controladores, servicios, modelos y repositorios según sus responsabilidades. `app` contiene el arranque y los extremos generales; `exception` centraliza los errores de la API.

Las vistas Thymeleaf permanecen en `templates` y los recursos de interfaz en `static`. Los exportadores CSV, Excel y PDF pertenecen a `reportes/export`.

La [arquitectura detallada](docs/arquitectura/Arquitectura.md) distingue los flujos implementados y el trabajo pendiente.

## Tecnologías

| Tecnología | Uso |
|---|---|
| Java 21 y Spring Boot 4.2.0 | Plataforma y ciclo de vida de la aplicación. |
| Spring MVC y Thymeleaf | Rutas web y plantillas HTML. |
| Bootstrap 5.3.8 | Componentes y diseño responsivo. |
| Spring Data JPA, Hibernate y PostgreSQL 16 | Persistencia y validación del esquema. |
| Flyway | Versionado del esquema SQL. |
| Spring Security y Spring Session JDBC | Contraseña, WebAuthn, CSRF, JWT RS256, autorización por rol y sesiones en PostgreSQL. |
| JUnit y Testcontainers | Pruebas con PostgreSQL temporal. |
| Apache PDFBox 3.0.8 | Reportes PDF. |
| Apache POI 5.5.1 | Reportes Excel (XLSX). |
| Apache Commons CSV 1.14.1 | Exportación CSV. |
| SLF4J y Logback | Registro de eventos de aplicación. |

Las dependencias y versiones están declaradas en [`pom.xml`](pom.xml).

## Requisitos

- JDK 21.
- Docker Desktop con Docker Compose.
- PowerShell en Windows.

## Configuración y ejecución

1. Genera los archivos de configuración externos con permisos de Windows:

   ```powershell
   .\database\nuevo-secretos.ps1
   ```

   Si reutilizas un volumen, introduce la contraseña actual del rol de la aplicación. Consulta el procedimiento para [volúmenes existentes](database/README.md#migraciones-y-volumenes-existentes).

2. Inicia PostgreSQL desde la raíz del repositorio:

   ```powershell
   $env:COMPOSE_DISABLE_ENV_FILE = 'true'
   docker compose up -d postgres
   ```

3. Arranca TrazaLab:

   ```powershell
   .\database\run.ps1
   ```

4. Prepara una cuenta activa y abre `http://localhost:8080/usuarios/login` en el equipo donde se ejecuta la aplicación. Después de ingresar, registra una llave desde Seguridad. El navegador admite WebAuthn en `localhost`. Para un dominio de prueba o de producción, configura el origen HTTPS y el RP ID del despliegue.

La carga opcional de datos de ejemplo está desactivada por defecto. Si se activa con `TRAZALAB_SEED_ENABLED=true`, puede registrar `PC-001` en el aula A0301. Las cuentas se consultan en PostgreSQL y las acciones se atribuyen a la sesión autenticada.

Flyway aplica las migraciones bajo `src/main/resources/db/migration`. Hibernate utiliza `spring.jpa.hibernate.ddl-auto=validate` y no crea ni actualiza tablas. Para una base que ya tenía datos antes de Flyway, sigue [`database/README.md`](database/README.md#migraciones-y-volumenes-existentes); el procedimiento genera un respaldo antes de registrar la línea base y conserva el volumen.

## API de consulta

Envía `Authorization: Bearer <token>` a las rutas de consulta de computadoras bajo `/api/v1`. Las solicitudes de las pantallas usan sus rutas del mismo origen y la cookie de sesión; el monitor emplea credenciales propias. Consulta los [permisos y parámetros de la API](docs/Seguridad%20y%20Limites.md#api-de-consulta) y las [colecciones Postman](docs/testing/README.md#autenticación-y-api-v1).

## Monitor de Windows

La integración del backend expone rutas bajo `/api/v1/monitor` para instalación, sesión y recepción de señales y eventos. En Ajustes se generan códigos distintos, de un solo uso: el código de consola vence en 60 minutos y el de instalación o alta en 15 minutos. La autorización de alta indica el aula de destino; la vinculación de un equipo existente utiliza su código QR.

La ausencia de comunicación no demuestra que una PC esté apagada ni cambia por sí sola su estado operativo. La integración y sus límites se describen en [Monitor Windows](docs/arquitectura/Monitor-Windows.md); el agente es un proyecto independiente. La validación integral en un laboratorio piloto permanece pendiente.

## Exportación

Reportes admite periodos de hasta 30 días. Las fechas y el QR se aplican a todo el informe. La categoría general acota las fallas confirmadas, el seguimiento correctivo y las recurrencias. El resumen identifica equipos por volumen de incidencias abiertas y muestra cuántas fallas confirmadas tienen un correctivo vinculado. El PDF incluye gráficos, recomendaciones y tablas con el detalle autorizado. CSV y Excel (XLSX) descargan el detalle de recurrencias.

Los listados de reportes presentan 20 registros por página. Las cuentas no tienen un listado web.

## Verificaciones y logs

Con la aplicación iniciada, ejecuta las comprobaciones desde PowerShell:

```powershell
curl.exe -i http://localhost:8080/health
curl.exe -i http://localhost:8080/db-health
curl.exe -i http://localhost:8080/api/health
```

`/health` confirma que la aplicación responde con HTTP 200 y `{"status":"UP"}`. `/db-health` consulta PostgreSQL con `SELECT 1`: devuelve HTTP 200 y `{"status":"UP"}` cuando la conexión funciona, o HTTP 503 y `{"status":"DOWN"}` si falla. `/api/health` conserva la comprobación conjunta y devuelve `{"estado":"disponible"}` o HTTP 503 con `{"estado":"no disponible"}`. Ajusta el puerto si cambias `server.port`.

Los registros se guardan en `logs` por defecto. La variable `TRAZALAB_LOG_DIR` permite elegir otra carpeta antes de iniciar la aplicación:

- `logs/arranque/arranque.log` registra el ciclo de arranque y sus fallos.
- `logs/actividad/actividad.log` contiene eventos funcionales `APP_EVENT`.
- `logs/errores/errores.log` reúne mensajes de nivel ERROR de la aplicación y el framework.
- `logs/chequeos/chequeos.log` contiene las comprobaciones de arranque y las solicitudes de salud.

Cada categoría rota por tamaño y fecha, con archivos comprimidos en su subcarpeta `archive`, límite de 10 MB por archivo, historial de 30 días y tope de 500 MB por categoría. Los errores también permanecen en su categoría de origen cuando corresponda. `APP_EVENT` registra acción, recurso, resultado y, cuando corresponde, referencias o cantidades.

## Pruebas

Ejecuta la suite con Docker disponible:

```powershell
.\mvnw.cmd --batch-mode clean verify
```

El 1 de diciembre de 2026, `mvnw.cmd test` ejecutó 109 pruebas sin fallos en el hotfix integrado mediante la PR #36, con PostgreSQL temporal. Este resultado no sustituye la validación del piloto. La matriz con casos, requisitos y resultados está en [Trazabilidad de pruebas](docs/testing/README.md). Maven deja los resultados en `target/surefire-reports`.

## Alcance y documentación

La pantalla de escaneo permite leer QR con la cámara del navegador o ingresar el código manualmente. La lectura con cámara requiere permisos y un contexto seguro. La ficha del equipo muestra una cronología paginada de incidencias, fallas, mantenimientos y componentes. La validación integral en un piloto permanece pendiente.

- [Índice de documentación](docs/README.md)
- [Arquitectura](docs/arquitectura/Arquitectura.md)
- [Matriz de trazabilidad](docs/Matriz%20Trazabilidad.md)
- [Seguridad y límites](docs/Seguridad%20y%20Limites.md)
- [Versiones y fuentes](docs/Versiones%20y%20Fuente.md)
- [Diagrama de arquitectura y trazabilidad](docs/arquitectura/Diagrama%20Arquitectura%20y%20Trazabilidad.drawio)
- [Uso y migración de PostgreSQL](database/README.md)
- [Despliegue y operación de AWS](deploy/README.md)

Los archivos del docente de `TestLab_Semana13_COMPLETO` son referencias de testing. Se documenta la transferencia y ejecución del proyecto en `docs/`; esos materiales no se editan.
