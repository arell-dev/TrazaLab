# Arquitectura de TrazaLab

El [diagrama editable de arquitectura](Diagrama%20Arquitectura%20y%20Trazabilidad.drawio) documenta los módulos web, servicios, persistencia y comprobaciones de salud previos a la integración del monitor. La sección [Monitoreo de equipos](#monitoreo-de-equipos) describe el flujo incorporado en la implementación actual.

## Criterio de diseño

La aplicación sigue una estructura MVC con servicios y persistencia JPA. El código se agrupa por capacidad en `usuarios`, `trazabilidad` y `reportes`, con paquetes hermanos para controladores, servicios, repositorios y modelos donde corresponde. Las clases transversales permanecen en `app`, `config`, `exception` y `logging`.

Los formularios y DTO se ubican junto a su módulo. `ApiExceptionHandler` limita las respuestas REST `ProblemDetail` mediante el alcance configurado en la propia clase. Los controladores MVC mantienen sus mensajes y validaciones de formulario.

La interfaz actual está construida con Spring MVC, Thymeleaf y Bootstrap 5.3.8. Los fragmentos compartidos están en `templates/fragments`, las pantallas en carpetas por módulo y los recursos del cliente en `static/css` y `static/js`.

El esquema PostgreSQL se versiona con migraciones Flyway en `src/main/resources/db/migration`, mientras Hibernate valida el mapeo. El [`compose.yaml`](../../compose.yaml) está en la raíz para levantar la base desde el proyecto; `database/` conserva la guía operativa y el procedimiento de adopción para volúmenes existentes.

## Flujo web implementado

```text
Navegador
  → Thymeleaf / Bootstrap
  → IncidenciaController
  → IncidenciaForm + Bean Validation
  → IncidenciaService (registro de eventos)
  → RegistroIncidencia (reglas y transacción)
  → trazabilidad.repository
  → Hibernate / JPA
  → PostgreSQL
```

`IncidenciaForm` recibe el código QR, la descripción y una clasificación obligatoria del síntoma, agrupada por categoría. La opción «Otros / Otro» exige un detalle personalizado de hasta 160 caracteres. `RegistroIncidencia` resuelve al reportante desde la identidad autenticada, verifica el permiso, resuelve el QR y guarda el reporte con su clasificación y el diagnóstico pendiente. El diagnóstico técnico confirma la causa y, cuando corresponde, guarda una falla del catálogo con evidencia, responsable y fecha.

Antes de avanzar desde el primer paso, la interfaz consulta `GET /api/computadoras/historial?codigoQr=...`. `ComputadoraApiController` delega en el servicio de aplicación y el servicio JPA devuelve una ficha breve del equipo junto con las cinco incidencias más recientes, ordenadas por fecha e identificador descendente. La respuesta usa DTO de lista estable y no incluye el nombre del reportante. Un QR vacío devuelve 400 y uno inexistente devuelve 404 mediante `ProblemDetail`.

La consulta web muestra incidencias por páginas de hasta 25 registros; el servicio mantiene su límite máximo de 100. La pantalla de incidencias no ofrece exportaciones. Los archivos CSV, XLSX y PDF se generan únicamente desde Reportes y respetan los filtros activos.

Las recurrencias se presentan en páginas de 20 registros. Los indicadores y la distribución de Reportes se calculan sobre todas las recurrencias que cumplen los filtros. Las descargas incluyen el conjunto completo. Las mediciones locales y sus límites se describen en el [historial de flujos y rendimiento](../Historial%20Flujos%20y%20Rendimiento.md).

`IncidenciaService` registra los eventos mediante `LoggingAplicacion`. `Slf4jLoggingAplicacion` escribe `APP_EVENT` con SLF4J y Logback; no registra descripciones, nombres ni correos.

## Distribución de módulos

```text
com.utp.trazalab
|-- app                  Arranque, pagina inicial y salud
|-- config               Configuracion de reloj
|-- exception            Excepciones y respuestas REST
|-- logging              Eventos de aplicacion
|-- usuarios             Cuentas, roles y seguridad
|-- monitor              Instalaciones, estado, eventos y flujo web en vivo
|-- trazabilidad         Equipos, incidencias, historial y mantenimientos
|   |-- controller       Solicitudes MVC y API de equipos
|   |   `-- form         Formularios web de incidencias y mantenimiento
|   |-- dto              Datos de solicitud y respuesta de los flujos tecnicos
|   |-- model            Entidades y estados del dominio
|   |-- repository       Spring Data y conversores de estados
|   `-- service          Reglas, consultas y transacciones
`-- reportes             Controlador, servicio, consulta SQL, DTO y exportadores
```

Los recursos web están organizados así:

```text
templates/
├── fragments/              Encabezado, navegación, mensajes y scripts
├── equipos/                Disponibilidad, escaneo y ficha técnica
├── incidencias/            Consulta y formulario de incidencias
├── mantenimientos/         Registro de intervenciones y componentes
├── reportes/               Filtros y resultados de recurrencias
└── usuarios/               Acceso, verificación y seguridad personal
static/
├── css/                    colores.css (tokens y Bootstrap) y componentes.css
└── js/                     Interacciones pequeñas de la interfaz
```

## Límites y estado funcional

| Módulo | Responsabilidad | Estado actual |
|---|---|---|
| `usuarios` | Contraseña, WebAuthn, sesión, JWT y permisos | Administración de cuentas directa en PostgreSQL y gestión de llaves y sesiones propias en la web |
| `trazabilidad` | Disponibilidad, QR, incidencias, historial, fallas y mantenimientos | Flujos web y API en el código |
| `reportes` | Consulta y exportación de recurrencias | CSV, XLSX y PDF para fallas clasificadas |
| `app`, `config`, `exception`, `logging` | Arranque, reloj, errores y eventos transversales | Implementación compartida |
| Agente `Proyecto/trazalab-monitor` | Servicio de Windows y consola Rust con identidad, componentes, eventos y diagnóstico de conexión | Incluye entrega por HTTPS y cola local. El portal oficial administra el aprovisionamiento y las sesiones. |
| Integración con agente | Recibir y mostrar observaciones y coordinar el modo mantenimiento | API `/api/v1/monitor`, PostgreSQL y actualizaciones por SSE en las vistas técnicas. |

## Monitoreo de equipos

Una instalación pertenece a una computadora registrada. Seguridad permite a un Administrador seleccionar una computadora existente o autorizar el alta de una computadora nueva en un aula de la sede activa. La autorización es de un solo uso y vence en 15 minutos. Durante el enrolamiento en Windows, el agente lee serie, fabricante y modelo con WMI; el operador confirma o corrige los valores antes de enviarlos por HTTPS. Cuando WMI no aporta un campo, el instalador solicita su ingreso. El backend valida esos datos, asigna el QR global `PC-nnn` con una secuencia transaccional y vincula el equipo al aula autorizada. Spring resuelve a partir de la credencial el equipo, su catálogo, ubicación y permisos. El servicio Windows envía señales y eventos desde una identidad de instalación. Los operadores de consola abren una sesión distinta con correo y un código de un uso generado en Seguridad tras verificación WebAuthn. La vigencia del código es de 60 minutos. Los roles de operación son Administrador, Técnico de Soporte y Técnico de Laboratorio.

V14 agrega instalaciones, sesiones, último estado, historial automático y modo mantenimiento. V15 registra el estado de los códigos de aprovisionamiento y consola para consultar su emisión sin exponer el código. V16 crea la secuencia global de QR para nuevas computadoras, inicializada desde los códigos `PC-nnn` existentes. V17 añade autorizaciones individuales de alta por aula y su consumo durante la instalación. La recepción deduplica por instalación y UUID y conserva las horas de observación y recepción. Una señal cada 5 segundos indica comunicación y la ausencia de señales durante 15 segundos cambia la conectividad. La energía procede de evidencia de Windows. El modo mantenimiento registra inicio y fin con actor y fecha. Disponibilidad usa ese modo como una condición temporal y conserva la precedencia de fuera de servicio.

El backend emite SSE tras confirmar los cambios. Disponibilidad actualiza el equipo o el aula. Equipos incorpora los eventos e inventario observado. Incidencias y Mantenimientos muestran el contexto del equipo seleccionado. Las observaciones complementan el historial técnico, que conserva la autoría y el flujo de diagnóstico, intervención y asignación de componentes. Consultar el [diseño y operación de la integración](Monitor-Windows.md) y los [casos y la colección de prueba](../testing/README.md#monitor-windows).

## Autenticación y autorización

La cadena web de Spring Security verifica BCrypt con la tabla `usuario`. Las cuentas sin llave ingresan y pueden registrar una desde Seguridad. Cuando la cuenta tiene llave, los navegadores desconocidos reciben una sesión provisional y deben completar WebAuthn, que comprueba el origen, el RP ID, el desafío y la credencial. Spring Session JDBC mantiene la sesión web en PostgreSQL. Las rutas de consulta del mismo origen y los formularios usan esa sesión.

La cadena Resource Server de `/api/v1` usa Nimbus para verificar JWT RS256 y valida la sesión asociada y el rol vigente en PostgreSQL. Ambas cadenas autorizan según la matriz de permisos del módulo `usuarios`. Los servicios técnicos verifican las acciones y resuelven la identidad responsable para persistir la autoría. [Seguridad y límites](../Seguridad%20y%20Limites.md)

## Persistencia y ejecución

- PostgreSQL es el almacenamiento persistente; no se usa un repositorio en memoria.
- Docker Compose define PostgreSQL en `compose.yaml` en la raíz del proyecto, con volumen persistente y healthcheck.
- Hibernate valida las entidades contra el esquema con `spring.jpa.hibernate.ddl-auto=validate`; no crea ni actualiza tablas.
- Flyway aplica migraciones SQL inmutables desde `src/main/resources/db/migration`.
- `spring.jpa.open-in-view=false` evita mantener sesiones JPA abiertas al renderizar vistas.
- Spring Boot carga las credenciales de PostgreSQL con `configtree:` desde archivos externos protegidos en Windows o un Secret montado en solo lectura en K3s. La clave privada JWT usa un Secret separado.
- La línea base de un volumen preexistente se registra solo después de validar el esquema y generar un respaldo. No se activa `baseline-on-migrate` de forma general.
- La propiedad `trazalab.seed.enabled` queda en `false` por defecto. No se elimina ni reinicializa el volumen local.
- V9 conserva la clasificación reportada por separado de la falla técnica. V10 incorpora el archivo de incidencias y conserva los vínculos históricos entre correctivos e incidencias. Las fallas heredadas quedan por verificar. Reportes y exportación calculan recurrencias con fallas confirmadas.
- V11 amplía las categorías y los tipos de síntoma, conserva el detalle de «Otro» y exige clasificación en incidencias nuevas. Las incidencias históricas sin clasificación se preservan.
- V12 incorpora las sesiones JDBC, el registro de sesiones autenticadas, los desafíos y las credenciales WebAuthn, los códigos de activación y el límite de intentos. PostgreSQL incrementa la versión de seguridad de la cuenta al cambiar sus datos de acceso, rol o estado.
- V13 distingue la sesión completa de la verificación reciente y conserva los hashes de los identificadores de navegadores reconocidos con su caducidad y versión de seguridad.
- V14 incorpora los registros de monitoreo e identidad de instalación, el acceso de consola y la auditoría del modo mantenimiento.
- V15 conserva estados de los códigos de aprovisionamiento y consola para comprobar su emisión y vigencia sin revelar su valor.
- V16 serializa la asignación de códigos QR globales para nuevas computadoras y conserva los identificadores actuales. V17 autoriza un alta individual por aula y solo crea el equipo al consumir el código con los datos recibidos de WMI o corregidos por el operador.
- Un mantenimiento correctivo requiere una falla confirmada de una incidencia del mismo equipo. Guardar un mantenimiento vinculado actualiza en una transacción el historial, los componentes y el estado de la incidencia.

Las entidades principales se guardan con Spring Data JPA. `MantenimientoService` coordina la transacción y `AsignacionComponenteRepository` usa `JdbcTemplate` para el historial temporal de asignaciones y la relación de acciones de componentes. `ReporteRepository` usa una consulta SQL agrupada y parametrizada para contar fallas y filtrar periodo, equipo y categoría general.

`HealthController` expone `/health` para comprobar la respuesta de la aplicación, `/db-health` para consultar PostgreSQL y `/api/health` como comprobación conjunta. Los registros de arranque, actividad, errores y chequeos se distribuyen según `logback-spring.xml`; los comandos y rutas se describen en el [README](../../README.md#verificaciones-y-logs).

Para el arranque local y la guía de base de datos, consulta [`README.md`](../../README.md) y [`database/README.md`](../../database/README.md).

## Trazabilidad y pruebas

| Elemento | Correspondencia | Estado |
|---|---|---|
| RF-05 | Formulario Thymeleaf → `IncidenciaController` → servicios → JPA → PostgreSQL | Parcial como requisito integral: login implementado y reportante tomado de la sesión; la validación del flujo integral en piloto está pendiente |
| RNF-02 | `/usuarios/login` → BCrypt → WebAuthn → Spring Session JDBC y `/api/v1` → RS256 → sesión activa y rol | Las cuentas viven en PostgreSQL. El acceso a rutas y servicios depende del rol vigente. |
| RF-03 | `/mantenimientos` → `MantenimientoController` → `MantenimientoService` → JPA e historial de componentes | Las acciones se atribuyen a la cuenta autenticada de Administrador, Técnico de Soporte o Técnico de Laboratorio. |
| RF-06 | `/reportes` → `ReporteController` → `ReporteService` y `ExcelExporter` → PostgreSQL y CSV/XLSX/PDF | Filtros por periodo, QR y categoría general. Una recurrencia requiere dos fallas confirmadas del mismo tipo por equipo. |
| RF-01 / RF-02 | `/api/computadoras/historial?codigoQr=...` → servicio de aplicación → repositorio JPA | Ficha del equipo y cinco incidencias recientes visibles en el registro; cronología web de eventos técnicos implementada; validación integral en piloto pendiente |
| EXT-01 | `/reportes/exportar/{formato}` → `ReporteController` y exportadores CSV/XLSX/PDF | Descargas de recurrencias implementadas; el listado de incidencias no expone exportación |
| Suite | Pruebas unitarias y de integración con MockMvc y PostgreSQL Testcontainers | Los informes locales del 19/11/2026 registran 64 pruebas aprobadas sin fallos, errores ni omisiones; no acreditan un piloto |

La refactorización de paquetes está en curso. La cifra de pruebas refleja los informes locales disponibles en `target/surefire-reports`; los cambios realizados después de esa ejecución requieren una nueva verificación. Las pruebas históricas corresponden a la versión ejecutada en su fecha.

La matriz detallada está en [`Matriz Trazabilidad.md`](../Matriz%20Trazabilidad.md). El método, los casos y la evidencia de ejecución están en [`testing/README.md`](../testing/README.md).
