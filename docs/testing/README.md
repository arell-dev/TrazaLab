# Trazabilidad de pruebas de TrazaLab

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

El 19/11/2026, `./mvnw.cmd clean verify` terminó con **64 pruebas aprobadas, 0 fallos, 0 errores y 0 omitidas**. De ellas, 50 corresponden a las seis clases de integración por flujo; las otras 14 abarcan las pruebas de excepciones, health, disponibilidad y concurrencia. Se cotejaron los 48 casos de integración existentes en el punto de partida con los casos divididos y se conservaron sin duplicados. Los resultados están en `target/surefire-reports` y corresponden al estado local probado.

Antes de dividirse por flujo, la clase `RegistroIncidenciaJpaTest` reunía los casos de integración. En esa estructura, la ejecución histórica del 07/11/2026 terminó con **25 pruebas aprobadas**; la del 17/11/2026, con **41 pruebas aprobadas**; y la suite de la PR #21, con **50 pruebas aprobadas** el 18/11/2026. Después se restauró V7 al SQL ya aplicado para conservar su checksum; la verificación posterior terminó con **49 pruebas aprobadas, 0 fallidas, 0 errores y 0 omitidas**. El 19/11/2026 se registraron **64 pruebas aprobadas** en la estructura anterior a la división. Los resultados históricos corresponden a esas versiones y se conservan como evidencia de sus ejecuciones.

La prueba V5→V7 verifica que `PC-001` ubicado en `LAB-01` pase a `A0301` y que otro equipo en `LAB-01` permanezca allí. En la base local, Flyway validó el esquema en v7 sin ejecutar migraciones y la aplicación arrancó con `/api/health` respondiendo correctamente. Las pruebas usan PostgreSQL temporal y no acreditan un piloto real.

La suite también contiene pruebas para login correcto con una cuenta insertada en PostgreSQL, contraseña incorrecta, cuenta inactiva, redirección de usuarios anónimos, acceso de Docente a la verificación mínima del equipo y rechazo de su consulta de historial técnico. `administracionWebDeCuentasQuedaDeshabilitada` comprueba que las rutas web de gestión de usuarios devuelven 403 incluso a un administrador. La configuración de prueba crea el hash BCrypt en la base temporal; las cuentas se insertan en PostgreSQL temporal para cada ejecución.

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
| RNF-02, autenticación desde PostgreSQL | `loginCorrectoRedirigeAlPanelDeDisponibilidad` y `rechazaContrasenaIncorrectaYCuentaInactiva` | Crea una cuenta activa con hash BCrypt en la base temporal y comprueba login correcto, clave incorrecta y cuenta inactiva. | Ejecutado (17/11/2026) |
| RNF-02, autorización de cuentas | `administracionWebDeCuentasQuedaDeshabilitada` | Comprueba 403 en las rutas web de cuentas, incluso para un administrador. | Ejecutado (28/11/2026) |

La suite también cubre paginación estable, límites de página, historial por QR y asociación del usuario autenticado. La salida efectiva se debe volver a consultar después de cada cambio; esta matriz no sustituye el XML de Surefire.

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

La revisión local con Playwright cubrió las listas, filtros, estados vacíos, vistas de detalle y asistentes de tres pasos para incidencia y cuatro para mantenimiento. Se revisaron los tamaños 390 × 844 y 1440 × 1000. Se comprobó el rechazo de una descripción vacía con foco en el campo, la verificación de QR, el envío de una incidencia y un mantenimiento preventivo, y la aparición de ambos en sus historiales. Se usó una instancia PostgreSQL 18 desechable en `localhost:55432`, aislada de la base configurada por `.env`; los registros sintéticos de esa instancia no son datos de la aplicación del usuario.

Con una cuenta temporal de rol Docente, el navegador avanzó al paso de descripción sin consultar historial técnico; `GET /api/computadoras/verificacion` respondió 200 y `GET /api/computadoras/historial` respondió 403. Esta revisión local no implica validación piloto.

### Búsqueda en los historiales y selección de equipo

La colección [trazalab-mantenimientos-incidencias.postman_collection.json](trazalab-mantenimientos-incidencias.postman_collection.json) comprueba el buscador como Docente, los permisos de los fragmentos, el filtro de historial por serie y el registro de incidencias y mantenimientos. Incluye la conservación del borrador ante un QR inexistente o una falla de otro equipo y los casos de diagnóstico, cierre y archivo descritos más adelante.

Para ejecutarla, usa una base local de prueba con cuentas activas Docente, Técnico y Administrador y dos equipos distintos con fallas confirmadas. Configura `baseUrl`, `correoDocente`, `contrasenaDocente`, `correoTecnico`, `contrasenaTecnico`, `correoAdministrador`, `contrasenaAdministrador`, `codigoQr`, `codigoQrOtro`, `aulaBusqueda` y `criterioHistorial` en el entorno local de Postman. Selecciona una serie, marca o modelo del primer equipo como `criterioHistorial`. Ejecuta la colección completa en orden con el ejecutor de Postman o Newman. Las solicitudes de login y registro comprueban el estado 302 sin seguir la redirección.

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
