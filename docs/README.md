# Documentación de TrazaLab

Consulta estas guías junto con el código y las migraciones de la versión revisada. Los resultados fechados describen una ejecución concreta y no sustituyen una nueva verificación.

| Necesidad | Documento |
|---|---|
| Arquitectura, módulos y flujos | [Arquitectura](arquitectura/Arquitectura.md) |
| Integración del monitor Windows | [Monitor Windows](arquitectura/Monitor-Windows.md) |
| Requisitos y evidencia | [Matriz de trazabilidad](Matriz%20Trazabilidad.md) |
| Pruebas y colecciones Postman | [Pruebas](testing/README.md) |
| Acceso, seguridad y límites | [Seguridad y límites](Seguridad%20y%20Limites.md) |
| Dependencias y fuentes | [Versiones y fuentes](Versiones%20y%20Fuente.md) |
| Base de datos local y migraciones | [Base de datos](../database/README.md) |
| Infraestructura e incidentes | [Despliegue](../deploy/README.md), [publicación](../deploy/publicacion/README.md) e [integración AWS](integracion-aws/README.md) |

El [diagrama editable](arquitectura/Diagrama%20Arquitectura%20y%20Trazabilidad.drawio) es una referencia histórica: contrástalo con la arquitectura y el monitor actuales antes de utilizarlo.

## Evidencia y antecedentes

| Estado | Significado |
|---|---|
| Implementado | Existe código para el comportamiento indicado. |
| Probado | Un caso se ejecutó y se registró su resultado para una versión concreta. |
| Diseñado | Existe una propuesta que no acredita código funcional. |
| Pendiente | Falta trabajo o verificación para cerrar el punto. |

Las pruebas con Testcontainers no acreditan un piloto ni datos reales de laboratorio. Los historiales de [arquitectura y herramientas](Historial%20Arquitectura%20y%20Herramientas.md) y [flujos y rendimiento](Historial%20Flujos%20y%20Rendimiento.md) conservan observaciones de sus fechas; no representan necesariamente el estado actual.
