# Integración de TrazaLab con AWS

Este documento explica la arquitectura, los enlaces, GitHub Actions y las consolas de AWS. Las observaciones detalladas de recursos y la publicación `v0.0.12` corresponden a la consulta del 24/11/2026 en `us-east-2`; son evidencia histórica, no el estado actual de la infraestructura.

El 01/12/2026 se publicó `v0.2.21` desde el commit `fddbe2be8579b48e49d0e8e5284319c91aac0c16`. El [run 46626517723](https://github.com/arell-dev/TrazaLab/actions/runs/46626517723) terminó correctamente y SSM `9981a770-8ecf-401f-8bce-4ba6db4d9d8c` confirmó el despliegue. La secuencia del primer intento y la evidencia del respaldo, rollout y salud están en [Publicación y despliegue](../../deploy/publicacion/README.md#v0221). El estado actual de EC2 y Kubernetes debe consultarse en AWS.

## Enlaces de acceso

| Enlace | Qué abre | Cómo funciona |
|---|---|---|
| [Panel de encendido](https://d2ltkzmo83k169.cloudfront.net/) | Consola para operadores de TrazaLab. | CloudFront distribuye los archivos estáticos guardados en un bucket S3 privado. El inicio de sesión se realiza con Amazon Cognito. Las operaciones del panel usan una API aparte. El panel respondió HTTP 200 durante la comprobación del 24/11/2026. |
| [Inicio de sesión de TrazaLab](https://d1uf8hl2efayr4.cloudfront.net/usuarios/login) | Aplicación web de trazabilidad. | CloudFront recibe HTTPS y reenvía las solicitudes a un origen EC2 protegido por HTTPS. Caddy filtra el acceso al origen y dirige las solicitudes válidas a Spring Boot. La solicitud de esta ruta agotó el tiempo de espera durante la comprobación. EC2 figuraba detenida en ese momento, por lo que la aplicación no estaba disponible desde ese enlace. |

Los dos enlaces llevan a servicios distintos. Cognito autentica a los operadores del panel. La aplicación TrazaLab mantiene su propio inicio de sesión y sus usuarios de trabajo.

## Arquitectura

```mermaid
flowchart LR
    usuario[Usuario de TrazaLab] --> appcf[CloudFront de la aplicación]
    appcf -->|HTTPS| caddy[Caddy en EC2]
    caddy --> k3s[K3s]
    k3s --> spring[Spring Boot]
    k3s --> postgres[PostgreSQL 16]
    postgres --> ebs[Volumen EBS cifrado de datos]

    operador[Operador] --> panelcf[CloudFront del panel]
    panelcf --> panel[Sitio estático en S3 privado]
    operador --> cognito[Amazon Cognito]
    panel --> api[API Gateway con autorización JWT]
    cognito -. token .-> api
    api --> lambda[AWS Lambda]
    lambda --> ec2[Inicio y estado de EC2]
    lambda --> coord[DynamoDB: coordinador e historial]
    eventos[Transiciones EC2] --> eb[EventBridge]
    eb --> lambda
    lambda --> logs[CloudWatch Logs]

    actions[GitHub Actions] -->|OIDC y credenciales temporales| iam[Rol IAM de publicación]
    iam --> ecr[Amazon ECR: imagen por digest]
    iam --> ssm[AWS Systems Manager]
    ssm --> ec2
    ec2 -->|pull y rollout| k3s
    ec2 -->|respaldo y restauración verificada| s3backup[Bucket S3 de respaldos]
```

La aplicación está alojada en una instancia EC2 `t3.small` en Ohio (`us-east-2`). K3s ejecuta el backend Spring Boot y PostgreSQL 16. PostgreSQL conserva sus datos en un volumen EBS de 10 GiB cifrado, separado del volumen raíz. El servicio PostgreSQL no se publica como endpoint público. Caddy funciona como proxy HTTPS en el ingreso de la aplicación.

El panel se aloja por separado de EC2. Su distribución CloudFront sirve contenido de un bucket S3 privado mediante Origin Access Control. Así, el panel puede cargar mientras la instancia de la aplicación está detenida. Cognito controla el acceso de los operadores a las rutas de API Gateway. Lambda se encarga de consultar y solicitar el encendido de la instancia. DynamoDB guarda el bloqueo compartido para coordinar el panel, el apagado y las publicaciones. EventBridge avisa a Lambda cuando EC2 cambia de estado.

## Cómo se integró

1. **Aplicación e infraestructura de cómputo.** Se desplegó TrazaLab en Spring Boot dentro de K3s sobre EC2. Los manifiestos de Kubernetes definen TrazaLab, PostgreSQL y el volumen persistente. El volumen de datos de PostgreSQL tiene cifrado y sobrevive a la terminación de la instancia.
2. **Entrada HTTPS.** La distribución CloudFront de la aplicación tiene un origen HTTPS. Caddy acepta las solicitudes de CloudFront que incluyen la cabecera configurada en el origen, elimina esa cabecera antes de reenviar la solicitud y responde HTTP 403 si falta. El valor secreto de la cabecera se obtiene de la configuración de EC2 y no se publica en este documento.
3. **Respaldo y recuperación.** Durante una publicación, el helper ejecutado en EC2 genera el respaldo de PostgreSQL y lo sube a S3 con cifrado SSE-S3 y SHA-256. Descarga la misma versión y la restaura en un PostgreSQL aislado. Si no confirma la restauración, el despliegue no continúa.
4. **Panel de operación.** Dos plantillas de CloudFormation mantienen separadas la distribución y el bucket del sitio estático, y los recursos de control. La pila de control contiene Cognito, API Gateway, Lambda, DynamoDB, la regla EventBridge y los permisos correspondientes. El panel se configura con los valores de salida de esas pilas, como el identificador del User Pool y la URL de la API.
5. **Acceso de GitHub a AWS.** GitHub Actions utiliza OIDC para asumir el rol IAM `trazalab-github-deploy` con credenciales temporales. La confianza del rol está restringida al repositorio y al ambiente `produccion`. El workflow valida la cuenta y región antes de acceder a ECR, EC2, DynamoDB y Systems Manager.

La infraestructura del panel y sus artefactos se publican por un procedimiento separado. `release.yml` despliega el backend en K3s. No crea ni actualiza por sí mismo la función Lambda del panel o los archivos estáticos del bucket S3.

## Qué hace GitHub Actions

El repositorio contiene dos workflows principales:

### Integración continua

El workflow [`ci.yml`](https://github.com/arell-dev/TrazaLab/blob/main/.github/workflows/ci.yml) se ejecuta en cada push y pull request. También puede ser llamado por el workflow de publicación para verificar un commit concreto.

- Instala las dependencias del panel con Node.js 22, ejecuta sus pruebas y compila los archivos estáticos.
- Configura Java 21, ejecuta Maven y las pruebas de integración con Testcontainers, y valida los scripts y las barreras del despliegue.
- Construye la imagen de la aplicación y la inicia con PostgreSQL 16 para comprobar sus endpoints de salud.
- En la publicación, guarda la imagen validada como un artefacto para que el job de despliegue use exactamente ese resultado.

Un push a `main` ejecuta CI, pero no publica una nueva versión en AWS.

### Publicación

El workflow [`release.yml`](https://github.com/arell-dev/TrazaLab/blob/main/.github/workflows/release.yml) se ejecuta al publicar una etiqueta Git `vX.Y.Z`. También ofrece `workflow_dispatch` para reintentar una etiqueta existente desde `main` cuando el estado del intento anterior se ha conciliado.

1. Valida el formato SemVer, la progresión respecto de la última Release estable y que el commit de la etiqueta ya esté integrado en `main`.
2. Llama a CI para volver a verificar ese commit y producir el artefacto de imagen.
3. En el ambiente `produccion`, solicita a GitHub un token OIDC. AWS lo intercambia por credenciales temporales del rol IAM de publicación, sin claves AWS permanentes guardadas como secretos del repositorio.
4. Publica la imagen verificada en el repositorio ECR `trazalab`. El workflow utiliza el digest inmutable de la imagen y no reconstruye ni sustituye una etiqueta de versión que ya existe.
5. Adquiere en DynamoDB el permiso compartido de despliegue. Si EC2 está detenida, solicita su encendido y espera a que Systems Manager reconozca la instancia.
6. Ejecuta el documento restringido de Systems Manager `TrazaLabDeploy`. En EC2 se comprueban los manifiestos autorizados, el volumen y la PVC de PostgreSQL, el respaldo restaurable, el digest y la disponibilidad del rollout.
7. Al verificar `/health`, `/db-health` y `/api/health`, guarda la versión, el commit, el digest y el identificador de SSM en DynamoDB. También intenta registrar el evento en CloudWatch Logs y libera el coordinador después de confirmar SSM.
8. GitHub crea la Release después de que el despliegue quede verificado.

La publicación se serializa para evitar dos despliegues simultáneos. Ante un resultado incierto después de enviar un comando SSM, se debe comprobar el comando, el estado de EC2, el digest, el rollout, la PVC y el respaldo antes de iniciar un reintento.

## Publicación `v0.0.12` observada

GitHub y AWS registran que la Release `v0.0.12` se publicó el 24/11/2026 a las 04:22 UTC, sobre el commit `8a77b694a1843d9ee8d9b9dfeabff516b77ba76a`. La ejecución [45325399641](https://github.com/arell-dev/TrazaLab/actions/runs/45325399641) terminó correctamente. En ECR, `v0.0.12` apunta al digest `sha256:0cd5f355dc7b2a369e2f0d362b5544f63ef04cde26ccfe222d4002e1ec46c0f0`, con escaneo al publicar e inmutabilidad de etiquetas activados.

El comando Systems Manager `9d2203c5-94be-477d-a513-93b624d1dd96` terminó en `Success`. Su salida confirmó que el respaldo de PostgreSQL se restauró y verificó antes del despliegue de K3s, y que los tres endpoints de salud respondieron después del rollout. En la consulta del 24/11, DynamoDB registraba `v0.0.12`, el commit, el digest y dicho identificador SSM como último despliegue verificado.

Hay límites importantes al interpretar este resultado:

- La ejecución publicó el backend. La función Lambda del panel y el `index.html` del bucket estático tienen fechas de modificación anteriores a `v0.0.12`, y este workflow no los publica.
- La consulta a API Gateway encontró las rutas `GET /estado`, `GET /historial` y `POST /iniciar`. La ruta `GET /temporizador` no aparece en la configuración desplegada consultada.
- La distribución del panel estaba habilitada y en estado `Deployed`, y el enlace respondió HTTP 200. La distribución de la aplicación también estaba desplegada, pero EC2 se encontraba detenida durante la comprobación. La solicitud al login agotó el tiempo de espera.
- El 24/11 el archivo `PLAN.md` de la raíz aún mostraba como pendiente iniciar la publicación `v0.0.12`, aunque GitHub y AWS ya la confirmaban. Las actualizaciones de la API y del contenido estático del panel siguen un proceso separado.

## Registros de AWS y corrección del despliegue

Los logs de comandos están en [AWS Systems Manager → Run Command → Command history](https://us-east-2.console.aws.amazon.com/systems-manager/run-command?region=us-east-2#/commands). Busca los `CommandId` indicados abajo y abre **Output** para ver `StandardOutputContent` y `StandardErrorContent`. Los comandos consultados tenían `CloudWatchOutputEnabled: false`, por lo que su salida detallada se consulta desde el historial de SSM. CloudWatch conserva el evento de verificación publicado en el flujo `despliegues-verificados`.

### Fallo inicial de `v0.0.11`

El comando `545521d2-d5a9-4224-bd2c-6e60e0849c86`, con documento `TrazaLabDeploy` versión `2`, terminó en `Failed` con código `1`:

```text
StandardOutputContent: ""
StandardErrorContent:
Los manifiestos cambiaron: requieren revisión y aplicación antes del despliegue.
failed to run commands: exit status 1
```

La conciliación de solo lectura `282092a1-780c-40b8-88d9-1b8dace69236` encontró que la huella aprobada en la instancia era `2b0be7871981d2465c79aaae174b41af7427354c7e449abbb76889758e620e46`, mientras el comando fallido esperaba `e65a86f21d334cd9f071518a5d02ec6a6bfd0682aa7cee682e0308ab4660da36`. También registró la versión desplegada `v0.0.1` y `NO_PENDING_MARKER`.

La causa registrada fue una diferencia entre la huella aprobada que tenía EC2 y la huella del manifiesto que el despliegue debía aplicar.

### Corrección aplicada y reintento

Los registros de SSM muestran esta secuencia:

1. El comando `3710e3f5-2877-4be6-8131-3f41320ca5d6` aplicó los campos revisados del manifiesto de actividad del PR #27 sobre la imagen existente `v0.0.1`. El rollout terminó correctamente y la salida registró `HEALTH_ENDPOINTS_OK=/health,/db-health,/api/health`.
2. El comando `b91f35dd-4439-4f25-9757-a133a3f780e1` guardó la huella revisada `e65a86f21d334cd9f071518a5d02ec6a6bfd0682aa7cee682e0308ab4660da36` en `/etc/trazalab/manifiestos.sha256`, con permisos `600 root:root`; su salida incluye `MANIFEST_APPLIED_CONFIRMED`.
3. El reintento SSM `cc5c9839-7837-4c7a-b9dd-55689e79efe4` para `v0.0.11` terminó en `Success` con código `0`. Su salida confirma el respaldo restaurado y verificado, el rollout y la comprobación de los tres endpoints de salud.

### Publicación `v0.0.12` verificada en AWS

El comando `9d2203c5-94be-477d-a513-93b624d1dd96` terminó en `Success` con código `0`. Esta es una muestra de su salida de SSM:

```text
Comprobando respaldo externo y restauración antes de actualizar.
Desplegando v0.0.12 por digest.
deployment.apps/trazalab image updated
deployment "trazalab" successfully rolled out
Despliegue de v0.0.12 verificado con los tres endpoints.
```

CloudWatch también registra el evento verificado de `v0.0.12` en el grupo `/aws/lambda/trazalab-panel-control-control`, flujo `despliegues-verificados`. En [CloudWatch Logs → Log groups](https://us-east-2.console.aws.amazon.com/cloudwatch/home?region=us-east-2#logsV2:log-groups), abre ese grupo y el flujo indicado. El evento del 24/11/2026 a las 04:22:15 UTC relaciona la versión, el commit `8a77b694a1843d9ee8d9b9dfeabff516b77ba76a`, el digest `sha256:0cd5f355dc7b2a369e2f0d362b5544f63ef04cde26ccfe222d4002e1ec46c0f0` y el mismo `CommandId` de SSM.

```text
TRAZALAB_EVENTO {"fecha":"2026-11-24T04:22:15.093Z","tipo":"despliegue_verificado","version":"v0.0.12","commit":"8a77b694a1843d9ee8d9b9dfeabff516b77ba76a","digest":"sha256:0cd5f355dc7b2a369e2f0d362b5544f63ef04cde26ccfe222d4002e1ec46c0f0","comandoSsm":"9d2203c5-94be-477d-a513-93b624d1dd96"}
```

## Dónde observarlo en AWS

Para los servicios regionales, selecciona **US East (Ohio), `us-east-2`**. CloudFront es un servicio global. Según los permisos de la sesión, algunos detalles de Cognito, IAM o los registros podrían no mostrarse.

| Servicio y enlace a la consola | Ruta y objeto | Qué comprobar |
|---|---|---|
| [EC2](https://us-east-2.console.aws.amazon.com/ec2/home?region=us-east-2#Instances:) | **Instances → `i-08eb755e51c5be97b` → Storage** | Tipo `t3.small`, estado actual, perfil `trazalab-ec2-ssm` y volumen de datos cifrado `vol-0edcf3f9660ba148c` de 10 GiB. En la consulta del 24/11 la instancia estaba `stopped`; el volumen de datos seguía conectado y no se elimina al terminar EC2. |
| [CloudFront](https://console.aws.amazon.com/cloudfront/v4/home#/distributions) | **Distributions → `E3FU9NHCVMQSTY`** para la aplicación y **`E1OUFMRUNUOAU5`** para el panel | Estado de la distribución, nombre de dominio y origen. La aplicación usa un origen personalizado HTTPS; el panel usa un origen S3 con Origin Access Control. Las dos distribuciones estaban `Deployed` y habilitadas. |
| [CloudFormation](https://us-east-2.console.aws.amazon.com/cloudformation/home?region=us-east-2#/stacks) | Pilas `trazalab-panel-alojamiento` y `trazalab-panel-control` | En **Resources** aparecen los recursos creados. **Outputs** muestra el bucket y la URL de la API. **Events** registra las operaciones de creación y actualización. Ambas pilas aparecían `UPDATE_COMPLETE`. |
| [Amazon S3](https://s3.console.aws.amazon.com/s3/buckets?region=us-east-2) | Bucket `trazalab-panel-alojamiento-sitio-vy4iupsncdza` y bucket `trazalab-recuperacion-970909363773-us-east-2` | El primero contiene el sitio estático. El segundo conserva respaldos PostgreSQL. La configuración observada de respaldos tenía versionado habilitado. No modificar ni eliminar objetos para inspeccionarlos. |
| [Amazon ECR](https://us-east-2.console.aws.amazon.com/ecr/repositories?region=us-east-2) | **Private registry → Repositories → `trazalab` → Images → `v0.0.12`** | Etiqueta, digest inmutable, fecha de publicación y escaneo de la imagen. El digest de `v0.0.12` es `sha256:0cd5f355dc7b2a369e2f0d362b5544f63ef04cde26ccfe222d4002e1ec46c0f0`. |
| [Systems Manager](https://us-east-2.console.aws.amazon.com/systems-manager/run-command?region=us-east-2#/commands) | **Run Command → Command history** → `545521d2-d5a9-4224-bd2c-6e60e0849c86`, `282092a1-780c-40b8-88d9-1b8dace69236`, `3710e3f5-2877-4be6-8131-3f41320ca5d6`, `b91f35dd-4439-4f25-9757-a133a3f780e1`, `cc5c9839-7837-4c7a-b9dd-55689e79efe4` y `9d2203c5-94be-477d-a513-93b624d1dd96` | Error inicial, estado previo, aplicación del manifiesto, registro de la huella y reintentos de `v0.0.11` y `v0.0.12`. |
| [IAM](https://console.aws.amazon.com/iam/) | **Roles → `trazalab-github-deploy`** y **Identity providers** | Proveedor `token.actions.githubusercontent.com`, relación de confianza, audiencia `sts.amazonaws.com` y restricción al repositorio y ambiente `produccion`. Revisa los permisos desde la pestaña **Permissions**. |
| [API Gateway](https://us-east-2.console.aws.amazon.com/apigateway/main/apis?region=us-east-2) | API HTTP `trazalab-panel-control-api` → **Routes** | Rutas y tipo de autorización JWT. La instancia consultada mostraba `/estado`, `/historial` e `/iniciar`; no mostraba `/temporizador`. |
| [AWS Lambda](https://us-east-2.console.aws.amazon.com/lambda/home?region=us-east-2#/functions) | `trazalab-panel-control-control` → **Monitor** y **Code** | Fecha del último cambio, estado de la función y métricas. El grupo de logs tiene retención de 30 días. Una fecha anterior al workflow de versión indica que el artefacto del panel sigue un ciclo de publicación independiente. |
| [CloudWatch Logs](https://us-east-2.console.aws.amazon.com/cloudwatch/home?region=us-east-2#logsV2:log-groups) | Grupo `/aws/lambda/trazalab-panel-control-control` → flujo `despliegues-verificados` | Evento con metadatos del despliegue `v0.0.12`, retenido durante 30 días. La salida detallada del comando permanece en Systems Manager. |
| [DynamoDB](https://us-east-2.console.aws.amazon.com/dynamodbv2/home?region=us-east-2#tables) | Tabla `trazalab-operacion` → **Explore table items** | Elemento de coordinación operativa y elemento `trazalab-ultimo-despliegue`, que registra la versión, el commit, el digest y el último comando SSM verificado. |
| [Amazon EventBridge](https://us-east-2.console.aws.amazon.com/events/home?region=us-east-2#/rules) | Regla cuyo nombre empieza con `trazalab-panel-control-TransicionInstancia` | Estado de la regla que entrega a Lambda los eventos de transición de la instancia. La regla consultada aparecía habilitada. |

En [GitHub Actions](https://github.com/arell-dev/TrazaLab/actions) se ven las pruebas, pasos del job, resumen del despliegue y la Release. En AWS se confirma qué recursos y artefactos quedaron desplegados. El historial de GitHub por sí solo no confirma el estado actual de EC2 o Kubernetes.

## Fuentes del proyecto

- [Workflow de CI](../../.github/workflows/ci.yml)
- [Workflow de publicación](../../.github/workflows/release.yml)
- [Publicación y operación](../../deploy/publicacion/README.md)
- [Arquitectura de alojamiento del panel](../../deploy/arranque/Alojamiento.md)
- [Respaldo y recuperación de PostgreSQL](../../deploy/respaldo/README.md)
- [Manifiestos de K3s](../../deploy/k3s/)

Documentación oficial consultada sobre [OIDC entre GitHub Actions y AWS](https://docs.github.com/en/actions/how-tos/secure-your-work/security-harden-deployments/oidc-in-aws), [Systems Manager Run Command](https://docs.aws.amazon.com/systems-manager/latest/userguide/run-command.html), [eventos de CloudFormation](https://docs.aws.amazon.com/AWSCloudFormation/latest/UserGuide/view-stack-events.html) e [imágenes privadas de ECR](https://docs.aws.amazon.com/AmazonECR/latest/userguide/repository-info.html).
