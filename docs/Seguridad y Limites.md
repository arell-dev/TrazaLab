# Seguridad y límites de TrazaLab

## Acceso web

`POST /usuarios/login` verifica la contraseña BCrypt de una cuenta activa en PostgreSQL. Una cuenta sin llave puede entrar y configurar su primera passkey desde Seguridad. Tras registrarla, el navegador queda reconocido por 90 días. Al entrar desde un navegador desconocido se solicita la llave FIDO2 o passkey y la sesión provisional dura hasta diez minutos. Los desafíos vencen tras dos minutos, se consumen una sola vez y se vinculan a la cuenta y a su sesión. Los formularios y las solicitudes de WebAuthn requieren CSRF.

Spring Session JDBC guarda la sesión en PostgreSQL. `TRAZALAB_SESSION` es una cookie opaca con `HttpOnly` y `SameSite=Lax`. En producción también lleva `Secure`. Su identificador se renueva después de validar la contraseña y al completar el segundo factor. La sesión caduca tras 30 minutos de inactividad o tras 8 horas desde la validación de la contraseña.

En `/usuarios/seguridad` se pueden consultar y revocar las sesiones propias y registrar la primera llave. Añadir otra llave, retirar una o emitir un JWT exige una comprobación WebAuthn de los últimos cinco minutos. Para retirar una llave desde la interfaz debe quedar otra registrada. El cierre y la revocación de una sesión invalidan también sus JWT. Los cambios de contraseña, rol o estado invalidan las sesiones y los navegadores reconocidos, incluidos los cambios aplicados directamente a PostgreSQL.

En producción, configura `trazalab.security.webauthn.rp-id` con el dominio para el que se emitirán las credenciales y `trazalab.security.webauthn.origin` con el origen HTTPS público exacto. En desarrollo el origen predeterminado es `http://localhost:8080` y el RP ID es `localhost`. Las llaves registradas se vinculan al RP ID de su entorno. [Spring Security WebAuthn](https://docs.spring.io/spring-security/reference/servlet/authentication/passkeys.html)

## Activación y recuperación

La primera llave se registra desde Seguridad. El navegador solicita un autenticador compatible, como Windows Hello o una llave FIDO2. Si se pierden todas las llaves, el operador verifica la identidad de la persona y ejecuta el mismo JAR del entorno con su configuración externa de PostgreSQL. En Windows:

   ```powershell
   $secretosTrazaLab = Join-Path $env:LOCALAPPDATA 'TrazaLab\db'
   $configTrazaLab = 'configtree:' + $secretosTrazaLab.Replace('\', '/') + '/'
   java -jar .\target\trazalab-0.0.1-SNAPSHOT.jar "--spring.config.import=$configTrazaLab" --spring.profiles.active=operacion-seguridad --spring.main.web-application-type=none --trazalab.operacion.usuario=cuenta@ejemplo.test --trazalab.operacion.recuperar=true
   ```

Este modo revoca las llaves anteriores, los navegadores reconocidos y las sesiones activas. La persona ingresa con su contraseña y registra una nueva llave desde Seguridad.

El alta de cuentas y los cambios de contraseña, estado o rol se realizan en PostgreSQL. [Administración de cuentas](../database/README.md#administrar-cuentas-de-acceso) · [NIST SP 800-63B-4](https://pages.nist.gov/800-63-4/sp800-63b/events/)

## API de consulta

`POST /usuarios/seguridad/tokens` devuelve el JWT en `token`, el esquema `Bearer` en `tipo` y `300` segundos en `expiraEn`. Envía el token en `Authorization: Bearer <token>`. Para continuar después de su vencimiento, emite otro desde Seguridad con WebAuthn reciente. Las rutas de esta sección son de consulta; las operaciones técnicas de trazabilidad se realizan con la sesión web. La API del monitor tiene credenciales y operaciones propias.

En el perfil local, si no se configura `trazalab.security.jwt.private-key`, TrazaLab genera una clave RSA de 3072 bits solo en memoria para permitir probar la emisión. Los tokens emitidos dejan de verificarse al reiniciar la aplicación. Los perfiles distintos de `local` requieren una clave privada configurada; producción falla al iniciar si falta. No uses la clave temporal local para integrar clientes persistentes.

| Consulta | Parámetros | Roles |
|---|---|---|
| `GET /api/v1/computadoras/buscar` | `texto` | Todos |
| `GET /api/v1/computadoras/verificacion` | `codigoQr` | Todos |
| `GET /api/v1/computadoras/historial` | `codigoQr` | Administrador, Técnico de Soporte, Técnico de Laboratorio, Responsable |
| `GET /api/v1/mantenimientos/equipo` | `codigoQr`, `fallaId` opcional, `incidenciaId` opcional | Administrador, Técnico de Soporte, Técnico de Laboratorio |

El token se firma con RS256. El servidor comprueba `alg`, `kid`, `typ` (`at+jwt`), emisor, audiencia `trazalab-api`, vigencia y vínculo del usuario con la sesión activa. `sid` identifica el registro interno de esa sesión. Los permisos se consultan en PostgreSQL al procesar la solicitud. El servidor devuelve `401` cuando falta un Bearer válido y `403` cuando la cuenta identificada carece del permiso. [Spring Security Resource Server](https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html) · [RFC 8725](https://www.rfc-editor.org/rfc/rfc8725.html)

## Identidad del monitor

Un Administrador con verificación reciente emite desde Seguridad un código de instalación de un solo uso, con vigencia de 15 minutos, para un equipo existente o para autorizar un alta en un aula. La identidad creada en el enrolamiento se usa para las señales y eventos del agente. La sesión de consola utiliza un código distinto, de un solo uso y vigencia de 60 minutos. La revocación de una instalación invalida su identidad. Los códigos y credenciales no deben guardarse en registros ni capturas. El flujo y sus límites se describen en [Monitor Windows](arquitectura/Monitor-Windows.md).

### Rotación de firma JWT

La aplicación firma con una clave RSA privada PKCS#8. `kid` es la huella JWK SHA-256 de su clave pública. El directorio definido por `trazalab.security.jwt.trusted-keys` admite claves públicas RSA X.509 en archivos `.pem` para verificar tokens emitidos durante la rotación. Mantén la clave privada en el Secret `trazalab-jwt` y monta las claves públicas de transición en un directorio de solo lectura.

1. Genera el nuevo par de claves en un host de operación. Agrega las claves públicas antigua y nueva al directorio de confianza antes de cambiar la clave de firma. Aplica la configuración a todas las instancias y comprueba que siguen aceptando el JWT vigente.
2. Cambia la clave privada del Secret y reinicia el despliegue. Obtén un JWT nuevo y confirma su `kid` y una consulta autorizada por HTTPS. Comprueba que el token anterior sigue siendo válido mientras dure su vigencia.
3. Pasados cinco minutos desde que salió la última instancia con la clave anterior, retira su clave pública del directorio y aplica el cambio a todas las instancias. Confirma que el JWT nuevo funciona y que el anterior recibe `401`.

Si se compromete una clave, suspende el tráfico autenticado hasta retirar toda instancia que la acepte. Reemplaza la clave de firma y retira la pública comprometida del directorio de confianza antes de volver a habilitar el tráfico. Comprueba `401` con un token que se hubiera firmado con la clave retirada y que aún estuviera dentro de su vigencia. [RFC 7638](https://www.rfc-editor.org/rfc/rfc7638.html) · [Guía de despliegue](../deploy/README.md)

## Trazabilidad y permisos

- Las incidencias se pueden registrar y consultar desde los cinco roles. El servicio obtiene al reportante autenticado y valida el equipo y el síntoma. La edición conserva al reportante original y los vínculos técnicos.
- Administrador, Técnico de Soporte y Técnico de Laboratorio pueden editar, diagnosticar y archivar incidencias y registrar mantenimientos. El archivo exige una incidencia cerrada y un motivo. El diagnóstico, archivo y mantenimiento conservan al responsable y su fecha.
- El mantenimiento correctivo requiere una falla confirmada de la misma computadora. La intervención vinculada y el cierre de la incidencia se guardan en una transacción.
- Reportes y las fichas de equipos están disponibles para los roles técnicos, Administrador y Responsable. La disponibilidad y la verificación de equipos están disponibles para los cinco roles.
- Los registros de autenticación contienen la acción y el resultado. Las contraseñas, los códigos de activación y los JWT deben mantenerse fuera de los registros.
- `/health`, `/db-health` y `/api/health` conservan sus funciones de diagnóstico público. Durante el drenaje, las nuevas solicitudes autorizadas a rutas protegidas reciben `503`.

## Límites de seguridad actuales

- La autoría acredita la cuenta que registró o ejecutó la acción. La identificación de quien usó físicamente el equipo requiere evidencia adicional.
- La cámara para escanear QR requiere permisos y un contexto seguro. La validación en dispositivos físicos está pendiente.
- El historial breve devuelve los datos básicos del equipo y hasta cinco incidencias recientes con descripción, fecha y estado.
- El entorno de desarrollo en `localhost` es para pruebas locales. La operación remota usa el despliegue HTTPS.
- El piloto debe validar el flujo completo con personal y equipos de laboratorio, incluidos el enrolamiento, la reconexión y la recuperación de la cola del monitor. La integración implementada y las pruebas registradas no acreditan ese piloto.

## Próximas medidas

Antes de publicar, ensaya respaldo y restauración, enrola una cuenta administradora y una operativa en el entorno de prueba y comprueba las consultas mediante el HTTPS público. CloudFront y Caddy deben conservar las cookies, `Authorization` y el método, y desactivar la caché de respuestas autenticadas. [Guía de despliegue](../deploy/README.md)

Para los requisitos pendientes y sus evidencias, consulta la [matriz de trazabilidad](Matriz%20Trazabilidad.md).
