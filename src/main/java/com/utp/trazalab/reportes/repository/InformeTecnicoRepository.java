package com.utp.trazalab.reportes.repository;

import com.utp.trazalab.reportes.dto.InformeTecnicoDto.Barra;
import com.utp.trazalab.reportes.dto.InformeTecnicoDto.EquipoPrioritario;
import com.utp.trazalab.reportes.dto.InformeTecnicoDto.FallaPendiente;
import com.utp.trazalab.reportes.dto.InformeTecnicoDto.IncidenciaInforme;
import com.utp.trazalab.reportes.dto.InformeTecnicoDto.MantenimientoInforme;
import com.utp.trazalab.reportes.dto.InformeTecnicoDto.Preventivo;
import com.utp.trazalab.trazabilidad.model.CausaIncidencia;
import com.utp.trazalab.trazabilidad.model.ResultadoDiagnostico;
import java.sql.Types;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class InformeTecnicoRepository {
    private static final String FILTRO_EQUIPO = " AND (:qr = '' OR UPPER(c.codigo_qr) = UPPER(:qr))\n";
    private static final String INCIDENCIAS_EQUIPO = """
            FROM incidencia i
            JOIN computadora c ON c.computadora_id = i.computadora_id
            """;
    private static final String FILTRO_INCIDENCIAS = """
            WHERE i.fecha_registro >= :inicio AND i.fecha_registro < :fin
            """ + FILTRO_EQUIPO;
    private static final String INCIDENCIAS_PERIODO = INCIDENCIAS_EQUIPO + FILTRO_INCIDENCIAS;
    private static final String MANTENIMIENTOS_PERIODO = """
            FROM mantenimiento m
            JOIN computadora c ON c.computadora_id = m.computadora_id
            WHERE m.fecha >= :inicio AND m.fecha < :fin
            """ + FILTRO_EQUIPO;
    private static final String FALLAS_PERIODO = """
            FROM falla f
            JOIN incidencia i ON i.incidencia_id = f.incidencia_id
            JOIN computadora c ON c.computadora_id = i.computadora_id
            JOIN tipo_falla tf ON tf.tipo_falla_id = f.tipo_falla_id
            JOIN categoria_falla cf ON cf.categoria_falla_id = tf.categoria_falla_id
            WHERE f.estado_verificacion = 'CONFIRMADA'
              AND f.fecha_registro >= :inicio AND f.fecha_registro < :fin
              AND (CAST(:categoria AS INTEGER) IS NULL OR cf.categoria_falla_id = :categoria)
              AND (CAST(:tipo AS INTEGER) IS NULL OR tf.tipo_falla_id = :tipo)
            """ + FILTRO_EQUIPO;
    private static final String SIN_CORRECTIVO = """
            NOT EXISTS (
                SELECT 1
                FROM mantenimiento m
                WHERE m.falla_id = f.falla_id AND m.tipo = 'correctivo' AND m.fecha < :fin
            )
            """;

    private final JdbcClient jdbc;
    private final ZoneId zona;

    public InformeTecnicoRepository(JdbcClient jdbc, Clock reloj) {
        this.jdbc = jdbc;
        this.zona = reloj.getZone();
    }

    public List<Barra> incidenciasPorEstado(LocalDate desde, LocalDate hasta, String codigoQr) {
        String sql = "SELECT INITCAP(i.estado) AS etiqueta, COUNT(*) AS cantidad\n" + INCIDENCIAS_PERIODO + """
                GROUP BY i.estado
                ORDER BY CASE i.estado WHEN 'registrada' THEN 1 WHEN 'atendida' THEN 2 ELSE 3 END
                """;
        return consultaPeriodoIncidencias(sql, desde, hasta, codigoQr).query(Barra.class).list();
    }

    public List<EquipoPrioritario> equiposPrioritarios(LocalDate desde, LocalDate hasta, String codigoQr, int limite) {
        String sql = """
                SELECT c.codigo_qr, u.nombre AS aula, COUNT(*) AS incidencias,
                       COUNT(*) FILTER (WHERE i.estado IN ('registrada', 'atendida')) AS pendientes
                """ + INCIDENCIAS_EQUIPO + "JOIN ubicacion u ON u.ubicacion_id = c.ubicacion_id\n" + FILTRO_INCIDENCIAS + """
                GROUP BY c.computadora_id, c.codigo_qr, u.nombre
                ORDER BY pendientes DESC, incidencias DESC, c.codigo_qr
                LIMIT :limite
                """;
        return consultaPeriodoIncidencias(sql, desde, hasta, codigoQr).param("limite", limite)
                .query(EquipoPrioritario.class).list();
    }

    public List<Barra> causas(LocalDate desde, LocalDate hasta, String codigoQr) {
        String sql = """
                SELECT i.causa, COUNT(*) AS cantidad
                FROM incidencia i
                JOIN computadora c ON c.computadora_id = i.computadora_id
                WHERE i.fecha_diagnostico >= :inicio AND i.fecha_diagnostico < :fin
                """ + FILTRO_EQUIPO + "GROUP BY i.causa ORDER BY cantidad DESC, i.causa";
        return jdbc.sql(sql)
                .param("inicio", desde.atStartOfDay(zona).toOffsetDateTime())
                .param("fin", hasta.plusDays(1).atStartOfDay(zona).toOffsetDateTime())
                .param("qr", normalizarQr(codigoQr))
                .query((fila, numero) -> new Barra(CausaIncidencia.valueOf(fila.getString("causa")).getEtiqueta(), fila.getLong("cantidad")))
                .list();
    }

    public List<FallasCategoria> fallasPorCategoria(LocalDate desde, LocalDate hasta, String codigoQr, Integer tipoFallaId) {
        return fallasPorCategoria(desde, hasta, codigoQr, null, tipoFallaId);
    }

    public List<FallasCategoria> fallasPorCategoria(LocalDate desde, LocalDate hasta, String codigoQr, Integer categoriaFallaId, Integer tipoFallaId) {
        String sql = """
                SELECT cf.nombre AS categoria, COUNT(*) AS cantidad,
                """ + "COUNT(*) FILTER (WHERE " + SIN_CORRECTIVO + ") AS sin_correctivo\n"
                + FALLAS_PERIODO + "GROUP BY cf.nombre ORDER BY cantidad DESC, cf.nombre";
        return consultaPeriodo(sql, desde, hasta, codigoQr).param("categoria", categoriaFallaId, Types.INTEGER)
                .param("tipo", tipoFallaId, Types.INTEGER)
                .query((fila, numero) -> new FallasCategoria(
                        new Barra(fila.getString("categoria"), fila.getLong("cantidad")), fila.getLong("sin_correctivo")))
                .list();
    }

    public List<FallaPendiente> fallasSinCorrectivo(LocalDate desde, LocalDate hasta, String codigoQr, Integer tipoFallaId, Integer limite) {
        return fallasSinCorrectivo(desde, hasta, codigoQr, null, tipoFallaId, limite);
    }

    public List<FallaPendiente> fallasSinCorrectivo(LocalDate desde, LocalDate hasta, String codigoQr, Integer categoriaFallaId, Integer tipoFallaId, Integer limite) {
        String sql = """
                SELECT f.falla_id, f.incidencia_id, c.codigo_qr, tf.nombre AS tipo, f.fecha_registro
                """ + FALLAS_PERIODO + " AND " + SIN_CORRECTIVO + """
                ORDER BY f.fecha_registro DESC, f.falla_id DESC
                LIMIT CAST(:limite AS INTEGER)
                """;
        return consultaPeriodo(sql, desde, hasta, codigoQr).param("categoria", categoriaFallaId, Types.INTEGER)
                .param("tipo", tipoFallaId, Types.INTEGER).param("limite", limite, Types.INTEGER)
                .query((fila, numero) -> new FallaPendiente(fila.getInt("falla_id"), fila.getInt("incidencia_id"), fila.getString("codigo_qr"),
                        fila.getString("tipo"), fila.getObject("fecha_registro", LocalDateTime.class)))
                .list();
    }

    public List<Barra> mantenimientosPorTipo(LocalDate desde, LocalDate hasta, String codigoQr) {
        String sql = "SELECT INITCAP(m.tipo) AS etiqueta, COUNT(*) AS cantidad\n" + MANTENIMIENTOS_PERIODO + """
                GROUP BY m.tipo
                ORDER BY m.tipo DESC
                """;
        return consultaPeriodo(sql, desde, hasta, codigoQr).query(Barra.class).list();
    }

    public List<IncidenciaInforme> incidencias(LocalDate desde, LocalDate hasta, String codigoQr, Integer limite) {
        String sql = """
                SELECT i.incidencia_id, c.codigo_qr, i.fecha_registro, INITCAP(i.estado) AS estado, i.descripcion,
                       i.causa, i.resultado_diagnostico, i.accion_diagnostico, i.fecha_diagnostico,
                       i.fecha_archivo IS NOT NULL AS archivada
                """ + INCIDENCIAS_PERIODO + """
                ORDER BY (:vista AND i.estado IN ('registrada', 'atendida')) DESC,
                         CASE WHEN :vista AND i.estado IN ('registrada', 'atendida') THEN i.fecha_registro END ASC,
                         i.fecha_registro DESC, i.incidencia_id DESC
                LIMIT CAST(:limite AS INTEGER)
                """;
        return consultaPeriodoIncidencias(sql, desde, hasta, codigoQr).param("limite", limite, Types.INTEGER)
                .param("vista", limite != null)
                .query((fila, numero) -> {
                    boolean diagnosticada = fila.getObject("fecha_diagnostico") != null;
                    LocalDateTime fechaUtc = fila.getObject("fecha_registro", LocalDateTime.class);
                    return new IncidenciaInforme(fila.getInt("incidencia_id"), fila.getString("codigo_qr"),
                            fechaUtc.atZone(ZoneOffset.UTC).withZoneSameInstant(zona).toLocalDateTime(),
                            fila.getString("estado"), fila.getString("descripcion"),
                            diagnosticada ? CausaIncidencia.valueOf(fila.getString("causa")).getEtiqueta() : null,
                            diagnosticada ? ResultadoDiagnostico.valueOf(fila.getString("resultado_diagnostico")).getEtiqueta() : null,
                            fila.getString("accion_diagnostico"), fila.getBoolean("archivada"));
                })
                .list();
    }

    public List<MantenimientoInforme> mantenimientos(LocalDate desde, LocalDate hasta, String codigoQr, Integer limite) {
        String sql = """
                WITH registros AS (
                    SELECT m.mantenimiento_id, c.codigo_qr, m.fecha, m.tipo, m.descripcion, m.incidencia_id, m.falla_id
                """ + MANTENIMIENTOS_PERIODO + """
                    ORDER BY (m.tipo = 'correctivo') DESC, m.fecha DESC, m.mantenimiento_id DESC
                    LIMIT CAST(:limite AS INTEGER)
                )
                SELECT r.*, COALESCE(componentes.acciones, '') AS componentes
                FROM registros r
                LEFT JOIN LATERAL (
                    SELECT STRING_AGG(
                        CONCAT(INITCAP(mc.accion), ' · ', cp.nombre,
                            CASE WHEN cp.numero_serie IS NULL THEN '' ELSE CONCAT(' · Serie ', cp.numero_serie) END,
                            CASE WHEN mc.cantidad > 1 THEN CONCAT(' · Cantidad ', mc.cantidad) ELSE '' END),
                        CHR(10) ORDER BY cp.nombre, cp.componente_id) AS acciones
                    FROM mantenimiento_componente mc
                    JOIN componente cp ON cp.componente_id = mc.componente_id
                    WHERE mc.mantenimiento_id = r.mantenimiento_id
                ) componentes ON TRUE
                ORDER BY (r.tipo = 'correctivo') DESC, r.fecha DESC, r.mantenimiento_id DESC
                """;
        return consultaPeriodo(sql, desde, hasta, codigoQr).param("limite", limite, Types.INTEGER)
                .query((fila, numero) -> new MantenimientoInforme(fila.getInt("mantenimiento_id"), fila.getString("codigo_qr"),
                        fila.getObject("fecha", LocalDateTime.class), fila.getString("tipo"), fila.getString("descripcion"),
                        fila.getObject("incidencia_id", Integer.class), fila.getObject("falla_id", Integer.class), fila.getString("componentes")))
                .list();
    }

    public List<Preventivo> preventivos(LocalDate hasta, String codigoQr) {
        String sql = """
                SELECT c.codigo_qr, u.nombre AS aula, ultimo.fecha
                FROM computadora c
                JOIN ubicacion u ON u.ubicacion_id = c.ubicacion_id
                LEFT JOIN LATERAL (
                    SELECT MAX(m.fecha) AS fecha
                    FROM mantenimiento m
                    WHERE m.computadora_id = c.computadora_id AND m.tipo = 'preventivo' AND m.fecha < :fin
                ) ultimo ON TRUE
                WHERE TRUE
                """ + FILTRO_EQUIPO + """
                ORDER BY ultimo.fecha NULLS LAST, c.codigo_qr, c.computadora_id
                LIMIT 5
                """;
        return jdbc.sql(sql).param("fin", hasta.plusDays(1).atStartOfDay()).param("qr", normalizarQr(codigoQr))
                .query((fila, numero) -> {
                    LocalDateTime ultimaFecha = fila.getObject("fecha", LocalDateTime.class);
                    Long dias = ultimaFecha == null ? null : ChronoUnit.DAYS.between(ultimaFecha.toLocalDate(), hasta);
                    return new Preventivo(fila.getString("codigo_qr"), fila.getString("aula"), ultimaFecha, dias);
                })
                .list();
    }

    private JdbcClient.StatementSpec consultaPeriodo(String sql, LocalDate desde, LocalDate hasta, String codigoQr) {
        return jdbc.sql(sql)
                .param("inicio", desde.atStartOfDay())
                .param("fin", hasta.plusDays(1).atStartOfDay())
                .param("qr", normalizarQr(codigoQr));
    }

    private JdbcClient.StatementSpec consultaPeriodoIncidencias(String sql, LocalDate desde, LocalDate hasta, String codigoQr) {
        // Hibernate almacena el Instant de la incidencia en UTC en una columna TIMESTAMP.
        return jdbc.sql(sql)
                .param("inicio", desde.atStartOfDay(zona).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime())
                .param("fin", hasta.plusDays(1).atStartOfDay(zona).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime())
                .param("qr", normalizarQr(codigoQr));
    }

    private String normalizarQr(String codigoQr) {
        return codigoQr == null ? "" : codigoQr.trim();
    }

    public record FallasCategoria(Barra barra, long sinCorrectivo) {
    }
}
