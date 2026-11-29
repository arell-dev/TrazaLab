# PostgreSQL desde la consola del proyecto

Esta guía muestra cómo iniciar la base definida en el [`compose.yaml`](../compose.yaml) de la raíz y abrir `psql` en el contenedor Docker desde PowerShell, ubicado en la raíz del proyecto.

## Iniciar PostgreSQL

Comprueba que `.env` tenga credenciales locales válidas. Luego, en la raíz de TrazaLab, ejecuta:

```powershell
docker compose --env-file .env up -d
```

Comprueba que el contenedor esté activo:

```powershell
docker ps --filter "name=trazalab-postgres"
```

El contenedor publica PostgreSQL en el puerto `5433` del equipo y se llama `trazalab-postgres`.

## Entrar a la consola interactiva de PostgreSQL

Abre `psql` directamente dentro del contenedor:

```powershell
docker exec -it trazalab-postgres psql -U trazalab_app -d trazalab
```

El prompt cambiará a `trazalab=#`. Ya dentro de `psql`, puedes ejecutar:

```sql
\dt
\d incidencia
SELECT incidencia_id, computadora_id, usuario_id, tipo_falla_reportada_id,
       detalle_clasificacion_personalizada, descripcion, fecha_registro, estado
FROM incidencia
ORDER BY incidencia_id DESC
LIMIT 10;
```

Para consultar junto con el QR y el nombre del usuario:

```sql
SELECT i.incidencia_id,
       c.codigo_qr,
       u.nombres,
       u.apellidos,
       cf.nombre AS categoria_sintoma,
       tf.nombre AS sintoma_reportado,
       i.detalle_clasificacion_personalizada,
       i.descripcion,
       i.fecha_registro,
       i.estado
FROM incidencia AS i
JOIN computadora AS c ON c.computadora_id = i.computadora_id
JOIN usuario AS u ON u.usuario_id = i.usuario_id
LEFT JOIN tipo_falla AS tf ON tf.tipo_falla_id = i.tipo_falla_reportada_id
LEFT JOIN categoria_falla AS cf ON cf.categoria_falla_id = tf.categoria_falla_id
ORDER BY i.incidencia_id DESC
LIMIT 10;
```

Sal de `psql` con:

```text
\q
```

## Ejecutar una consulta sin abrir la consola interactiva

Para obtener una salida rápida desde PowerShell:

```powershell
docker exec trazalab-postgres psql -U trazalab_app -d trazalab -c "SELECT incidencia_id, computadora_id, usuario_id, tipo_falla_reportada_id, detalle_clasificacion_personalizada, descripcion, fecha_registro, estado FROM incidencia ORDER BY incidencia_id DESC LIMIT 10;"
```

## Si no conecta

- Confirma que Docker Desktop esté iniciado y que `docker ps --filter "name=trazalab-postgres"` muestre el contenedor.
- `POSTGRES_USER` y `POSTGRES_PASSWORD` solo inicializan el rol cuando se crea el volumen por primera vez. Cambiar `.env` por sí solo no actualiza la contraseña de una base ya inicializada.
- Para cambiar la contraseña sin borrar los datos, inicia el contenedor, abre `psql` como arriba y ejecuta `\password trazalab_app`. Escribe la nueva clave cuando `psql` la solicite; después actualiza `SPRING_DATASOURCE_PASSWORD` en `.env` para que coincida.
- No elimines el volumen si necesitas conservar los registros existentes.
- Las migraciones Flyway de `src/main/resources/db/migration` son la fuente ejecutable del esquema. El archivo `01_trazalab_schema.sql` conserva el esquema inicial como referencia; Docker ya no lo ejecuta al crear el volumen.

El flujo completo de la aplicación, las capas JPA y la trazabilidad de RF-05 están documentados en el [README principal](../README.md) y en [Arquitectura](../docs/arquitectura/Arquitectura.md).

## Migraciones y volúmenes existentes

En un volumen nuevo, inicia PostgreSQL y luego la aplicación. Flyway crea el esquema desde `V1__crear_esquema_trazalab.sql`; Hibernate solo valida el mapeo.

Para adoptar Flyway en un volumen anterior, no uses `docker compose down -v`. Ejecuta `./database/baseline-existing.ps1` desde la raíz del proyecto. El script requiere la estructura inicial conocida (14 tablas y 4 vistas), comprueba que Flyway no se haya inicializado antes, crea un respaldo en `ProyectoFinal/_backups` y registra la versión 1 sin volver a ejecutar `V1`. Si una comprobación falla, detente y conserva la base tal como está.

Después de baselinar, inicia la aplicación normalmente. Confirma que `flyway_schema_history` registra la versión 1 y que `spring.jpa.hibernate.ddl-auto=validate` permite arrancar. Las futuras modificaciones deben añadirse en una migración con versión superior; no edites una migración ya aplicada.

## Administrar cuentas de acceso

La aplicación no ofrece rutas web para listar, crear, modificar o desactivar cuentas. El login consulta `usuario`, `rol`, `estado` y `password_hash` en PostgreSQL. Los registros históricos conservan la referencia numérica a quien realizó la acción, por lo que desactiva las cuentas en vez de eliminarlas.

Genera el hash antes de abrir la consola SQL con el mismo algoritmo BCrypt que usa la aplicación. No escribas la contraseña en consultas ni en archivos del repositorio. En una consola Java que tenga Spring Security disponible, la expresión es `new BCryptPasswordEncoder().encode("contraseña temporal")`; copia solo el hash resultante y enlázalo como parámetro de la consulta.

Alta con valores y rol preparados en el cliente SQL:

```sql
INSERT INTO usuario (rol_id, nombres, apellidos, correo, estado, password_hash)
SELECT rol_id, :nombres, :apellidos, :correo, 'activo', :hash_bcrypt
FROM rol
WHERE nombre = :rol;
```

Para cambiar un rol, actualiza `rol_id` mediante el nombre de la fila en `rol`. Para activar o desactivar una cuenta, actualiza `estado` a `activo` o `inactivo`. Para renovar una contraseña, actualiza únicamente `password_hash` con un hash BCrypt nuevo. Verifica `correo` y el nombre del rol antes de confirmar cada transacción. Conserva al menos una cuenta administradora activa.
