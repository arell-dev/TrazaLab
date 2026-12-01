# Integración del agente Windows

Estado local de implementación: 01/12/2026. El backend Spring Boot y PostgreSQL son la autoridad del catálogo; el agente Rust solo observa el equipo y se comunica con la API por HTTPS. No hay acceso remoto de terminal ni escritura directa desde el agente a PostgreSQL.

## Recorrido de alta

### PC nueva

1. Un Administrador con reautenticación reciente selecciona una ubicación de tipo aula de la sede activa desde Seguridad. La vista reutiliza el modal compartido de ubicación y exige confirmar Torre → Piso → Aula.
2. `POST /usuarios/seguridad/monitor/altas` recibe `{ "ubicacionId": <id> }` con sesión web, CSRF y permiso `ADMINISTRAR_MONITOR`. El backend valida de nuevo el rol, la sesión reciente, que el aula pertenezca a la sede activa y genera una autorización de un solo uso con vigencia de 15 minutos. La respuesta no se debe guardar en logs ni capturas.
3. En Windows, `trazalab --aprovisionar <origen-https>` lee `Win32_BIOS.SerialNumber` y `Win32_ComputerSystem.Manufacturer/Model`, muestra cada valor para confirmar o corregir, y envía serie, marca, modelo y autorización a `POST /api/v1/monitor/instalacion`.
4. Spring valida el código y los campos, impide reutilizar la autorización, rechaza una serie duplicada y crea equipo, instalación y QR en una transacción. V16 mantiene el siguiente número global `PC-nnn` con bloqueo transaccional; V17 asocia la autorización al aula. El QR no se elige en el navegador ni en Windows.

El DTO de instalación admite `numeroSerie` de hasta 80 caracteres, `marca` de hasta 60 y `modelo` de hasta 80. Para una autorización `ALTA` los tres son obligatorios: si falta alguno, responde 400 y no consume el código. Serie repetida responde 409; código inválido, vencido o usado responde 401. La API limita los intentos por origen.

### PC existente

En Seguridad se busca por torre, piso, aula y código QR. El Administrador emite un código para el equipo registrado; la instalación de ese QR sustituye la identidad anterior. Este camino no crea un registro de computadora.

## Autorización y datos

- `POST /usuarios/seguridad/monitor/altas`: sesión web, CSRF, rol Administrador y verificación reciente. Devuelve `Cache-Control: no-store`.
- `POST /api/v1/monitor/instalacion`: ruta inicial para la CLI; en producción exige HTTPS. Recibe el código de instalación y, para un alta nueva, los datos confirmados desde Windows.
- La identidad de instalación autoriza señales y eventos. La consola técnica usa un código separado de un solo uso que vence en 60 minutos.
- El backend deduplica los eventos por UUID, conserva la fecha de observación y la de recepción, y publica cambios por SSE. El silencio cambia conectividad, pero no diagnostica apagado ni falla.
- V14–V17: integración base, estados de códigos, secuencia global de QR y autorización de alta por aula. Las migraciones son Flyway; la instalación de agentes no ejecuta migraciones de PostgreSQL.

## Pruebas

Desde la raíz del repositorio:

```powershell
.\mvnw.cmd --batch-mode -Dtest=MonitorIntegracionTest test
.\mvnw.cmd --batch-mode verify
```

`MonitorIntegracionTest` comprueba permisos y vigencia, consumo único, datos obligatorios, QR siguiente, ubicación asignada y la vista compartida. El test de vista inicia sesión por el flujo web, emite CSRF y prepara la marca de reautenticación reciente. La colección [TrazaLab Monitor](../testing/trazalab-monitor.postman_collection.json) sirve para el recorrido de instalación y sesión sobre una base de ensayo. Ejecuta Postman con un entorno local privado, códigos recién emitidos y HTTPS; no sincronices códigos ni tokens.

La última ejecución local de `mvn verify` aplicó V1–V17 en PostgreSQL 16.15 y terminó con 109 pruebas aprobadas, cero fallos y cero pruebas fallidas. Una tarea `@Scheduled` registró un error de conexión cuando Testcontainers cerraba una base temporal; la suite terminó correctamente. La instalación MSI y el enrolamiento de la laptop todavía no se han ejecutado.

## Prueba prevista: laptop PC-002 en A0301

La ubicación solicitada es aula A0301 y el código esperado es `PC-002`. V16 asigna el código disponible a partir del catálogo actual; no reserva un número solicitado manualmente. Confirma en el resultado de la instalación que el QR sea `PC-002`. Si el servidor devuelve otro código, detén la prueba y revisa el catálogo.

A la fecha de este documento, los cambios V16/V17 están solo en la rama local `feature/monitor-alta-equipos`; el backend publicado estable documentado es `v0.2.0`. No uses todavía la instancia publicada para crear `PC-002`: primero integra V16/V17 y despliega el backend por el procedimiento de [`deploy/publicacion/README.md`](../../deploy/publicacion/README.md), espera su comprobación de salud y confirma que la instancia contiene la migración V17. No cambies datos productivos directamente para forzar la numeración.

La guía de empaquetado, instalación del MSI, CLI y actualizaciones del agente está en `Proyecto/trazalab-monitor/docs/operacion-windows.md`, dentro del repositorio hermano.
