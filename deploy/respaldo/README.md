# Respaldo y recuperación de PostgreSQL

Esta guía cubre el respaldo asociado al despliegue y las copias puntuales de la migración. PostgreSQL 16 continúa en K3s y escribe en el volumen EBS de datos, separado del volumen raíz.

## Respaldo vigente

El respaldo se ejecuta como parte del despliegue: el flujo SSM conserva el permiso externo despliegue y el bloqueo local durante todo el proceso. El helper de respaldo verifica ambos antes de leer la base. No existe un actor de respaldo independiente que adquiera el coordinador; no ejecutes el helper por separado.

El ejecutable `ec2/trazalab-respaldo-verificado.sh` obtiene un `pg_dump` consistente, sube la copia a S3 con SSE-S3 y SHA-256, descarga la misma versión y la restaura en un pod PostgreSQL aislado. Comprueba el estado de la base restaurada y elimina el pod temporal. Solo termina correctamente si se verifica la restauración.

EC2 usa el rol `trazalab-ec2-ssm`, limitado al bucket `trazalab-recuperacion-970909363773-us-east-2` y al prefijo `respaldos/trazalab/`. El bucket tiene versionado, bloqueo de acceso público, cifrado SSE-S3 y una política que exige HTTPS. Las versiones actuales se conservan 365 días y las anteriores 30 días. No se necesitan credenciales de AWS dentro del helper.

La configuración instalada en `/etc/trazalab/respaldo.conf` contiene región, cuenta, bucket y prefijo. La plantilla `ec2/respaldo.conf.example` muestra su estructura. La configuración instalada es propiedad de root y modo `0600`. El ejecutable está en `/usr/local/sbin/trazalab-respaldo-verificado`, propiedad de root y sin permisos de escritura para grupo ni otros.

El 21 de noviembre de 2026 se ejecutó el respaldo real bajo el bloqueo compartido de operación. La versión exacta se descargó y restauró en EC2 antes de dar éxito.

| Dato | Valor |
|---|---|
| Objeto S3 | `respaldos/trazalab/2026/11/21T192943Z-f3a47c7f124d49238fa4744823f52d61.dump` |
| Versión S3 | `lA41leKHV6RJZQpDJWErIapwpu31lKZK` |
| SHA-256 | `e803d7c9b8074c85b440219a3cfca3605bc6d6a823bad937b9bd579cb3d440ff` |
| Resultado | Subida cifrada, descarga de la misma versión y restauración aislada correctas |

El ejecutable de despliegue ya exige que este procedimiento termine correctamente antes de reemplazar la imagen. Si falla, no se debe retirar el bloqueo ni continuar el despliegue hasta revisar el estado real.

## Respaldo diario de EBS

La plantilla [`aws/plan-ebs.yaml`](aws/plan-ebs.yaml) define un plan de AWS Backup para el volumen EBS de datos de PostgreSQL. La programación abre una ventana de inicio **todos los días a las 02:00, hora de Lima**, durante 60 minutos; AWS puede iniciar el trabajo en cualquier momento dentro de esa ventana. La regla concede hasta 24 horas para completarlo y conserva cada punto de recuperación durante siete días. La bóveda y el rol se conservan si se elimina la pila, por lo que deben revisarse y gestionarse de forma explícita.

**Estado al 1 de diciembre de 2026:** la pila `trazalab-respaldo-diario-ebs` está en `CREATE_COMPLETE`, con bóveda `trazalab-respaldo-diario-ebs`, plan `dee5a9e8-0ebc-4368-93a3-f75dca5cef05` y selección `bdc821b2-1c2e-41de-aad3-81842e314082`. La selección apunta al volumen cifrado `vol-0edcf3f9660ba148c`. AWS Backup confirma una próxima ejecución para `2026-12-02T07:00:00Z` (02:00 hora de Lima). En la comprobación de activación `ListBackupJobs` devolvió cero trabajos. Por tanto, la programación está activa, pero aún no hay evidencia de un respaldo completado ni de una restauración de esta copia.

El snapshot es una copia del volumen con consistencia ante interrupciones. No incluye la configuración y secretos guardados fuera del volumen ni sustituye el `pg_dump` que se restaura y verifica durante el despliegue. Si EC2 está detenida, el volumen persistente continúa existiendo; el plan no necesita encender la instancia. Crear y conservar snapshots y restaurar volúmenes puede consumir créditos o generar cargos. Consulta [precios de AWS Backup](https://aws.amazon.com/backup/pricing/) y el consumo efectivo antes de ampliar la frecuencia o retención.

La selección limita el plan al ARN del volumen indicado. El rol confía en AWS Backup y limita las acciones de snapshot al volumen y a sus recovery points; `ec2:DeleteSnapshot` exige la etiqueta `aws:backup:source-resource` del volumen asignado. Las acciones de lectura `Describe*` y `tag:GetResources` usan `Resource: '*'`; las operaciones de KMS se limitan a la clave del volumen y `kms:CreateGrant` exige `kms:GrantIsForAWSResource=true`. `backup:DescribeBackupVault` y `backup:CopyIntoBackupVault` quedan restringidas a la bóveda del plan. El plan y la selección están creados; el comportamiento de los permisos durante el trabajo, la caducidad de siete días y la recuperación **aún deben verificarse con trabajos reales**. Si AWS rechaza un trabajo o una eliminación, revisa su mensaje, CloudTrail y la política efectiva; no amplíes permisos sin identificar primero la causa.

### Puesta en marcha y comprobación

Antes de crear la pila, comprueba en AWS Settings la región seleccionada y el plan del proyecto. En la cuenta y región correctas, verifica el volumen de datos, su asociación a la instancia y su clave KMS. Los siguientes comandos se ejecutan desde la raíz del repositorio con un perfil autorizado; los valores son ejemplos del entorno académico y deben volver a cotejarse:

```powershell
aws sts get-caller-identity --profile trazalab-proyecto
aws ec2 describe-volumes --volume-ids vol-0edcf3f9660ba148c --region us-east-2 --profile trazalab-proyecto
aws cloudformation validate-template --template-body file://deploy/respaldo/aws/plan-ebs.yaml --region us-east-2 --profile trazalab-proyecto
```

Para crear o actualizar la pila después de revisar el conjunto de cambios, proporciona el identificador del volumen y el ARN de su clave KMS observados en la respuesta anterior. Sustituye los marcadores, sin incluir credenciales:

```powershell
aws cloudformation deploy --stack-name trazalab-respaldo-diario-ebs --template-file deploy/respaldo/aws/plan-ebs.yaml --parameter-overrides VolumenPostgresql=vol-REEMPLAZAR ClaveEbsArn=arn:aws:kms:us-east-2:CUENTA:key/CLAVE --capabilities CAPABILITY_IAM --no-execute-changeset --region us-east-2 --profile trazalab-proyecto
```

Revisa el conjunto de cambios en CloudFormation, en especial el volumen, la clave y el rol; ejecútalo solo si corresponde al entorno previsto. A continuación consulta la salida `BackupPlanId`, la regla y la asignación del volumen. `GetBackupPlan` puede devolver la previsión de próximas ejecuciones cuando el cliente admite `MaxScheduledRunsPreview`; la previsión indica una **hora programada**, no un respaldo completado.

```powershell
aws cloudformation describe-stacks --stack-name trazalab-respaldo-diario-ebs --region us-east-2 --profile trazalab-proyecto
aws backup get-backup-plan --backup-plan-id ID_DEL_PLAN --max-scheduled-runs-preview 10 --region us-east-2 --profile trazalab-proyecto
aws backup list-backup-selections --backup-plan-id ID_DEL_PLAN --region us-east-2 --profile trazalab-proyecto
aws backup list-backup-jobs --by-resource-arn ARN_DEL_VOLUMEN --region us-east-2 --profile trazalab-proyecto
aws backup list-recovery-points-by-backup-vault --backup-vault-name trazalab-respaldo-diario-ebs --region us-east-2 --profile trazalab-proyecto
```

Comprueba el detalle de la selección y, tras la ventana programada, registra el identificador y estado del trabajo, fecha, recurso y punto de recuperación. Un trabajo `COMPLETED` demuestra la creación del snapshot, no que PostgreSQL haya sido restaurado. Para validar recuperación, restaura una copia en un volumen y entorno aislados, sin conectar ni reemplazar el volumen productivo; comprueba allí el arranque y los datos, registra resultados y costos, y gestiona los recursos temporales tras verificar que son los previstos. Confirma también que la retención se cumple al vencer un punto de recuperación. Hasta entonces, ambas comprobaciones permanecen pendientes.

## Copias históricas de la migración

El bucket también conserva copias puntuales de Fresh Canvas. No contienen roles globales de PostgreSQL, secretos de Kubernetes ni configuración del clúster.

| Selección | Clave | Versión | SHA-256 |
|---|---|---|---|
| `fase1` | `fase1/fresh-canvas-20261120.dump` | `2cBfd.P5UCLnWDMdpR1YzaePK1SFITh9` | `ba3f5521881e1e50e8cbb11b68fc36a0a6b10ff441f6f544537eca95bd998037` |
| `incidencia` | `fase1/actual-incidencia-20261120-1950.dump` | `emHANPxMjSeTe98dEMy3_Ng5HZ3Hrt.I` | `574f7f18cca733835868fd45e94dd4ab5ab464fb621880043066312082a01415` |

Desde PowerShell 7, en la raíz del repositorio, `historico/restaurar-copia-fase1.ps1` valida la cuenta AWS, descarga una versión exacta, verifica SHA-256 y restaura en PostgreSQL 16 temporal sin red. La base temporal se elimina al terminar.

```powershell
.\deploy\respaldo\historico\restaurar-copia-fase1.ps1 -Perfil trazalab-proyecto
.\deploy\respaldo\historico\restaurar-copia-fase1.ps1 -Perfil trazalab-proyecto -Copia incidencia
```

La copia `fase1` debe producir 2 cuentas activas, 1 computadora y 1 incidencia. La copia `incidencia` debe producir 2 incidencias. Ambas registran 7 migraciones exitosas, ninguna fallida y 16 tablas públicas. Los recuentos y las migraciones prueban el resultado acotado de esas copias, no la disponibilidad completa del clúster ni la igualdad de todos los registros.

## Pruebas locales

Desde la raíz de `Proyecto/trazalab`, la prueba de restauración aislada comprueba que la imagen PostgreSQL fijada arranca, genera y restaura un dump sintético sin red.

```powershell
python deploy/respaldo/pruebas/probar-postgres-aislado.py
```

La prueba simulada valida fallos de subida, descarga y restauración. No contacta S3 ni demuestra permisos efectivos de AWS.

```powershell
$carpetaPruebas = (Resolve-Path -LiteralPath 'deploy').Path
docker run --rm --network none --user 0 --mount "type=bind,source=$carpetaPruebas,target=/prueba,readonly" --entrypoint bash postgres:16 -lc "tr -d '\r' < /prueba/respaldo/pruebas/probar-respaldo-simulado.sh > /tmp/probar-respaldo-simulado.sh && bash /tmp/probar-respaldo-simulado.sh"
```

El dump protege la base. La recuperación completa de la aplicación requiere además los manifiestos, secretos, certificados y configuración autorizada de K3s. Antes de reemplazar PostgreSQL, valida la versión y el estado del volumen persistente. Si restauras una copia con las tablas de V12, invalida las sesiones web, los desafíos y los códigos de activación restaurados antes de reabrir el acceso. Así se requiere un nuevo inicio de sesión y los JWT emitidos antes de la recuperación dejan de ser válidos. Confirma también qué cambios de cuenta o llaves ocurrieron después de crear la copia.

El 29/11/2026 se ensayó el cambio a `POSTGRES_*_FILE` con PostgreSQL 16, la imagen fijada en K3s y un volumen Docker desechable. Flyway aplicó V1–V11. Se crearon un administrador, un operador, un equipo y una incidencia sintéticos. El mismo volumen volvió a iniciar con los secretos montados y conservó el rol y los datos. Se generó un dump consistente, se restauró con `pg_restore --exit-on-error` y se aplicó V12 a la copia. V1–V12 también se aplicó en una base vacía.

La copia actualizada conservó los cinco roles, el hash BCrypt y la relación entre la incidencia, el responsable y el equipo. Aparecieron las ocho tablas de seguridad y un cambio directo de estado incrementó `version_seguridad`. El ensayo fue local. La restauración postmigración mediante S3 y el enrolamiento a través de HTTPS quedan para el entorno de ensayo del despliegue.
