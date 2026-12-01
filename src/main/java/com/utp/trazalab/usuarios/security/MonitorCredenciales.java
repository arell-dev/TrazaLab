package com.utp.trazalab.usuarios.security;

import com.utp.trazalab.monitor.MonitorPrincipal;
import com.utp.trazalab.monitor.MonitoreoCambio;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.introspection.BadOpaqueTokenException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MonitorCredenciales {
    private static final String INSTALACION = "m_i_";
    private static final String ACCESO = "m_c_";
    private static final String RENOVACION = "m_r_";
    private static final String REVOCACION = "m_x_";
    private static final int EXPIRA_SEGUNDOS = 300;
    private static final String SESION = """
            SELECT s.sesion_id, s.instalacion_id, s.usuario_id, i.computadora_id, u.correo, r.nombre AS rol
            FROM monitor_sesion_cli s
            JOIN monitor_instalacion i USING (instalacion_id)
            JOIN usuario u ON u.usuario_id = s.usuario_id
            JOIN rol r ON r.rol_id = u.rol_id
            WHERE s.revocada IS NULL AND i.revocada IS NULL AND u.estado = 'activo'
                AND u.password_hash IS NOT NULL AND u.password_hash <> ''
                AND s.version_seguridad = u.version_seguridad
            """;

    private final JdbcTemplate jdbc;
    private final SesionesAutenticadas sesionesWeb;
    private final CuentasSeguridad cuentas;
    private final LimiteLogin limite;
    private final ApplicationEventPublisher cambios;
    private final String sedeActiva;
    private final SecureRandom aleatorio = new SecureRandom();

    public MonitorCredenciales(JdbcTemplate jdbc, SesionesAutenticadas sesionesWeb, CuentasSeguridad cuentas, LimiteLogin limite, ApplicationEventPublisher cambios, @Value("${trazalab.sede-activa}") String sedeActiva) {
        this.jdbc = jdbc;
        this.sesionesWeb = sesionesWeb;
        this.cuentas = cuentas;
        this.limite = limite;
        this.cambios = cambios;
        this.sedeActiva = sedeActiva;
    }

    @Transactional
    public String generarCodigo(IdentidadSesion identidad, String navegadorId) {
        return emitirCodigo(identidad, navegadorId).codigo();
    }

    @Transactional
    public CodigoEmitido emitirCodigo(IdentidadSesion identidad, String navegadorId) {
        SesionesAutenticadas.Estado web = sesionesWeb.bloquear(identidad, navegadorId);
        web.exigirReciente();
        if (!Permiso.MANTENIMIENTO.permite(web.autoridad())) {
            throw new AccessDeniedException("La cuenta no tiene acceso a la consola.");
        }
        String codigo = generar("", 12);
        String codigoHash = hash(codigo);
        UUID emisionId = UUID.randomUUID();
        reemplazarCodigo("CONSOLA", identidad.usuarioId(), null);
        InstantesCodigo instantes = jdbc.queryForObject("""
                INSERT INTO monitor_codigo_estado (emision_id, tipo, usuario_id, codigo_hash, vence)
                VALUES (?, 'CONSOLA', ?, ?, statement_timestamp() + INTERVAL '60 minutes')
                RETURNING vence, statement_timestamp() AS ahora
                """, (fila, indice) -> new InstantesCodigo(fila.getObject("vence", OffsetDateTime.class), fila.getObject("ahora", OffsetDateTime.class)),
                emisionId, identidad.usuarioId(), codigoHash);
        jdbc.update("""
                INSERT INTO monitor_codigo_cli (usuario_id, version_seguridad, codigo_hash, vence)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (usuario_id) DO UPDATE SET version_seguridad = EXCLUDED.version_seguridad,
                    codigo_hash = EXCLUDED.codigo_hash, vence = EXCLUDED.vence
                """, identidad.usuarioId(), web.version(), codigoHash, instantes.vence());
        return new CodigoEmitido(emisionId, codigo, instantes.vence().toInstant(), instantes.ahora().toInstant());
    }

    @Transactional
    public String generarAprovisionamiento(IdentidadSesion identidad, String navegadorId, String codigoQr) {
        return emitirAprovisionamiento(identidad, navegadorId, codigoQr).codigo();
    }

    @Transactional
    public CodigoEmitido emitirAprovisionamiento(IdentidadSesion identidad, String navegadorId, String codigoQr) {
        exigirAdministrador(identidad, navegadorId);
        Equipo equipo = equipoPorQr(codigoQr);
        String codigo = generar("", 18);
        String codigoHash = hash(codigo);
        UUID emisionId = UUID.randomUUID();
        reemplazarCodigo("INSTALACION", identidad.usuarioId(), equipo.id());
        InstantesCodigo instantes = jdbc.queryForObject("""
                INSERT INTO monitor_codigo_estado (emision_id, tipo, usuario_id, computadora_id, codigo_hash, vence)
                VALUES (?, 'INSTALACION', ?, ?, ?, statement_timestamp() + INTERVAL '15 minutes')
                RETURNING vence, statement_timestamp() AS ahora
                """, (fila, indice) -> new InstantesCodigo(fila.getObject("vence", OffsetDateTime.class), fila.getObject("ahora", OffsetDateTime.class)),
                emisionId, identidad.usuarioId(), equipo.id(), codigoHash);
        jdbc.update("""
                INSERT INTO monitor_aprovisionamiento (computadora_id, creador_id, codigo_hash, vence, emision_id)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (computadora_id) DO UPDATE SET creador_id = EXCLUDED.creador_id,
                    codigo_hash = EXCLUDED.codigo_hash, vence = EXCLUDED.vence, emision_id = EXCLUDED.emision_id
                """, equipo.id(), identidad.usuarioId(), codigoHash, instantes.vence(), emisionId);
        return new CodigoEmitido(emisionId, codigo, instantes.vence().toInstant(), instantes.ahora().toInstant());
    }

    @Transactional
    public CodigoEmitido emitirAutorizacionAlta(IdentidadSesion identidad, String navegadorId, int ubicacionId) {
        exigirAdministrador(identidad, navegadorId);
        int aulaValida = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM ubicacion u JOIN sede s USING (sede_id)
                WHERE u.ubicacion_id = ? AND u.tipo = 'AULA' AND s.nombre = ?
                """, Integer.class, ubicacionId, sedeActiva);
        if (aulaValida != 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selecciona un aula de la sede activa.");
        }
        String codigo = generar("", 18);
        String codigoHash = hash(codigo);
        UUID emisionId = UUID.randomUUID();
        reemplazarCodigo("ALTA", identidad.usuarioId(), null);
        InstantesCodigo instantes = jdbc.queryForObject("""
                INSERT INTO monitor_codigo_estado (emision_id, tipo, usuario_id, codigo_hash, vence, ubicacion_id)
                VALUES (?, 'ALTA', ?, ?, statement_timestamp() + INTERVAL '15 minutes', ?)
                RETURNING vence, statement_timestamp() AS ahora
                """, (fila, indice) -> new InstantesCodigo(fila.getObject("vence", OffsetDateTime.class), fila.getObject("ahora", OffsetDateTime.class)),
                emisionId, identidad.usuarioId(), codigoHash, ubicacionId);
        jdbc.update("""
                INSERT INTO monitor_alta_equipo (emision_id, ubicacion_id, codigo_hash, vence)
                VALUES (?, ?, ?, ?)
                """, emisionId, ubicacionId, codigoHash, instantes.vence());
        return new CodigoEmitido(emisionId, codigo, instantes.vence().toInstant(), instantes.ahora().toInstant());
    }

    @Transactional
    public Optional<InstalacionEmitida> instalar(String codigo, String numeroSerie, String marca, String modelo) {
        String codigoHash = hash(codigo.strip());
        Optional<Equipo> existente = equipoPorAprovisionamiento(codigoHash);
        if (existente.isPresent()) {
            return instalarEquipo(codigoHash, existente.get());
        }

        Optional<AltaAutorizada> autorizacion = jdbc.query("""
                SELECT a.emision_id, a.ubicacion_id
                FROM monitor_alta_equipo a
                JOIN monitor_codigo_estado c USING (emision_id)
                WHERE a.codigo_hash = ? AND a.vence > statement_timestamp() AND c.estado = 'ACTIVO'
                FOR UPDATE OF a, c
                """, (fila, indice) -> new AltaAutorizada(fila.getObject("emision_id", UUID.class), fila.getInt("ubicacion_id")), codigoHash)
                .stream().findFirst();
        if (autorizacion.isEmpty()) {
            return Optional.empty();
        }
        if (numeroSerie == null || numeroSerie.isBlank() || marca == null || marca.isBlank() || modelo == null || modelo.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La PC debe proporcionar serie, marca y modelo para completar el alta.");
        }

        jdbc.queryForObject("SELECT siguiente FROM monitor_codigo_equipo WHERE id = 1 FOR UPDATE", Long.class);
        Long numero = jdbc.queryForObject("UPDATE monitor_codigo_equipo SET siguiente = siguiente + 1 WHERE id = 1 RETURNING siguiente - 1", Long.class);
        String codigoQr = "PC-%03d".formatted(numero);
        try {
            int computadoraId = jdbc.queryForObject("""
                    INSERT INTO computadora (codigo_qr, numero_serie, marca, modelo, ubicacion_id, estado)
                    VALUES (?, ?, ?, ?, ?, 'operativa')
                    RETURNING computadora_id
                    """, Integer.class, codigoQr, numeroSerie.strip(), marca.strip(), modelo.strip(), autorizacion.get().ubicacionId());
            int consumida = jdbc.update("DELETE FROM monitor_alta_equipo WHERE emision_id = ? AND codigo_hash = ?", autorizacion.get().emisionId(), codigoHash);
            if (consumida != 1) {
                return Optional.empty();
            }
            registrarConsumo(codigoHash);
            return Optional.of(crearInstalacion(computadoraId, autorizacion.get().ubicacionId()));
        } catch (org.springframework.dao.DuplicateKeyException excepcion) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El número de serie ya pertenece a otro equipo.");
        }
    }

    @Transactional
    public void revocarInstalacion(IdentidadSesion identidad, String navegadorId, String codigoQr) {
        exigirAdministrador(identidad, navegadorId);
        Equipo equipo = equipoPorQr(codigoQr);
        cambiarEstadoCodigo("INSTALACION", identidad.usuarioId(), equipo.id(), "REVOCADO");
        jdbc.update("DELETE FROM monitor_aprovisionamiento WHERE computadora_id = ?", equipo.id());
        retirarInstalacion(equipo.id());
        cambios.publishEvent(new MonitoreoCambio(equipo.id(), equipo.ubicacionId()));
    }

    @Transactional
    public Optional<InstalacionEmitida> instalar(String codigo) {
        String codigoHash = hash(codigo.strip());
        Optional<Equipo> equipo = equipoPorAprovisionamiento(codigoHash);
        return equipo.flatMap(actual -> instalarEquipo(codigoHash, actual));
    }

    private Optional<Equipo> equipoPorAprovisionamiento(String codigoHash) {
        return jdbc.query("""
                SELECT c.computadora_id, c.ubicacion_id FROM computadora c
                JOIN monitor_aprovisionamiento a USING (computadora_id)
                WHERE a.codigo_hash = ? AND a.vence > statement_timestamp() FOR UPDATE OF c
                """, (fila, indice) -> new Equipo(fila.getInt(1), fila.getInt(2)), codigoHash).stream().findFirst();
    }

    private Optional<InstalacionEmitida> instalarEquipo(String codigoHash, Equipo equipo) {
        int computadoraId = equipo.id();
        int consumido = jdbc.update("""
                DELETE FROM monitor_aprovisionamiento WHERE computadora_id = ? AND codigo_hash = ? AND vence > statement_timestamp()
                """, computadoraId, codigoHash);
        if (consumido != 1) {
            return Optional.empty();
        }
        registrarConsumo(codigoHash);
        return Optional.of(crearInstalacion(computadoraId, equipo.ubicacionId()));
    }

    private InstalacionEmitida crearInstalacion(int computadoraId, int ubicacionId) {
        retirarInstalacion(computadoraId);
        UUID instalacionId = UUID.randomUUID();
        String token = generar(INSTALACION, 32);
        jdbc.update("INSERT INTO monitor_instalacion (instalacion_id, computadora_id, token_hash) VALUES (?, ?, ?)", instalacionId, computadoraId, hash(token));
        jdbc.update("""
                INSERT INTO monitor_estado_equipo (computadora_id) VALUES (?)
                ON CONFLICT (computadora_id) DO UPDATE SET ultima_comunicacion = NULL, conectividad = 'DESCONOCIDA',
                    energia = 'DESCONOCIDA', energia_observada = NULL, inventario = NULL, inventario_observado = NULL,
                    serie_detectada = NULL
                """, computadoraId);
        cambios.publishEvent(new MonitoreoCambio(computadoraId, ubicacionId));
        return new InstalacionEmitida(instalacionId, computadoraId, token);
    }

    public boolean admiteInstalacion(String origen) {
        return limite.admitirMonitor("instalacion", origen, 30);
    }

    public boolean admiteSesion(String correo, UUID instalacion) {
        return limite.admitirMonitor("consola-instalacion", instalacion.toString(), 40)
                && limite.admitirMonitor("consola-cuenta", correo.strip().toLowerCase(Locale.ROOT), 8);
    }

    @Transactional
    public Optional<SesionEmitida> abrir(MonitorPrincipal instalacion, String correo, String codigo) {
        var autorizada = cuentas.porCorreo(correo.strip()).filter(cuenta -> Permiso.MANTENIMIENTO.permite(cuenta.autoridad()));
        if (autorizada.isEmpty()) {
            return Optional.empty();
        }
        var cuenta = cuentas.bloquear(autorizada.get().usuarioId()).filter(actual ->
                actual.correo().equalsIgnoreCase(correo.strip()) && Permiso.MANTENIMIENTO.permite(actual.autoridad())).orElse(null);
        if (cuenta == null || !instalacionVigente(instalacion.instalacionId())) {
            return Optional.empty();
        }
        int consumido = jdbc.update("""
                DELETE FROM monitor_codigo_cli WHERE usuario_id = ? AND version_seguridad = ?
                    AND codigo_hash = ? AND vence > statement_timestamp()
                """, cuenta.usuarioId(), cuenta.version(), hash(codigo.strip()));
        if (consumido != 1) {
            return Optional.empty();
        }
        registrarConsumo(hash(codigo.strip()));
        String token = generar(ACCESO, 32);
        String renovacion = generar(RENOVACION, 32);
        String revocacion = generar(REVOCACION, 32);
        jdbc.update("""
                INSERT INTO monitor_sesion_cli (sesion_id, instalacion_id, usuario_id, version_seguridad,
                    acceso_hash, renovacion_hash, revocacion_hash, acceso_vence)
                VALUES (?, ?, ?, ?, ?, ?, ?, statement_timestamp() + INTERVAL '5 minutes')
                """, UUID.randomUUID(), instalacion.instalacionId(), cuenta.usuarioId(), cuenta.version(), hash(token), hash(renovacion), hash(revocacion));
        return Optional.of(new SesionEmitida(token, renovacion, revocacion, EXPIRA_SEGUNDOS, cuenta.correo(), cuenta.autoridad().substring(5)));
    }

    @Transactional
    public Optional<SesionEmitida> renovar(MonitorPrincipal instalacion, String renovacionAnterior) {
        String clave = hash(renovacionAnterior);
        var actual = jdbc.query(SESION + " AND s.instalacion_id = ? AND s.renovacion_hash = ? FOR UPDATE OF s", this::leerCuenta,
                instalacion.instalacionId(), clave).stream().findFirst().filter(this::operadorValido);
        if (actual.isEmpty()) {
            revocarRenovacionUsada(instalacion.instalacionId(), clave);
            return Optional.empty();
        }
        CuentaSesion sesion = actual.get();
        String token = generar(ACCESO, 32);
        String renovacion = generar(RENOVACION, 32);
        jdbc.update("INSERT INTO monitor_renovacion_usada (renovacion_hash, sesion_id) VALUES (?, ?)", clave, sesion.id());
        jdbc.update("""
                UPDATE monitor_sesion_cli SET acceso_hash = ?, renovacion_hash = ?,
                    acceso_vence = statement_timestamp() + INTERVAL '5 minutes', ultimo_acceso = statement_timestamp()
                WHERE sesion_id = ?
                """, hash(token), hash(renovacion), sesion.id());
        return Optional.of(new SesionEmitida(token, renovacion, null, EXPIRA_SEGUNDOS, sesion.correo(), sesion.rol()));
    }

    @Transactional
    public void cerrar(MonitorPrincipal instalacion, String renovacion) {
        String clave = hash(renovacion);
        jdbc.update("""
                UPDATE monitor_sesion_cli SET revocada = statement_timestamp()
                WHERE instalacion_id = ? AND renovacion_hash = ? AND revocada IS NULL
                """, instalacion.instalacionId(), clave);
        revocarRenovacionUsada(instalacion.instalacionId(), clave);
    }

    public void cerrarConRevocacion(MonitorPrincipal instalacion, String revocacion) {
        jdbc.update("""
                UPDATE monitor_sesion_cli SET revocada = statement_timestamp()
                WHERE instalacion_id = ? AND revocacion_hash = ? AND revocada IS NULL
                """, instalacion.instalacionId(), hash(revocacion));
    }

    public List<SesionVisible> sesiones(int usuarioId) {
        return jdbc.query("""
                SELECT s.sesion_id, c.codigo_qr, s.ultimo_acceso FROM monitor_sesion_cli s
                JOIN monitor_instalacion i USING (instalacion_id)
                JOIN computadora c USING (computadora_id)
                JOIN usuario u ON u.usuario_id = s.usuario_id
                WHERE s.usuario_id = ? AND s.revocada IS NULL AND i.revocada IS NULL AND s.version_seguridad = u.version_seguridad
                ORDER BY s.ultimo_acceso DESC
                """, (fila, indice) -> new SesionVisible(fila.getObject(1, UUID.class), fila.getString(2), fila.getObject(3, OffsetDateTime.class).toInstant()), usuarioId);
    }

    public void revocarSesion(int usuarioId, UUID sesionId) {
        jdbc.update("""
                UPDATE monitor_sesion_cli SET revocada = statement_timestamp()
                WHERE sesion_id = ? AND usuario_id = ? AND revocada IS NULL
                """, sesionId, usuarioId);
    }

    public MonitorPrincipal autenticar(String token) {
        if (token.length() != 47) {
            throw credencialInvalida();
        }
        if (token.startsWith(INSTALACION)) {
            return jdbc.query("""
                    SELECT instalacion_id, computadora_id FROM monitor_instalacion
                    WHERE token_hash = ? AND revocada IS NULL
                    """, (fila, indice) -> new MonitorPrincipal(fila.getObject(1, UUID.class), fila.getInt(2), null, null), hash(token))
                    .stream().findFirst().orElseThrow(this::credencialInvalida);
        }
        if (token.startsWith(ACCESO)) {
            String clave = hash(token);
            return jdbc.query(SESION + " AND s.acceso_hash = ? AND s.acceso_vence > statement_timestamp()", this::leerCuenta, clave)
                    .stream().findFirst().filter(this::operadorValido)
                    .map(sesion -> new MonitorPrincipal(sesion.instalacionId(), sesion.computadoraId(), sesion.usuarioId(), clave))
                    .orElseThrow(this::credencialInvalida);
        }
        throw credencialInvalida();
    }

    public void exigirVigente(MonitorPrincipal principal) {
        boolean vigente = principal.usuarioId() == null ? instalacionVigente(principal.instalacionId())
                : jdbc.query(SESION + " AND s.acceso_hash = ? AND s.acceso_vence > statement_timestamp()", this::leerCuenta, principal.accesoHash())
                        .stream().findFirst().filter(this::operadorValido).isPresent();
        if (!vigente) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Credencial del monitor inválida o vencida.");
        }
    }

    @Scheduled(cron = "0 23 * * * *")
    public void limpiarCodigos() {
        jdbc.update("DELETE FROM monitor_codigo_cli WHERE vence <= statement_timestamp()");
        jdbc.update("DELETE FROM monitor_aprovisionamiento WHERE vence <= statement_timestamp()");
        jdbc.update("DELETE FROM monitor_codigo_estado WHERE vence <= statement_timestamp() - INTERVAL '30 days'");
        jdbc.update("DELETE FROM monitor_renovacion_usada WHERE usada <= statement_timestamp() - INTERVAL '30 days'");
    }

    public EstadoCodigo estadoCodigo(UUID emisionId, IdentidadSesion identidad, String navegadorId) {
        SesionesAutenticadas.Estado web = sesionesWeb.webPasiva(identidad, navegadorId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        var resultado = jdbc.query("""
                SELECT tipo, vence, estado, usuario_id, statement_timestamp() AS ahora
                FROM monitor_codigo_estado
                WHERE emision_id = ?
                """, (fila, indice) -> new EstadoCodigoFila(fila.getString("tipo"), fila.getObject("vence", OffsetDateTime.class),
                fila.getString("estado"), fila.getInt("usuario_id"), fila.getObject("ahora", OffsetDateTime.class)), emisionId).stream().findFirst()
                .filter(fila -> fila.usuarioId() == identidad.usuarioId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        boolean autorizado = "CONSOLA".equals(resultado.tipo())
                ? Permiso.MANTENIMIENTO.permite(web.autoridad())
                : Permiso.ADMINISTRAR_MONITOR.permite(web.autoridad());
        if (!autorizado) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        String estado = "ACTIVO".equals(resultado.estado()) && !resultado.vence().isAfter(resultado.ahora())
                ? "EXPIRADO" : resultado.estado();
        return new EstadoCodigo(estado, resultado.vence().toInstant(), resultado.ahora().toInstant());
    }

    private void reemplazarCodigo(String tipo, int usuarioId, Integer computadoraId) {
        if ("CONSOLA".equals(tipo)) {
            cambiarEstadoCodigo(tipo, usuarioId, null, "REEMPLAZADO");
            return;
        }
        cambiarEstadoCodigo(tipo, usuarioId, computadoraId, "REEMPLAZADO");
    }

    private void cambiarEstadoCodigo(String tipo, int usuarioId, Integer computadoraId, String estado) {
        boolean porUsuario = "CONSOLA".equals(tipo) || "ALTA".equals(tipo);
        String selector = porUsuario ? "usuario_id = ?" : "computadora_id = ?";
        Object clave = porUsuario ? usuarioId : computadoraId;
        String consulta = "UPDATE monitor_codigo_estado SET estado = ?, actualizado = statement_timestamp() "
                + "WHERE tipo = ? AND " + selector + " AND estado = 'ACTIVO'";
        jdbc.update(consulta, estado, tipo, clave);
    }

    private void registrarConsumo(String codigoHash) {
        jdbc.update("""
                UPDATE monitor_codigo_estado SET estado = 'USADO', actualizado = statement_timestamp()
                WHERE codigo_hash = ? AND estado = 'ACTIVO'
                """, codigoHash);
    }

    private void exigirAdministrador(IdentidadSesion identidad, String navegadorId) {
        var web = sesionesWeb.bloquear(identidad, navegadorId);
        web.exigirReciente();
        if (!Permiso.ADMINISTRAR_MONITOR.permite(web.autoridad())) {
            throw new AccessDeniedException("La cuenta no administra instalaciones del monitor.");
        }
    }

    private Equipo equipoPorQr(String codigoQr) {
        return jdbc.query("SELECT computadora_id, ubicacion_id FROM computadora WHERE codigo_qr = ? FOR UPDATE",
                (fila, indice) -> new Equipo(fila.getInt(1), fila.getInt(2)), codigoQr.strip()).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No se encontró el equipo por su código QR."));
    }

    private void retirarInstalacion(int computadoraId) {
        jdbc.update("""
                UPDATE monitor_instalacion SET revocada = statement_timestamp() WHERE computadora_id = ? AND revocada IS NULL
                """, computadoraId);
        jdbc.update("""
                UPDATE monitor_estado_equipo SET conectividad = 'DESCONOCIDA', energia = 'DESCONOCIDA'
                WHERE computadora_id = ?
                """, computadoraId);
    }

    private boolean instalacionVigente(UUID instalacionId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM monitor_instalacion WHERE instalacion_id = ? AND revocada IS NULL)
                """, Boolean.class, instalacionId));
    }

    private void revocarRenovacionUsada(UUID instalacionId, String clave) {
        jdbc.update("""
                UPDATE monitor_sesion_cli s SET revocada = statement_timestamp()
                FROM monitor_renovacion_usada r WHERE r.sesion_id = s.sesion_id AND r.renovacion_hash = ?
                    AND s.instalacion_id = ? AND s.revocada IS NULL
                """, clave, instalacionId);
    }

    private boolean operadorValido(CuentaSesion sesion) {
        return Permiso.MANTENIMIENTO.permite("ROLE_" + sesion.rol());
    }

    private CuentaSesion leerCuenta(ResultSet fila, int indice) throws SQLException {
        return new CuentaSesion(fila.getObject("sesion_id", UUID.class), fila.getObject("instalacion_id", UUID.class), fila.getInt("usuario_id"),
                fila.getInt("computadora_id"), fila.getString("correo"), fila.getString("rol"));
    }

    private String generar(String prefijo, int longitud) {
        byte[] bytes = new byte[longitud];
        aleatorio.nextBytes(bytes);
        return prefijo + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String hash(String valor) {
        try {
            byte[] bytes = valor.getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException excepcion) {
            throw new IllegalStateException(excepcion);
        }
    }

    private BadOpaqueTokenException credencialInvalida() {
        return new BadOpaqueTokenException("Credencial del monitor inválida o vencida.");
    }

    public record InstalacionEmitida(UUID instalacionId, int computadoraId, String token) {
    }

    public record SesionEmitida(String token, String renovacion, String revocacion, int expiraEn, String correo, String rol) {
    }

    public record SesionVisible(UUID id, String codigoQr, Instant ultimoAcceso) {
    }

    public record CodigoEmitido(UUID id, String codigo, Instant vence, Instant servidorAhora) {
    }

    public record EstadoCodigo(String estado, Instant vence, Instant servidorAhora) {
    }

    private record CuentaSesion(UUID id, UUID instalacionId, int usuarioId, int computadoraId, String correo, String rol) {
    }

    private record EstadoCodigoFila(String tipo, OffsetDateTime vence, String estado, int usuarioId, OffsetDateTime ahora) {
    }

    private record InstantesCodigo(OffsetDateTime vence, OffsetDateTime ahora) {
    }

    private record Equipo(int id, int ubicacionId) {
    }

    private record AltaAutorizada(UUID emisionId, int ubicacionId) {
    }
}
