package com.utp.trazalab.monitor;

import com.utp.trazalab.usuarios.security.MonitorCredenciales;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
public class MonitoreoService {
    private static final String CAMPOS = """
            c.computadora_id, c.ubicacion_id, c.codigo_qr, c.numero_serie, c.marca, c.modelo,
                u.nombre AS aula, u.edificio, u.piso, s.nombre AS sede,
                i.instalacion_id, e.conectividad, e.energia, e.ultima_comunicacion, e.serie_detectada,
                m.inicio AS mantenimiento_desde,
                concat_ws(' ', actor.nombres, actor.apellidos) AS mantenimiento_autor
            """;
    private static final String RELACIONES = """
            FROM computadora c
            JOIN ubicacion u USING (ubicacion_id)
            JOIN sede s USING (sede_id)
            LEFT JOIN monitor_instalacion i ON i.computadora_id = c.computadora_id AND i.revocada IS NULL
            LEFT JOIN monitor_estado_equipo e ON e.computadora_id = c.computadora_id
            LEFT JOIN monitor_modo_mantenimiento m ON m.computadora_id = c.computadora_id AND m.fin IS NULL
            LEFT JOIN usuario actor ON actor.usuario_id = m.inicio_usuario_id
            """;
    private static final String ESTADO = "SELECT " + CAMPOS + RELACIONES;

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate parametros;
    private final ApplicationEventPublisher cambios;
    private final JsonMapper json;
    private final MonitorCredenciales credenciales;
    private final TransactionTemplate transacciones;
    private final AtomicBoolean revisarVencimientos = new AtomicBoolean(true);

    public MonitoreoService(JdbcTemplate jdbc, NamedParameterJdbcTemplate parametros, ApplicationEventPublisher cambios, JsonMapper json, MonitorCredenciales credenciales, PlatformTransactionManager transacciones) {
        this.jdbc = jdbc;
        this.parametros = parametros;
        this.cambios = cambios;
        this.json = json;
        this.credenciales = credenciales;
        this.transacciones = new TransactionTemplate(transacciones);
    }

    public EstadoMonitor estado(int computadoraId) {
        return estados(List.of(computadoraId)).getOrDefault(computadoraId, EstadoMonitor.SIN_DATOS);
    }

    public Map<Integer, EstadoMonitor> estados(Collection<Integer> computadoraIds) {
        if (computadoraIds.isEmpty()) {
            return Map.of();
        }
        return parametros.query(ESTADO + " WHERE c.computadora_id IN (:ids)", Map.of("ids", computadoraIds), filas -> {
            Map<Integer, EstadoMonitor> estados = new HashMap<>();
            while (filas.next()) {
                estados.put(filas.getInt("computadora_id"), leerEstado(filas));
            }
            return estados;
        });
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DetalleMonitor detalle(int computadoraId) {
        return jdbc.query("SELECT " + CAMPOS + ", e.inventario " + RELACIONES + " WHERE c.computadora_id = ?", (fila, indice) -> {
            String inventario = fila.getString("inventario");
            return new DetalleMonitor(leerEstado(fila), inventario == null ? null : json.readTree(inventario), eventos(computadoraId));
        }, computadoraId).stream().findFirst().orElseGet(() -> new DetalleMonitor(EstadoMonitor.SIN_DATOS, null, List.of()));
    }

    public EquipoMonitor identidad(int computadoraId) {
        return jdbc.query(ESTADO + " WHERE c.computadora_id = ?", (fila, indice) -> {
            EstadoMonitor estado = leerEstado(fila);
            String codigoQr = fila.getString("codigo_qr");
            String serie = fila.getString("numero_serie");
            String serieDetectada = fila.getString("serie_detectada");
            return new EquipoMonitor(computadoraId, codigoQr, serie, fila.getString("marca"), fila.getString("modelo"),
                    fila.getString("sede"), fila.getString("edificio"), fila.getObject("piso", Integer.class), fila.getString("aula"),
                    estado.ultimaComunicacion(), estado.conectividad(), estado.energia(), estado.mantenimientoActivo(), serieDetectada,
                    serieDetectada != null && !serie.equalsIgnoreCase(serieDetectada.strip()), estado.mantenimientoAutor(), estado.mantenimientoDesde());
        }, computadoraId).stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Equipo no disponible."));
    }

    @Transactional
    public EquipoMonitor senal(MonitorPrincipal instalacion) {
        EquipoBloqueado equipo = bloquear(instalacion);
        String anterior = jdbc.queryForObject("SELECT conectividad FROM monitor_estado_equipo WHERE computadora_id = ? FOR UPDATE", String.class, equipo.id());
        jdbc.update("""
                UPDATE monitor_estado_equipo
                SET ultima_comunicacion = statement_timestamp(), conectividad = 'EN_LINEA',
                    energia_observada = CASE WHEN energia = 'DESCONOCIDA' THEN statement_timestamp() ELSE energia_observada END,
                    energia = CASE WHEN energia = 'DESCONOCIDA' THEN 'ENCENDIDA' ELSE energia END
                WHERE computadora_id = ?
                """, equipo.id());
        EquipoMonitor identidad = identidad(equipo.id());
        if ("EN_LINEA".equals(anterior)) {
            cambios.publishEvent(new MonitoreoSenal(equipo.id(), equipo.ubicacionId(), identidad.ultimaComunicacion()));
        } else {
            publicar(equipo);
        }
        return identidad;
    }

    @Transactional
    public List<UUID> registrarEventos(MonitorPrincipal instalacion, Lote lote) {
        EquipoBloqueado equipo = bloquear(instalacion);
        boolean cambio = false;
        for (EventoEntrada evento : lote.eventos()) {
            String datos = validarDatos(evento);
            OffsetDateTime observado = evento.observadoUtc().atOffset(ZoneOffset.UTC);
            int insertados = jdbc.update("""
                    INSERT INTO monitor_evento (instalacion_id, evento_id, computadora_id, tipo, fuente, observado_utc, datos)
                    VALUES (?, ?, ?, ?, ?, ?, CAST(? AS jsonb))
                    ON CONFLICT (instalacion_id, evento_id) DO NOTHING
                    """, instalacion.instalacionId(), evento.id(), equipo.id(), evento.tipo().name(), evento.fuente().strip(), observado, datos);
            if (insertados != 0) {
                aplicarObservacion(equipo.id(), evento, observado, datos);
                cambio = true;
            }
        }
        if (cambio) {
            publicar(equipo);
        }
        return lote.eventos().stream().map(EventoEntrada::id).distinct().toList();
    }

    @Transactional
    public EquipoMonitor mantenimiento(MonitorPrincipal operador, boolean activo) {
        EquipoBloqueado equipo = bloquear(operador);
        if (activo && !"operativa".equals(equipo.estado())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El modo de mantenimiento requiere un equipo operativo.");
        }
        int cambiosModo;
        if (activo) {
            cambiosModo = jdbc.update("""
                    INSERT INTO monitor_modo_mantenimiento (modo_id, computadora_id, inicio_usuario_id)
                    VALUES (?, ?, ?)
                    ON CONFLICT (computadora_id) WHERE fin IS NULL DO NOTHING
                    """, UUID.randomUUID(), equipo.id(), operador.usuarioId());
        } else {
            cambiosModo = jdbc.update("""
                    UPDATE monitor_modo_mantenimiento SET fin = statement_timestamp(), fin_usuario_id = ?
                    WHERE computadora_id = ? AND fin IS NULL
                    """, operador.usuarioId(), equipo.id());
        }
        if (cambiosModo != 0) {
            publicar(equipo);
        }
        return identidad(equipo.id());
    }

    @Scheduled(fixedDelay = 200)
    public void comprobarVencimientos() {
        if (revisarVencimientos.getAndSet(false)) {
            try {
                vencerConexiones();
            } catch (RuntimeException excepcion) {
                revisarVencimientos.set(true);
                throw excepcion;
            }
        }
    }

    @TransactionalEventListener(classes = {MonitoreoCambio.class, MonitoreoSenal.class})
    public void reactivarComprobacion() {
        revisarVencimientos.set(true);
    }

    public void vencerConexiones() {
        Boolean pendientes = transacciones.execute(estado -> {
            List<MonitoreoCambio> vencidas = jdbc.query("""
                    UPDATE monitor_estado_equipo e
                    SET conectividad = 'SIN_COMUNICACION',
                        energia = CASE WHEN energia = 'APAGADO_NOTIFICADO' THEN energia ELSE 'DESCONOCIDA' END
                    FROM computadora c
                    WHERE c.computadora_id = e.computadora_id AND e.conectividad = 'EN_LINEA'
                        AND e.ultima_comunicacion <= statement_timestamp() - INTERVAL '15 seconds'
                    RETURNING c.computadora_id, c.ubicacion_id
                    """, (fila, indice) -> new MonitoreoCambio(fila.getInt(1), fila.getInt(2)));
            vencidas.forEach(cambios::publishEvent);
            return jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM monitor_estado_equipo WHERE conectividad = 'EN_LINEA')", Boolean.class);
        });
        if (Boolean.TRUE.equals(pendientes)) {
            revisarVencimientos.set(true);
        }
    }

    private EquipoBloqueado bloquear(MonitorPrincipal principal) {
        EquipoBloqueado equipo = jdbc.query("""
                SELECT computadora_id, ubicacion_id, estado FROM computadora WHERE computadora_id = ? FOR UPDATE
                """, (fila, indice) -> new EquipoBloqueado(fila.getInt(1), fila.getInt(2), fila.getString(3)), principal.computadoraId())
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Instalación revocada."));
        credenciales.exigirVigente(principal);
        return equipo;
    }

    private void publicar(EquipoBloqueado equipo) {
        cambios.publishEvent(new MonitoreoCambio(equipo.id(), equipo.ubicacionId()));
    }

    private List<EventoMonitor> eventos(int computadoraId) {
        return jdbc.query("""
                SELECT evento_id, tipo, fuente, observado_utc, recibido_utc, datos
                FROM monitor_evento WHERE computadora_id = ?
                ORDER BY observado_utc DESC, recibido_utc DESC, evento_id LIMIT 30
                """, (fila, indice) -> new EventoMonitor(fila.getObject("evento_id", UUID.class), fila.getString("tipo"),
                fila.getString("fuente"), fecha(fila, "observado_utc"), fecha(fila, "recibido_utc"), json.readTree(fila.getString("datos"))), computadoraId);
    }

    private EstadoMonitor leerEstado(ResultSet fila) throws SQLException {
        boolean instalado = fila.getObject("instalacion_id") != null;
        Instant inicioModo = fecha(fila, "mantenimiento_desde");
        return new EstadoMonitor(instalado,
                instalado ? fila.getString("conectividad") : "DESCONOCIDA",
                instalado ? fila.getString("energia") : "DESCONOCIDA",
                instalado ? fecha(fila, "ultima_comunicacion") : null,
                inicioModo != null, inicioModo == null ? null : fila.getString("mantenimiento_autor"), inicioModo);
    }

    private Instant fecha(ResultSet fila, String campo) throws SQLException {
        OffsetDateTime fecha = fila.getObject(campo, OffsetDateTime.class);
        return fecha == null ? null : fecha.toInstant();
    }

    private String validarDatos(EventoEntrada evento) {
        if (!evento.datos().isObject() || evento.observadoUtc().isAfter(Instant.now().plusSeconds(300))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Observación inválida.");
        }
        String datos = json.writeValueAsString(evento.datos());
        if (datos.getBytes(StandardCharsets.UTF_8).length > 32_768) {
            throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, "Observación demasiado grande.");
        }
        return datos;
    }

    private void aplicarObservacion(int computadoraId, EventoEntrada evento, OffsetDateTime observado, String datos) {
        switch (evento.tipo()) {
            case INVENTARIO -> jdbc.update("""
                    UPDATE monitor_estado_equipo SET inventario = CAST(? AS jsonb), inventario_observado = ?, serie_detectada = ?
                    WHERE computadora_id = ? AND (inventario_observado IS NULL OR inventario_observado <= ?)
                    """, datos, observado, serieDetectada(evento.datos()), computadoraId, observado);
            case INICIO, APAGADO -> jdbc.update("""
                    UPDATE monitor_estado_equipo SET energia = ?, energia_observada = ?
                    WHERE computadora_id = ? AND (energia_observada IS NULL OR energia_observada <= ?)
                    """, evento.tipo() == TipoEvento.INICIO ? "ENCENDIDA" : "APAGADO_NOTIFICADO", observado, computadoraId, observado);
            default -> {
                // Los otros eventos aportan contexto al historial del equipo.
            }
        }
    }

    private String serieDetectada(JsonNode inventario) {
        JsonNode dato = inventario.get("serieDetectada");
        if (dato == null || !dato.isString()) {
            return null;
        }
        String valor = dato.stringValue().strip();
        return valor.isBlank() || valor.length() > 120 ? null : valor;
    }

    public record EquipoMonitor(int id, String codigoQr, String serie, String marca, String modelo, String sede, String edificio, Integer piso, String aula, Instant ultimaComunicacion, String conectividad, String energia, boolean mantenimientoActivo, String serieDetectada, boolean serieDiscrepante, String mantenimientoAutor, Instant mantenimientoDesde) {
    }

    public record Lote(@NotNull @Size(min = 1, max = 16) List<@NotNull @Valid EventoEntrada> eventos) {
    }

    public record EventoEntrada(@NotNull UUID id, @NotNull TipoEvento tipo, @NotBlank @Size(max = 100) String fuente, @NotNull Instant observadoUtc, @NotNull JsonNode datos) {
    }

    public enum TipoEvento {
        INVENTARIO, PNP_CONECTADO, PNP_DESCONECTADO, WINDOWS, INICIO, APAGADO
    }

    private record EquipoBloqueado(int id, int ubicacionId, String estado) {
    }
}
