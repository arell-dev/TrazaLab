# Pruebas de software seleccionadas

Este documento explica una muestra de pruebas de integración del sistema. Cada enlace lleva al método de prueba y a sus verificaciones en el código. No representa todas las pruebas ni un porcentaje de cobertura del producto.

Las pruebas de **caja negra** se describen desde la entrada y el resultado observable. Las de **caja blanca** también examinan estados internos de persistencia o decisiones concretas del procesamiento. Una prueba de integración puede combinar ambos enfoques.

## 1. Registro de una incidencia válida

- **Enfoque:** caja negra, con comprobación de persistencia.
- **Prueba:** [registraYRecuperaLaIncidenciaEnPostgresql](../../../src/test/java/com/utp/trazalab/integration/IncidenciaIntegracionTest.java#L40).
- **Caso y resultado esperado:** al registrar «No enciende.» para el equipo de prueba, se recupera una incidencia con el identificador creado, la descripción, un usuario activo y el QR correspondiente.
- **Cómo fallaría:** si no se guarda, se guarda más de una, o alguno de esos datos no coincide, una aserción falla. Un error de base de datos o del servicio también impide completar el caso.
- **Importancia:** demuestra que un reporte válido se puede recuperar asociado al equipo, base de su historial técnico. No verifica por sí sola la pantalla ni un piloto real.

## 2. Descripción vacía

- **Enfoque:** caja negra, con comprobación interna de no persistencia.
- **Prueba:** [rechazaDescripcionVaciaSinGuardar](../../../src/test/java/com/utp/trazalab/integration/IncidenciaIntegracionTest.java#L54).
- **Caso y resultado esperado:** al enviar una descripción compuesta solo por espacios, el servicio lanza `IllegalArgumentException` y la tabla permanece sin incidencias.
- **Cómo fallaría:** si no se lanza la excepción esperada o queda un registro guardado, falla la aserción correspondiente. No comprueba el texto del error mostrado en la interfaz.
- **Importancia:** evita aceptar reportes sin información útil y comprueba que el rechazo no deje datos incompletos.

## 3. Reemplazo de un componente

- **Enfoque:** caja blanca, por las consultas directas al estado de las tablas tras la operación.
- **Prueba:** [instalarYReemplazarComponenteMantieneHistorialDeAsignaciones](../../../src/test/java/com/utp/trazalab/integration/MantenimientoIntegracionTest.java#L132).
- **Caso y resultado esperado:** tras instalar y reemplazar la memoria, la asignación anterior tiene fecha de retiro, la nueva queda activa, el equipo permanece operativo y existen tres registros en `mantenimiento_componente`.
- **Cómo fallaría:** una fecha de retiro ausente, una nueva asignación no activa, un estado distinto o un número incorrecto de movimientos provoca el fallo de la aserción. No demuestra que se haya realizado físicamente el reemplazo.
- **Importancia:** protege la trazabilidad de los componentes anteriores y actuales sin borrar el historial de mantenimiento.

## 4. Recurrencia por equipo y tipo de falla

- **Enfoque:** caja blanca y caja negra: contrasta el servicio y la vista de base de datos, y después consulta la página del reporte.
- **Prueba:** [clasificaFallasYCalculaRecurrenciaPorEquipoYTipoEnElPeriodo](../../../src/test/java/com/utp/trazalab/integration/ReporteIntegracionTest.java#L92).
- **Caso y resultado esperado:** dos fallas confirmadas del mismo tipo y equipo producen una recurrencia de frecuencia 2; una falla de otro tipo no forma recurrencia por sí sola y la fila histórica sin diagnóstico no incrementa esa frecuencia. La página responde correctamente y muestra el equipo y un resultado.
- **Cómo fallaría:** si se cuentan registros no confirmados, se mezclan los tipos, la frecuencia es distinta o la página no devuelve el contenido esperado, falla alguna aserción.
- **Importancia:** evita interpretar cada incidencia o registro histórico como una falla confirmada y producir reportes engañosos.

## Ejecución y evidencia

Desde la raíz de `Proyecto/trazalab`, con Docker Desktop activo para PostgreSQL mediante Testcontainers:

```powershell
.\mvnw.cmd "-Dtest=IncidenciaIntegracionTest,MantenimientoIntegracionTest,ReporteIntegracionTest" test
```

El comando ejecuta las clases completas, no solo los cuatro métodos explicados. Comprueba los resultados en `target/surefire-reports`; un fallo de entorno no demuestra por sí mismo un defecto funcional. La [matriz y registro de ejecución](../README.md) documentan una ejecución local del 01/12/2026 de 109 pruebas sin fallos, errores ni omisiones. Ese registro corresponde a ese momento; para afirmar resultados actuales hay que ejecutar y conservar el reporte nuevo.
