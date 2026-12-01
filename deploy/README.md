# Despliegue y operación

Este directorio organiza la infraestructura y la operación de TrazaLab en AWS. La aplicación Spring Boot y su documentación funcional permanecen en la raíz del repositorio.

## Componentes

- arranque/ contiene el panel que consulta el estado y solicita el encendido de EC2; sus plantillas CloudFormation están en arranque/cloudformation/.
- apagado/ contiene la implementación del apagado seguro, la recuperación al iniciar EC2 y sus unidades de systemd. Su guía distingue el ensayo realizado en la instancia de la instalación deshabilitada para entornos nuevos.
- k3s/ contiene los manifiestos de TrazaLab, PostgreSQL 16, Caddy y la renovación de acceso a ECR.
- publicacion/ organiza el helper de EC2, el documento SSM, la política IAM, las pruebas y la guía de publicación.
- respaldo/ separa el helper y configuración de EC2, las pruebas y la restauración histórica.
- laboratorio/ conserva los ensayos de carga y capacidad; no contiene una segunda implementación del apagado.

Consulta la guía de [alojamiento del panel](arranque/Alojamiento.md), el [apagado seguro](apagado/README.md), la [publicación](publicacion/README.md) y el [respaldo](respaldo/README.md).

## Acceso

- Panel para encender TrazaLab: https://d2ltkzmo83k169.cloudfront.net/
- Aplicación: https://d1uf8hl2efayr4.cloudfront.net/usuarios/login

El panel y la aplicación usan autenticaciones independientes. Espera que el panel confirme la disponibilidad antes de iniciar sesión. PostgreSQL no está expuesto públicamente y sus datos persisten en EBS.

## Configuración de seguridad de K3s

TrazaLab carga la conexión con `configtree:` desde el Secret `trazalab-database` montado en solo lectura. El Deployment mapea las claves existentes `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` y `SPRING_DATASOURCE_PASSWORD` a las propiedades `spring.datasource.*`. PostgreSQL lee las claves existentes `POSTGRES_DB`, `POSTGRES_USER` y `POSTGRES_PASSWORD` del Secret `trazalab-postgres-inicializacion` a través de sus opciones `_FILE`. Conserva los dos Secrets, el PVC y el rol de la base. En un volumen inicializado, las opciones `_FILE` no rotan el rol ni su contraseña.

Antes de aplicar los manifiestos en el entorno de ensayo, crea `trazalab-config` con el nombre público que verá el navegador. El origen debe incluir `https://` y el RP ID debe corresponder al dominio habilitado para las llaves. El ejemplo asume que ambas configuraciones usan el mismo nombre DNS.

```bash
host_publico=ensayo.example.org
kubectl create configmap trazalab-config \
  --from-literal="trazalab.public-host=$host_publico" \
  --from-literal="trazalab.security.webauthn.origin=https://$host_publico" \
  --from-literal="trazalab.security.webauthn.rp-id=$host_publico" \
  --from-literal='trazalab.security.jwt.private-key=file:/run/secrets/trazalab-jwt/private.pem' \
  --from-literal='trazalab.security.jwt.trusted-keys=/run/config/trazalab-jwt-publicas' \
  --dry-run=client -o yaml | kubectl apply --server-side --field-manager=trazalab-config -f -
```

En una carpeta operativa protegida, genera una clave RSA de al menos 2048 bits en PEM PKCS#8. Usa claves distintas en producción y ensayo. Instala la clave mediante un Secret dedicado, montado en solo lectura. Ejecuta este bloque con el contexto de ensayo seleccionado.

```bash
umask 077
openssl genpkey -quiet -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out private.pem
openssl pkey -in private.pem -pubout -out publica.pem
kubectl create secret generic trazalab-jwt --from-file=private.pem \
  --dry-run=client -o yaml | kubectl apply --server-side --field-manager=trazalab-secrets -f -
```

Para una rotación programada, actualiza el ConfigMap `trazalab-jwt-publicas` con la clave pública anterior en formato PEM X.509 y actualiza `trazalab-jwt` con la nueva clave privada. Reinicia el Deployment y verifica que emite con el nuevo `kid`. Cumplidos los cinco minutos de vigencia desde la última emisión anterior, retira la clave pública anterior y vuelve a iniciar el Deployment. El `kid` se deriva de cada clave, por lo que los nombres de archivos pueden identificar las rotaciones. Ante compromiso, reemplaza la privada y retira de inmediato su pública del ConfigMap antes de reiniciar el Deployment. Verifica que se rechazó el `kid` anterior y que una nueva emisión sí funciona. Si la clave comprometida sigue activa mientras se actualizan los Secrets, pausa el acceso a TrazaLab durante el cambio.

El respaldo de PostgreSQL conserva los datos de autenticación. Protege por separado la clave JWT, los Secrets y la configuración del RP. Para restaurar una copia en otro dominio, enrola cuentas sintéticas en ese dominio con nuevas llaves.

## Estado de operación

La cuenta permanece en el plan Free y en us-east-2. TrazaLab, PostgreSQL 16 y Caddy corren en K3s sobre la instancia EC2 i-08eb755e51c5be97b. PostgreSQL persiste en el volumen cifrado vol-0edcf3f9660ba148c, montado en /var/lib/trazalab-data; AWS informa DeleteOnTermination=false para ese volumen y true para la raíz. El apagado del sistema operativo está configurado como stop. Detener EC2 conserva ambos volúmenes; terminar la instancia elimina el volumen raíz y conserva el volumen de datos.

La publicación [v0.2.21](https://github.com/arell-dev/TrazaLab/releases/tag/v0.2.21) se verificó mediante SSM el 01/12/2026, con respaldo restaurado, rollout y tres endpoints internos. Consulta la [guía de publicación](publicacion/README.md) para el historial y la evidencia. Estos resultados describen ese momento y no sustituyen una consulta del estado actual.

La validación desde la red universitaria comprobó el acceso a ambos enlaces, el inicio de sesión y la consulta de datos. Sigue pendiente comprobar allí el encendido real desde el panel.

## Costos y parada

El panel puede solicitar que se encienda EC2 aunque la instancia esté detenida; el workflow de publicación también la inicia si hace falta. El módulo coordina esos actores y recupera PostgreSQL antes de TrazaLab. El 23/11/2026 se verificó en la instancia un ciclo de apagado automático y recuperación; el instalador mantiene los temporizadores deshabilitados para instalaciones nuevas. Consulta el [procedimiento de apagado](apagado/README.md) y comprueba el estado vigente antes de operar. El apagado desde el sistema operativo está configurado como stop.

El plan Free conserva límites y posibles cargos por EC2, EBS, direcciones IP, S3 y CloudFront. Verifica créditos y uso en AWS antes de operaciones prolongadas. No se necesita AWS Organizations para el despliegue actual.
