# Pruebas de seguridad seleccionadas

Este documento explica cinco casos representativos de la suite automatizada. Las pruebas de caja negra comprueban respuestas ante solicitudes y credenciales; la de caja blanca examina además una regla del servicio y sus efectos en la persistencia. La clasificación describe el enfoque empleado aquí, no pretende demostrar cobertura completa.

La [trazabilidad general](../README.md) registra que el 01/12/2026 se ejecutaron 109 pruebas sin fallos, errores ni omisiones. Esa es evidencia histórica de la suite, no una ejecución nueva de este documento ni una auditoría integral. Las pruebas usan datos de ensayo; los accesos con `@WithMockUser` simulan la identidad y no prueban el ingreso real del usuario.

## 1. Acceso anónimo a incidencias

- **Enfoque:** caja negra, autorización web.
- **Prueba:** [`usuarioAnonimoDebeIniciarSesionParaConsultarIncidencias`](../../../src/test/java/com/utp/trazalab/integration/UsuarioIntegracionTest.java#L42).
- **Entrada y resultado esperado:** un usuario anónimo solicita `GET /incidencias`; recibe una redirección a `/usuarios/login`.
- **Cómo fallaría la prueba:** si la respuesta no es una redirección o apunta a otra ruta, por ejemplo si entrega la página protegida directamente, las aserciones fallan.
- **Importancia:** reduce la exposición del historial de incidencias sin autenticación. La comprobación se limita a esa ruta y solicitud.

## 2. Permisos del docente sobre el historial

- **Enfoque:** caja negra, autorización por rol.
- **Prueba:** [`docentePuedeVerificarEquipoSinAccederAlHistorialTecnico`](../../../src/test/java/com/utp/trazalab/integration/UsuarioIntegracionTest.java#L18).
- **Entrada y resultado esperado:** con identidad docente simulada y el QR de prueba, la verificación del equipo devuelve `200` e incluye el QR, mientras la consulta de historial devuelve `403`.
- **Cómo fallaría la prueba:** si la verificación autorizada deja de funcionar, no incluye el QR, o si el historial deja de responder con `403`.
- **Importancia:** comprueba que verificar un equipo no otorgue automáticamente acceso a su historial técnico.

## 3. Protección CSRF de un diagnóstico

- **Enfoque:** caja negra, protección de una operación web.
- **Prueba:** [`conservaElSintomaReportadoYResuelveConfiguracionSinCrearUnaFalla`](../../../src/test/java/com/utp/trazalab/integration/IncidenciaIntegracionTest.java#L79), especialmente las solicitudes desde la [línea 92](../../../src/test/java/com/utp/trazalab/integration/IncidenciaIntegracionTest.java#L92).
- **Entrada y resultado esperado:** una solicitud de diagnóstico con sesión técnica simulada y sin token CSRF recibe `403`; el mismo flujo con CSRF válido alcanza la validación del formulario.
- **Cómo fallaría la prueba:** si se acepta el POST sin token, o si la solicitud con token no llega a la validación esperada, fallan las aserciones respectivas.
- **Importancia:** ayuda a detectar que una petición no acompañada del token exigido pueda ejecutar cambios desde una sesión autenticada. No prueba todos los endpoints ni todos los ataques CSRF.

## 4. Identidad y operaciones técnicas en el servicio

- **Enfoque:** caja blanca, reglas y efectos internos.
- **Prueba:** [`elServicioCompruebaLaCuentaYRestringeCambiosTecnicosAlRolAutorizado`](../../../src/test/java/com/utp/trazalab/integration/IncidenciaIntegracionTest.java#L60).
- **Entrada y resultado esperado:** una identidad con ID y correo discordantes recibe `AccessDeniedException` y no crea incidencias. Después, el reportante no autorizado recibe la misma excepción al intentar revisar, diagnosticar o archivar; la incidencia permanece en estado `REGISTRADA`.
- **Cómo fallaría la prueba:** si no se lanza la excepción en alguna operación, si se guarda una incidencia con identidad discordante o si el estado final cambia.
- **Importancia:** verifica la defensa en la capa de servicio y la ausencia de esos efectos en la base, incluso al invocar la lógica directamente.

## 5. Rechazo de tokens y cuentas inválidas

- **Enfoque:** caja negra sobre la API, con preparación controlada de sesión y datos.
- **Prueba:** [`bearerConservaLaSesionWebYRechazaJwtInvalidos`](../../../src/test/java/com/utp/trazalab/usuarios/security/JwtSesionIntegracionTest.java#L67); las comprobaciones de respuesta empiezan en la [línea 87](../../../src/test/java/com/utp/trazalab/usuarios/security/JwtSesionIntegracionTest.java#L87).
- **Entrada y resultado esperado:** el token válido permite la búsqueda autorizada; se rechazan con `401` la ausencia de token, uno alterado y los casos de audiencia, vigencia, emisor, tipo o clave incorrectos. Tras inactivar la cuenta, también se rechaza el token. La consulta de historial no permitida al docente devuelve `403`.
- **Cómo fallaría la prueba:** si una respuesta difiere del código esperado, por ejemplo si un token alterado recibe `200` o se niega la búsqueda válida.
- **Importancia:** comprueba autenticación y permisos sobre ejemplos concretos de credenciales inválidas. La sesión se prepara mediante acceso de prueba a la base, por lo que este caso no reemplaza una prueba completa de WebAuthn o del navegador.

## Reproducción

Desde la raíz de `Proyecto/trazalab`, con Java, Maven Wrapper y Docker disponibles:

```powershell
.\mvnw.cmd "-Dtest=UsuarioIntegracionTest,IncidenciaIntegracionTest,JwtSesionIntegracionTest" test
```

El comando ejecuta las clases completas, no solo los métodos seleccionados. Revise el resumen y los informes de `target/surefire-reports`, incluidos los casos omitidos; tener las pruebas escritas no acredita su ejecución. La documentación de seguridad, las observaciones del taller y su levantamiento deben acompañarse de evidencias específicas cuando el docente las solicite.
