# Trazabilidad de pruebas de TrazaLab

Para una selección explicada de casos y sus referencias al código, consulta [Pruebas de software](software/Pruebas%20de%20software.md) y [Pruebas de seguridad](seguridad/README.md). Ambos documentos distinguen el resultado esperado, la forma en que fallaría cada prueba y su importancia.

La ejecución local del 01/12/2026 con `./mvnw.cmd test` terminó con **109 pruebas, 0 fallos, 0 errores y 0 omitidas**. La CI y la publicación de [v0.2.21](https://github.com/arell-dev/TrazaLab/actions/runs/46626517723) también finalizaron correctamente. Esto no acredita un piloto real ni una revisión visual de la pantalla de Monitor.

| Consulta | Dónde encontrarla |
|---|---|
| Ejecutar pruebas locales | [Ejecución](#ejecución) |
| Requisitos y casos cubiertos | [Matriz de ejecución](#matriz-de-ejecución) |
| Integración del agente y ensayo pendiente | [Monitor Windows](#monitor-windows) |
| Restricciones y comprobaciones anteriores | [Límites conocidos](#límites-conocidos) |
| Autenticación y colecciones | [Autenticación y API v1](#autenticación-y-api-v1) |

## Referencia del curso

La guía se elaboró revisando `Ejemplo docente/S13/TestLab_Semana13_COMPLETO/TestLab.Semana13/README.md` y sus carpetas `REFERENCE` y `START`. Los materiales originales del docente se mantienen sin cambios.

El laboratorio define la cadena `requisito → caso de prueba → ejecución → resultado → defecto/corrección → evidencia`. La versión `REFERENCE` hace explícitos los resultados y efectos laterales: ante horario ocupado verifica la excepción y que no se confirme; ante un caso válido verifica el código, estado y una confirmación; ante una especialidad distinta comprueba que no cambie el DAO. También usa una fixture con DAOs falsos para aislar las reglas de servicio. Su integración opcional con PostgreSQL requiere habilitarla por variable de entorno.

La versión `START` contiene pruebas más compactas y menos evidencia sobre efectos laterales. Por ejemplo, comprueba que se lance una excepción ante horario ocupado, pero no comprueba que el DAO no confirme una reserva. TrazaLab adopta las verificaciones de resultado y no mutación observables en `REFERENCE`, con PostgreSQL real temporal en vez de simular el límite de persistencia.

## Ejecución

Desde la raíz de `trazalab`, con Docker Desktop activo:

```powershell
.\mvnw.cmd -q test
```

La suite de integración está organizada por flujo en `EquipoIntegracionTest`, `IncidenciaIntegracionTest`, `MantenimientoIntegracionTest`, `ReporteIntegracionTest`, `UsuarioIntegracionTest` y `SistemaIntegracionTest`. Estas clases comparten `BaseIntegracion`, que configura PostgreSQL 16 desechable con Testcontainers, Flyway, validación del mapeo de Hibernate y MockMvc. Las pruebas de concurrencia tienen clases propias y `ApiExceptionHandlerTest` verifica los estados y cuerpos `ProblemDetail`.

Como antecedente, el 19/11/2026 `./mvnw.cmd clean verify` registró 64 pruebas aprobadas, incluidas 50 de integración por flujo. Las ejecuciones anteriores y su contexto se conservan en la [matriz de trazabilidad](../Matriz%20Trazabilidad.md). Los informes de `target/surefire-reports` corresponden a la última ejecución local y pueden sobrescribirse.

La prueba V5→V7 verifica que `PC-001` ubicado en `LAB-01` pase a `A0301` y que otro equipo en `LAB-01` permanezca allí. En la base local, Flyway validó el esquema en v7 sin ejecutar migraciones y la aplicación arrancó con `/api/health` respondiendo correctamente. Las pruebas usan PostgreSQL temporal y no acreditan un piloto real.

La suite crea cuentas de prueba con hash BCrypt en PostgreSQL temporal. La cobertura de la autenticación, la sesión y las consultas con Bearer está en [Autenticación y API v1](#autenticación-y-api-v1).

Los resultados por clase quedan en `target/surefire-reports`. No se informa un porcentaje JaCoCo porque el proyecto aún no configura ese agente o informe.

## Matriz de ejecución

| Requisito / regla | Caso automatizado | Verificación principal | Estado |
|---|---|---|---|
| RF-05, registro de incidencia | `registraYRecuperaLaIncidenciaEnPostgresql` | Inserta y consulta la incidencia, equipo y reportante en PostgreSQL. | Ejecutado |
| RF-05, validación | `rechazaDescripcionVaciaSinGuardar` y `mantieneElFormularioYValidaLosCamposObligatorios` | Rechaza entradas inválidas sin persistir y devuelve errores al formulario. | Ejecutado |
| RF-05, recurso inexistente | `mantieneElFormularioCuandoElCodigoQrNoExiste` | Devuelve el error al formulario y confirma que no persiste la incidencia. | Ejecutado |
| RF-01 / RF-02, QR válido | `consultaEquipoYUltimasCincoIncidenciasPorCodigoQr` | Devuelve los datos del equipo y las cinco incidencias más recientes en orden descendente sin exponer el reportante. | Ejecutado |
| RF-01 / RF-02, QR inexistente | `responde404CuandoElQrDelEquipoNoExiste` | Devuelve `ProblemDetail` 404 para un equipo inexistente. | Ejecutado |
| RNF-02, identidad de la sesión | `registraLaIncidenciaConUsuarioFijadoPorElServidor` | Ignora un `usuarioId` enviado por navegador y obtiene la cuenta desde el principal autenticado en la sesión. | Ejecutado |
| UI, paneles | `renderizaLosPanelesWebActivos` | Renderiza listado de incidencias, registro de mantenimiento e informe de recurrencias. | Ejecutado |
| UI, historial de mantenimientos | `renderizaLosPanelesWebActivos` y verificación en navegador | Muestra el historial al entrar, filtros, detalle y acción de nuevo registro. | Ejecutado (28/11/2026) |
| UI, historial de incidencias | `renderizaLosPanelesWebActivos` y verificación en navegador | Muestra reportes, filtros por QR y estado, detalle y estado vacío. | Ejecutado (28/11/2026) |
| RF-04, catálogo de aulas | Pruebas de disponibilidad y `impideRegistrarDosVecesElMismoCodigoDeAulaEnUnaSede` | Verifica el catálogo, la selección inicial compatible y el rechazo de códigos duplicados. | Ejecutado (18/11/2026) |
| RF-04, filtros en cascada | `aceptaElAulaCuandoCoincideConLaTorreYElPisoSeleccionados` y `rechazaElAulaCuandoNoCoincideConLaTorreSeleccionada` | Consulta un aula válida y rechaza aula con torre o piso que no corresponde. | Ejecutado (18/11/2026) |
| RF-04, selectores en cascada, búsqueda y filtros | Verificación de interacción en navegador | Seis teclas con 80 ms entre sí generaron una solicitud AJAX. La búsqueda y los filtros de estado y aula mantuvieron la lista visible durante la consulta; el esqueleto solo apareció en la carga inicial. `completo=true` renderizó por SSR sin consulta duplicada. Un error 500 simulado ocultó filas anteriores y el reintento recuperó los resultados. | Navegador local ejecutado (18/11/2026) |
| RF-04, aula incompleta | `panelDeDisponibilidadOmiteAulasSinTorreOPisoYAdvierteQueRequierenValidacion` | Excluye del selector las aulas con torre o piso desconocidos, contabiliza sus equipos en el aviso y mantiene disponible el panel. | Ejecutado (18/11/2026) |
| RF-04, equipos por aula | `panelDeDisponibilidadMuestraElEquipoDeLaUbicacionSeleccionada` y `panelDeDisponibilidadSeparaLasAulasPorTorre` | Comprueba etiqueta, conteo y aislamiento de los equipos de cada aula, además del aviso de ubicaciones anteriores. | Ejecutado (18/11/2026) |
| RF-04, ubicación anterior | `rechazaComoFiltroLasUbicacionesAnterioresAlCatalogoDeAulas` y `migraDesdeVersionCincoYReasignaSoloElEquipoDemoA0301` | Evita consultar una ubicación legada como si fuera aula del catálogo; valida la actualización V5→V7, conserva otro equipo que sigue en LAB-01 y califica el esquema en las consultas de prueba para no alterar conexiones compartidas. | Ejecutado (18/11/2026) |
| RF-03, mantenimiento autónomo | `registraMantenimientoSinCambiarEstadoNiCerrarIncidencia` | Conserva el estado operativo del equipo y el estado de sus incidencias cuando el mantenimiento se registra por separado. | Ejecutado en la versión anterior |
| RF-03, componentes | `instalarYReemplazarComponenteMantieneHistorialDeAsignaciones` | Cierra la asignación anterior, crea la nueva y registra las acciones ligadas a mantenimientos. | Ejecutado |
| RF-03, vínculo correctivo | `mantenimientoCorrectivoExigeFallaDelMismoEquipo` | Rechaza una falla de otro equipo y permite asociar la falla correcta. | Ejecutado |
| RF-06, agrupación | `clasificaFallasYCalculaRecurrenciaPorEquipoYTipoEnElPeriodo` | Agrupa por computadora y tipo; dos casos generan recurrencia, uno de otro tipo no. | Ejecutado |
| RF-06, exportación | `exportaRecurrenciasFiltradasEnCsvExcelYPdfDesdeLaWeb` | Descarga CSV, XLSX (validado con Apache POI) y PDF con los filtros del reporte. | Ejecutado |
| EXT-01, alcance de exportación | `renderizaLosPanelesWebActivos` | Comprueba que la lista de incidencias no muestra enlaces ni controles de exportación. | Ejecutado |
| OBS-01, paginación de historial | `recorrePorPaginasUnHistorialDeCincoMilIncidencias` | Recorre 5 000 incidencias en 50 páginas y valida orden estable sin duplicados. | Ejecutado |
| API REST, errores | `ApiExceptionHandlerTest` | Verifica respuestas `ProblemDetail` y estados HTTP 400, 404 y 409 sin filtrar detalles internos de PostgreSQL. | Ejecutado |
| RNF-02, autenticación desde PostgreSQL | `loginCorrectoRedirigeAlPanelDeDisponibilidad` y `rechazaContrasenaIncorrectaYCuentaInactiva` | La versión anterior verificó el formulario de contraseña, el hash BCrypt y el estado de la cuenta. | Evidencia histórica (17/11/2026). El flujo actual requiere WebAuthn. |
| RNF-02, autorización de cuentas | `administracionWebDeCuentasQuedaDeshabilitada` | Comprueba 403 en las rutas web de cuentas, incluso para un administrador. | Ejecutado (28/11/2026) |

La suite también cubre paginación estable, límites de página, historial por QR y asociación del usuario autenticado. La salida efectiva se debe volver a consultar después de cada cambio; esta matriz no sustituye el XML de Surefire.

## Monitor Windows

Importa la [colección TrazaLab Monitor](trazalab-monitor.postman_collection.json) y selecciona un entorno de Postman local sin sincronizar credenciales. Configura `baseUrl` con el origen HTTPS del backend de ensayo, `correoMonitor` con una cuenta técnica y `codigoInstalacion` y `codigoConsola` con credenciales nuevas emitidas en Seguridad. Usa un QR operativo de prueba. El aprovisionamiento sustituye la instalación anterior de ese QR. Inicia el recorrido desde la primera solicitud. Al terminar, la colección finaliza el modo y revoca la sesión de consola usada en la prueba.

La solicitud opcional **Consultar estado de código emitido desde Seguridad** verifica el recurso web de estado. Después de generar el código en Ajustes, copia el valor `data-emision` de su contenedor a `emisionCodigoId` y define `cookieSeguridad` como `TRAZALAB_SESSION=valor` usando una sesión web vigente del mismo usuario. La respuesta no incluye el código ni su hash y debe incluir `Cache-Control: no-store`.

Para comprobar la actualización en navegador, abre Disponibilidad y la ficha del equipo. Selecciona el mismo QR en los asistentes de Incidencias y Mantenimiento. Con el flujo SSE activo, envía una observación con UUID y comprueba que aparece en la pantalla abierta, que los filtros se recalculan al activar y finalizar el modo y que se conserva el borrador. Correlaciona el envío, recepción y primer render por UUID. Registra el máximo de la corrida, con objetivo de 1000 ms desde la observación disponible o el cambio confirmado. Para el silencio, comprueba por separado el plazo de 15 segundos y cuánto tarda en mostrarse.

La verificación de una instalación debe incluir inicio automático, cierre normal, interrupción brusca, recuperación de la comunicación, reenvío sin duplicados y TLS con certificado no confiable. Registra el resultado por separado de las comprobaciones de la API y de las mediciones del prototipo anterior.

En el ensayo local con PostgreSQL 16, `clean verify` aprobó 105 pruebas. Chrome verificó una passkey virtual y Newman aprobó 13 solicitudes y 19 aserciones a través de HTTPS. El trayecto desde el envío por API hasta el render registró 77 ms de máximo con un equipo de ensayo y 134 ms con 20 equipos simulados. El cambio a sin comunicación apareció a los 15,16 s desde la última señal.

El 30/11/2026, `mvn verify` ejecutó 107 pruebas con PostgreSQL 16.15 mediante Testcontainers: 107 aprobadas, sin fallos, errores ni omisiones; el empaquetado de Spring Boot también terminó correctamente. Flyway aplicó V1–V15. `MonitorIntegracionTest` comprobó códigos activos, sustituidos, usados y vencidos y verificó que la consulta de estado no expone el código; también se comprobó que el perfil local inicia la firma efímera de tokens. `node --check`, la sintaxis JSON de la colección Postman y `git diff --check` pasaron. La revisión visual de Ajustes queda pendiente: el servidor local redirigió a inicio de sesión y no había una sesión autenticada disponible para inspeccionar los ajustes.

El ensayo nativo en primer plano rechazó un certificado sin confianza, vinculó el equipo con el certificado reconocido, leyó 14 componentes y rechazó el código de consola reutilizado. PostgreSQL recibió inicio e inventario del ejecutable. En el arranque por `localhost`, la recepción tardó 2092 y 1329 ms, respectivamente. Al repetir por IPv4 local con el mismo ejecutable y certificado válido para esa dirección, tardó 82 y 19 ms. El límite de un segundo queda verificado para el ensayo web con la conexión activa. La instalación como servicio en una PC de laboratorio, los eventos físicos y la comprobación a través del proxy publicado quedan pendientes.

El 01/12/2026 se añadió V16 para asignar `PC-nnn` en una secuencia global bloqueada por transacción y un alta desde Seguridad restringida a Administradores y aulas de la sede activa. `MonitorIntegracionTest` verificó el QR siguiente, el código de un solo uso y su consumo. `mvn verify` terminó con 108 pruebas aprobadas, sin fallos, errores ni omisiones. La compilación y validación de Windows siguió pasando con 7 pruebas Rust, Clippy, `cargo fmt --check`, compilación release y `trazalab --version` (`0.0.2`). `node --check`, la sintaxis JSON de la colección actual y `git diff --check` también pasaron. El alta web aún requiere revisión visual; el instalador MSI, lectura y confirmación WMI, firma del paquete y ensayo de instalación en laboratorio siguen pendientes.

En la continuación del 01/12/2026, V17 añadió la autorización de alta por aula y un solo uso. La pantalla de Seguridad reutiliza el modal de ubicación Torre → Piso → Aula; la serie, fabricante y modelo se detectan con WMI y se confirman en consola. `MonitorIntegracionTest` pasó 6 casos, incluida la vista con sesión real y la emisión HTTP con CSRF y verificación reciente. La última ejecución de `mvn verify` aplicó V1–V17 y aprobó 109 pruebas, sin fallos ni errores. Las 7 pruebas Rust, formato, Clippy, build release y CLI `0.0.2` también pasaron; JavaScript, Postman JSON, sintaxis de PowerShell y `git diff --check` quedaron validados. WiX 5.0.2 generó un MSI x64 de 778 240 bytes, todavía sin firma. No se instaló ni actualizó ese MSI, no se probó WMI en una PC de laboratorio y no se hizo revisión visual en navegador. Durante el cierre de un contenedor de pruebas, una tarea `@Scheduled` registró un error de conexión al limpiar códigos; no produjo fallos en la suite y queda pendiente aislar el cierre de tareas en pruebas.

La prueba real prevista comprende una laptop en el aula A0301. No se ha confirmado en esta sesión su enrolamiento ni el QR asignado. Las migraciones V16 y V17 están integradas; la publicación v0.2.21 verificó el despliegue y los endpoints. Antes del ensayo, comprueba el estado del backend y usa el QR reservado por el servidor, sin asumir que será `PC-002`.

La construcción, instalación, vinculación, actualización manual y estado pendiente de firma del MSI están descritos en `Proyecto/trazalab-monitor/docs/operacion-windows.md`. La guía específica de la integración del backend está en [Monitor Windows](../arquitectura/Monitor-Windows.md).

## Límites conocidos

- La pantalla de escaneo incluye cámara y entrada manual; el formulario de incidencia recibe el QR como texto. La lectura con cámara en dispositivos físicos sigue sin verificarse.
- La sesión identifica la cuenta que registra el evento, pero no verifica quién usa físicamente el equipo; aún no hay validación de piloto.
- La recurrencia se calcula con fallas confirmadas. Las fallas históricas que aún requieren verificación se conservan en el historial.
- Se usan datos sintéticos en una base temporal; no se declara evidencia de uso piloto.

### Disponibilidad, búsqueda y filtros

El 18/11/2026 se ejecutó la suite completa con PostgreSQL 16 y Testcontainers: 53 pruebas aprobadas, sin fallos, errores ni omisiones. Las pruebas combinan búsqueda, estados y aula, comprueban el rechazo de un estado inválido y verifican la paginación para 0, 1, 10, 11, 20, 21 y 31 resultados.

La revisión de interacción en navegador confirmó que seis teclas escritas con 80 ms entre sí generan una sola consulta; los resultados permanecen visibles al buscar y cambiar filtros de estado o aula. La ruta `completo=true` conserva el renderizado del servidor y no dispara una consulta AJAX duplicada. Un error 500 simulado oculta los resultados anteriores y el reintento recupera la lista. La navegación atrás/adelante restaura los filtros. Con JavaScript desactivado, el formulario aplicó el aula y el servidor mostró los resultados por SSR. Se revisaron los tamaños 390 × 844 y 1440 × 1000 sin desbordamiento horizontal. También se comprobó la consulta manual de `PC-001`, su ficha y el avance del formulario de incidencias hasta el paso 2, sin enviar el registro. La cámara física no se probó. Esta revisión no forma parte de la suite automatizada.

### Mantenimientos, incidencias y cuentas

El 28/11/2026, `./mvnw.cmd --batch-mode clean verify` terminó con **72 pruebas aprobadas, 0 fallos, 0 errores y 0 omitidas**, usando PostgreSQL 16 con Testcontainers. Flyway validó y aplicó las siete migraciones en la base temporal; no se añadió ninguna migración.

La revisión local con Playwright cubrió las listas, filtros, estados vacíos, vistas de detalle y asistentes de tres pasos para incidencia y cuatro para mantenimiento. Se revisaron los tamaños 390 × 844 y 1440 × 1000. Se comprobó el rechazo de una descripción vacía con foco en el campo, la verificación de QR, el envío de una incidencia y un mantenimiento preventivo, y la aparición de ambos en sus historiales. Se usó una instancia PostgreSQL 18 desechable en `localhost:55432` con registros sintéticos.

Con una cuenta temporal de rol Docente, el navegador avanzó al paso de descripción sin consultar historial técnico; `GET /api/computadoras/verificacion` respondió 200 y `GET /api/computadoras/historial` respondió 403. Esta revisión local no implica validación piloto.

### Búsqueda en los historiales y selección de equipo

La colección [trazalab-mantenimientos-incidencias.postman_collection.json](trazalab-mantenimientos-incidencias.postman_collection.json) comprueba el buscador como Docente, los permisos de los fragmentos, el filtro de historial por serie y el registro de incidencias y mantenimientos. Incluye la conservación del borrador ante un QR inexistente o una falla de otro equipo y los casos de diagnóstico, cierre y archivo descritos más adelante.

Para repetir el flujo, usa una base local de prueba con cuentas activas Docente, Técnico y Administrador y dos equipos distintos con fallas confirmadas. Configura `baseUrl`, `codigoQr`, `codigoQrOtro`, `aulaBusqueda` y `criterioHistorial` en el entorno local de Postman. Selecciona una serie, marca o modelo del primer equipo como `criterioHistorial`. Sigue la preparación de cookies de [Autenticación y API v1](#autenticación-y-api-v1) y ejecuta las carpetas técnicas en orden.

El 28/11/2026, `./mvnw.cmd clean verify` terminó con **76 pruebas aprobadas, 0 fallos, 0 errores y 0 omitidas**, con PostgreSQL 16.15 en Testcontainers. Newman 6.2.3 ejecutó **24 solicitudes y 29 aserciones sin fallos** contra la aplicación local con PostgreSQL 16 desechable. En PostgreSQL se comprobó la autoría de los tres registros, su asociación al equipo y el vínculo del correctivo con su falla. Las dos solicitudes rechazadas no crearon registros.

Playwright comprobó ambos historiales y asistentes a 320, 390, 768 y 1440 px, con foco visible, teclado y toque emulado, sin desbordamiento horizontal. Los historiales conservaron las filas al perder la conexión y recuperaron los resultados al reintentar. La escritura rápida agrupó las teclas en una consulta tras 300 ms, los cambios de criterio volvieron a la primera página y las respuestas tardías se descartaron. También se verificaron la segunda página, el estado sin coincidencias y la recuperación del criterio al recargar, volver con el navegador o usar Volver desde el detalle.

El selector respondió desde dos caracteres, priorizó el QR exacto y encontró equipos por QR, serie, modelo y aula. Ignoró las respuestas de búsquedas anteriores y se recuperó tras un fallo de red. Como Docente se registró una incidencia sin consultar historial técnico y se conservaron la descripción y la clasificación al cambiar de equipo. Como Técnico se registró un preventivo desde un enlace con QR y un correctivo con la falla del equipo. El cambio de equipo descartó las selecciones de falla y componente y conservó la descripción. Se recuperó el borrador tras el rechazo de una serie de componente duplicada. PostgreSQL confirmó la autoría y los vínculos, y que el envío rechazado no creó un mantenimiento.

### Desplegables y mantenimiento desde una incidencia

La revisión posterior de `./mvnw.cmd clean verify` terminó con **78 pruebas aprobadas, 0 fallos, 0 errores y 0 omitidas**. Newman repitió las 24 solicitudes y 29 aserciones sin fallos. En Playwright se comprobó que **Filtrar** abre el mismo panel desplegable de Disponibilidad en ambos historiales a 320, 390, 768 y 1440 px, que los filtros se aplican al seleccionarlos y que Escape devuelve el foco al botón. También se probó el envío del filtro sin JavaScript y el desplazamiento táctil del menú lateral hasta Reportes a 768 × 360.

Una sesión técnica abrió **Registrar mantenimiento** desde el detalle de una incidencia a 320 px y guardó el correctivo con su falla ya registrada. A 1440 px se comprobó que una incidencia sin falla abre el asistente con el equipo seleccionado y permite guardar un preventivo. PostgreSQL confirmó ambos registros y el vínculo del correctivo con la falla de la incidencia de origen. **Volver** y **Cancelar** regresaron a la incidencia. En la sesión Docente se comprobó que la acción de registro técnico no aparece.

### Edición de incidencias y mantenimiento como Administrador

La ejecución final de `./mvnw.cmd clean verify` del 28/11/2026 terminó con **83 pruebas aprobadas, 0 fallos, 0 errores y 0 omitidas**.

Newman ejecutó **35 solicitudes y 42 aserciones sin fallos** contra una aplicación local con PostgreSQL desechable. Docente consultó su incidencia y recibió 403 al intentar abrir la edición. Administrador recibió el error en el campo de clasificación al enviar un valor inválido, con la descripción enviada todavía visible en el formulario. Guardó estado, descripción y clasificación válida, y la siguiente consulta mostró el aviso de actualización. Desde esa misma incidencia, el Administrador abrió el asistente con el equipo preseleccionado, comprobó las cuatro secciones y registró un preventivo con su aviso de confirmación.

PostgreSQL confirmó la aplicación de Flyway V8 y V9, el estado atendida y la clasificación reportada de la incidencia editada, la autoría original de Docente y la ausencia de un diagnóstico nuevo por esa edición. También confirmó que el preventivo fue registrado por la cuenta Administrador autenticada y quedó asociado al equipo de la incidencia.

Playwright comprobó los avisos al consultar, crear y actualizar una incidencia. La acción de registro abrió un nuevo formulario con el QR de la incidencia previa. Al intentar avanzar sin descripción, el formulario mostró el error junto al campo y le dio el foco. La revisión incluyó 320, 390, 768 y 1440 px. En un caso con diagnóstico previo, PostgreSQL confirmó que cambiar la clasificación reportada conservó la clasificación del diagnóstico.

En esos mismos anchos Playwright comprobó las cuatro secciones del asistente de mantenimiento y la navegación entre ellas. Los errores de equipo, falla, descripción y componente se mostraron junto al campo correspondiente. La verificación incluyó un rechazo del servidor que devolvió el borrador y el registro de un correctivo desde una incidencia con la sesión de Administrador.

En Equipos, Playwright probó la búsqueda por QR, serie, marca, modelo y aula a 320, 390, 768 y 1440 px. Verificó la apertura de fichas por teclado y toque, la coincidencia exacta por QR, la búsqueda con JavaScript desactivado y la recuperación tras desconexión. También comprobó los enlaces de la ficha a los asistentes con el equipo preseleccionado, el rechazo del permiso de cámara y la decodificación simulada de un QR. La cámara física queda pendiente de prueba.

### Diagnóstico, cierre y archivo de incidencias

La primera fila refleja el requisito de V11 y queda pendiente de ejecución; los demás casos amplían la cobertura de V10. Los resultados de las secciones anteriores corresponden a sus ejecuciones originales.

| Requisito | Escenario | Resultado esperado |
|---|---|---|
| RF-05 y RNF-01 | Registrar sin clasificación o elegir «Otros / Otro» sin detalle | El envío sin clasificación o sin detalle personalizado se rechaza. Con una selección válida, el reporte conserva la categoría y queda disponible para diagnóstico sin crear una falla. |
| RF-05 y RNF-01 | Consultar un reporte que menciona una desconexión voluntaria | El asistente sugiere comprobar una acción humana y el diagnóstico permanece por determinar hasta que una cuenta técnica registre la revisión. |
| RF-05 y RNF-03 | Verificar un cable desconectado y documentar la solución | El diagnóstico registra la acción humana, la evidencia, la acción y la cuenta responsable con fecha. La incidencia queda cerrada sin falla comprobada. |
| RNF-01 y RF-03 | Confirmar una falla de sistema con evidencia y un tipo del catálogo | La falla queda vinculada a su incidencia y aparece en el selector de mantenimientos correctivos del equipo. |
| RF-03 | Guardar una intervención vinculada, una autónoma y una con equipo ajeno | Solo la primera cierra la incidencia de origen. La segunda se guarda por separado y la tercera se rechaza sin guardar ni cerrar. |
| RF-01 y RNF-02 | Archivar una incidencia cerrada con motivo | Sale del listado activo y aparece en el de archivadas. Su detalle y su lugar en el historial se conservan. La acción requiere una sesión técnica o administrativa. |
| RF-06 y RNF-01 | Migrar y revisar fallas históricas | V10 conserva las referencias previas. Solo las fallas confirmadas entran en los nuevos correctivos y en la recurrencia. |
| Interfaz de historiales | Comparar estados de incidencias y tipos de mantenimiento en móvil y escritorio | Las etiquetas mantienen su texto y muestran colores distintos para los estados y tipos, incluso al filtrar sin recargar la vista. |

El 28/11/2026, `./mvnw.cmd clean verify` terminó con **92 pruebas aprobadas, 0 fallos, 0 errores y 0 omitidas**. La ejecución final de Newman 6.2.3 completó **52 solicitudes y 61 aserciones sin fallos** contra la misma versión de la aplicación, con PostgreSQL 16.15 desechable y Flyway V10 aplicado.

PostgreSQL confirmó que la incidencia de sistema conservó al reportante original, una falla confirmada y un preventivo vinculado al cerrar y archivar. El diagnóstico y el archivo registraron su responsable y fecha, y el archivo conservó el motivo. La incidencia por desconexión quedó cerrada sin falla comprobada y con la evidencia de la atención. Ambos casos conservaron el estado operativo del equipo. Las solicitudes rechazadas no persistieron borradores.

Playwright verificó los filtros de causa y archivo, incluido el envío sin JavaScript, la consulta y los vínculos de una incidencia archivada, y la selección fija del equipo al iniciar un mantenimiento desde una incidencia. Se comprobaron ambos tipos de mantenimiento y el ajuste de los historiales a 320, 390, 768 y 1440 px.

### Autenticación y API v1

La línea base de V11 se corrigió antes de incorporar el segundo factor. Las pruebas de mantenimiento crean incidencias con una clasificación vigente y las aserciones de vista comprueban el texto y los vínculos del flujo técnico. El 29/11/2026, `mvnw.cmd --batch-mode clean verify` sobre `320f6e8` terminó con **92 pruebas aprobadas, 0 fallos, 0 errores y 0 omitidas** con PostgreSQL temporal. [PR técnica #31](https://github.com/arell-dev/TrazaLab/pull/31)

- [Colección Seguridad y API v1](trazalab-seguridad-api-v1.postman_collection.json). Usa `baseUrl`, `codigoQr` y cuentas de una base aislada. La carpeta de contraseña requiere una cuenta con llave y un almacén de cookies vacío para comprobar el navegador desconocido. Para emitir el JWT desde Postman, autentica una cuenta técnica en el navegador, verifica su llave y copia la cookie completa a `cookieSeguridad` como `TRAZALAB_SESSION=valor`. La carpeta de emisión obtiene el CSRF de Seguridad y guarda temporalmente el JWT en `tokenApi`. Genera un JWT docente desde su sesión web y colócalo en `tokenDocente` antes de probar las restricciones por rol. Ejecuta las consultas dentro de los cinco minutos de cada emisión.
- [Colección Mantenimientos e incidencias](trazalab-mantenimientos-incidencias.postman_collection.json). En perfiles de navegador separados, completa WebAuthn con las cuentas de prueba Docente, Técnico y Administrador. Copia las tres cookies vigentes como nombre y valor en `cookieDocente`, `cookieTecnico` y `cookieAdministrador`, respectivamente. Ejecuta las carpetas en orden para transferir los identificadores de las incidencias entre los roles y comprobar que las escrituras mantienen CSRF.

Usa un entorno de Postman privado sin sincronización para los valores sensibles. Al finalizar, limpia las variables y el almacén de cookies y cierra las sesiones de prueba. [Administración de cookies en Postman](https://learning.postman.com/docs/use/send-requests/response-data/cookies/)

| Requisito | Comprobación | Resultado esperado |
|---|---|---|
| RNF-02, autenticación | Contraseña válida, contraseña incorrecta, cuenta inactiva y límite de intentos | Una cuenta sin llave puede ingresar. Tras registrar una llave, los navegadores no reconocidos requieren verificación. |
| RNF-02, registro y recuperación | Alta con llave FIDO2 o passkey. Pérdida de todas las llaves | La primera llave se registra desde Seguridad. La recuperación invalida las llaves, navegadores y sesiones anteriores. |
| RNF-02, sesión | Cierre, revocación, 30 minutos de inactividad, 8 horas máximas y cambios de cuenta en PostgreSQL | Las solicitudes siguientes pierden acceso web y sus JWT reciben `401`. |
| RNF-02, API | Peticiones con cookie, Bearer válido, JWT inválido y cada rol | Solo el Bearer válido autentica. El permiso del rol determina `200` o `403`. |
| RF-05 y RNF-03, autoría | Reporte, diagnóstico, archivo y mantenimiento | La persistencia conserva al reportante original y registra al responsable autenticado y la fecha de cada acción. |
| RNF-02, CSRF y gestión de llaves | Solicitudes sin CSRF, comprobación WebAuthn vencida y retiro de la última llave | La aplicación rechaza cada modificación y conserva la última credencial. |
| Operación | Migración limpia y desde V11, restauración, sondas y drenaje | Se conservan cuentas e historial. Las sondas mantienen su contrato y las rutas protegidas responden `503` durante el drenaje. |

`MigracionSeguridadIntegracionTest` pasó con PostgreSQL 16.15. La prueba aplica Flyway hasta V11, crea una cuenta técnica con BCrypt y registra una incidencia y un mantenimiento. Luego aplica las migraciones restantes y verifica que se conserven el hash, el rol y los vínculos, y que una sesión se invalide tras modificar contraseña, rol o estado directamente por SQL.

El 03/11/2026 se ejecutaron dos pruebas de `RegistroIncidenciaJpaTest` con PostgreSQL temporal: 2 aprobadas, sin fallos, errores ni omisiones. Los informes originales se conservan en `APFinal - Proyecto Final/evidencias/Pruebas de Funcionalidad` fuera de este repositorio. El resultado corresponde a aquella versión.

El 29/11/2026, `.\mvnw.cmd --batch-mode clean verify` ejecutó 99 pruebas con PostgreSQL 16.15 mediante Testcontainers: 99 aprobadas, sin fallos, errores ni omisiones. Flyway aplicó las migraciones V1 a V13 en una base vacía.

El ensayo aislado de PostgreSQL 16 respaldó una base V11 con datos sintéticos, cambió el arranque a archivos `_FILE` conservando el volumen y restauró el respaldo. Flyway aplicó V12 sobre la restauración y las doce migraciones sobre una base vacía. Se cotejaron los cinco roles, los hashes BCrypt y los vínculos históricos. [Guía operativa](../../deploy/README.md)

El runner de laboratorio comprobó el arranque en red Docker interna, los montajes de secretos de solo lectura, `/api/health` y Flyway V12. Cargó 20 equipos, 60 incidencias, 60 fallas, 60 mantenimientos y 20 componentes con sus asignaciones. La medición autenticada requiere actualizar el cliente del ensayo para completar WebAuthn. [Ensayo de carga aislado](../../deploy/laboratorio/pruebas-carga/README.md)

Un ensayo anterior en Chromium completó el enrolamiento y acceso de cuentas sintéticas administradora y técnica, con un autenticador virtual USB y uno de plataforma. El flujo vigente se comprobó después con un autenticador de plataforma virtual, registrando la primera llave desde Seguridad, entrando de nuevo en el navegador reconocido y verificando la llave desde otro navegador. También se revisaron el toast de cierre de sesión y el aviso de verificación.

El usuario informó que, en el ensayo HTTPS aislado del 29/11/2026, inició sesión, registró una passkey y volvió a acceder correctamente con las cuentas sintéticas administradora y técnica. El ensayo utilizó datos separados de producción. La plataforma concreta y las pruebas en otros dispositivos quedan pendientes de documentar.

Newman 6.2.3 ejecutó la colección Seguridad y API v1 en el entorno local con PostgreSQL. Pasaron **17 solicitudes y 19 aserciones**, incluidas la sesión pendiente, la emisión con CSRF, los cuatro extremos de consulta, los estados `401` y `403` y la invalidación del JWT tras cerrar la sesión. La colección técnica actualizada validó su esquema y scripts. Su ejecución completa con sesiones WebAuthn y dos equipos con fallas confirmadas queda pendiente.

Quedan pendientes las pruebas con una llave física y en otros dispositivos, incluidos escritorio y móvil. Repite el acceso de una cuenta administradora y una operativa tras restaurar la base del entorno de prueba. Comprueba el HTTPS público, el paso de cookies y `Authorization` y los encabezados de caché de las respuestas autenticadas en CloudFront y Caddy.

La versión local posterior verificó con Chromium que una consulta Bearer conserva la cookie y la sesión web. El mismo ensayo comprobó la denegación del retiro de la última llave, la verificación WebAuthn reciente para emitir JWT y los límites de 30 minutos de inactividad y ocho horas. Los plazos se simularon modificando únicamente fechas de la base de ensayo. `JwtSesionIntegracionTest` comprueba la convivencia entre sesión y Bearer, el rechazo de firma alterada, audiencia incorrecta y token vencido, además de los estados `401` y `403` y la invalidación tras desactivar la cuenta.

La suite completa `clean verify` ejecutó 97 pruebas sin fallos ni omisiones. Después se amplió `JwtSesionIntegracionTest`: sus dos pruebas pasaron con PostgreSQL y abarcan los cinco roles y el rechazo de emisor, tipo, identificador de clave y vigencia inválidos. La prueba verifica acceso con Bearer y preservación de la cookie web en una misma secuencia.
