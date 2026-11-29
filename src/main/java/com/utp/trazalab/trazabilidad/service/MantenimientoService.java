package com.utp.trazalab.trazabilidad.service;

import com.utp.trazalab.trazabilidad.dto.FallaResumenDto;
import com.utp.trazalab.trazabilidad.dto.ComponenteMantenimientoDto;
import com.utp.trazalab.trazabilidad.dto.ComponenteResumenDto;
import com.utp.trazalab.trazabilidad.dto.EquipoMantenimientoDto;
import com.utp.trazalab.trazabilidad.dto.EquipoVerificacionDto;
import com.utp.trazalab.trazabilidad.dto.MantenimientoDetalleDto;
import com.utp.trazalab.trazabilidad.dto.MantenimientoResumenDto;
import com.utp.trazalab.exception.EquipoNoEncontradoException;
import com.utp.trazalab.exception.RecursoNoEncontradoException;
import com.utp.trazalab.trazabilidad.model.Componente;
import com.utp.trazalab.trazabilidad.model.Computadora;
import com.utp.trazalab.trazabilidad.model.EstadoVerificacionFalla;
import com.utp.trazalab.trazabilidad.model.Incidencia;
import com.utp.trazalab.trazabilidad.model.Mantenimiento;
import com.utp.trazalab.usuarios.model.Usuario;
import com.utp.trazalab.trazabilidad.repository.ComponenteRepository;
import com.utp.trazalab.trazabilidad.repository.AsignacionComponenteRepository;
import com.utp.trazalab.trazabilidad.repository.ComputadoraRepository;
import com.utp.trazalab.trazabilidad.repository.IncidenciaRepository;
import com.utp.trazalab.trazabilidad.repository.MantenimientoRepository;
import com.utp.trazalab.usuarios.service.UsuarioService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MantenimientoService {
    private record FallaAsociada(String tipo, EstadoVerificacionFalla estado) {
    }

    private static final List<String> ACCIONES_COMPONENTE = List.of(
            "intervenido", "instalado", "reemplazado", "retirado");

    private final UsuarioService usuarios;
    private final ComputadoraRepository computadoras;
    private final ComponenteRepository componentes;
    private final MantenimientoRepository mantenimientos;
    private final IncidenciaRepository incidencias;
    private final JdbcTemplate jdbcTemplate;
    private final AsignacionComponenteRepository asignaciones;
    private final Clock reloj;

    public MantenimientoService(UsuarioService usuarios, ComputadoraRepository computadoras, ComponenteRepository componentes, MantenimientoRepository mantenimientos, IncidenciaRepository incidencias, JdbcTemplate jdbcTemplate, AsignacionComponenteRepository asignaciones, Clock reloj) {
        this.usuarios = usuarios;
        this.computadoras = computadoras;
        this.componentes = componentes;
        this.mantenimientos = mantenimientos;
        this.incidencias = incidencias;
        this.jdbcTemplate = jdbcTemplate;
        this.asignaciones = asignaciones;
        this.reloj = reloj;
    }

    @Transactional
    public MantenimientoResumenDto registrar(Integer usuarioId, String codigoQr, String tipo, Integer fallaId, String descripcion, String accionComponente, String serieComponenteActual, String nombreComponenteNuevo, String tipoComponenteNuevo, String serieComponenteNuevo) {
        return registrar(usuarioId, codigoQr, tipo, fallaId, null, descripcion, accionComponente, serieComponenteActual,
                nombreComponenteNuevo, tipoComponenteNuevo, serieComponenteNuevo);
    }

    @Transactional
    public MantenimientoResumenDto registrar(Integer usuarioId, String codigoQr, String tipo, Integer fallaId, Integer incidenciaId, String descripcion, String accionComponente, String serieComponenteActual, String nombreComponenteNuevo, String tipoComponenteNuevo, String serieComponenteNuevo) {
        Usuario usuario = usuarios.buscarPorId(usuarioId)
                .filter(persona -> "activo".equalsIgnoreCase(persona.getEstado()))
                .orElseThrow(() -> new IllegalArgumentException("El usuario autenticado no existe o está inactivo."));
        String rol = usuario.getRol().getNombre();
        if (!"Administrador".equalsIgnoreCase(rol)
                && !"Técnico de Soporte".equalsIgnoreCase(rol)
                && !"Técnico de Laboratorio".equalsIgnoreCase(rol)) {
            throw new IllegalArgumentException("Tu cuenta no tiene permiso para registrar mantenimientos.");
        }
        if (codigoQr == null || codigoQr.isBlank()) {
            throw new IllegalArgumentException("Ingresa el código QR del equipo.");
        }
        if (tipo == null || !(tipo.equals("preventivo") || tipo.equals("correctivo"))) {
            throw new IllegalArgumentException("Selecciona mantenimiento preventivo o correctivo.");
        }
        if (descripcion == null || descripcion.isBlank() || descripcion.trim().length() > 1000) {
            throw new IllegalArgumentException("La descripción debe tener entre 1 y 1000 caracteres.");
        }

        Computadora computadora = computadoras.findByCodigoQrIgnoreCase(codigoQr.trim())
                .orElseThrow(EquipoNoEncontradoException::new);
        if (tipo.equals("correctivo") && fallaId == null) {
            throw new ConflictoCampoMantenimientoException("fallaId", "Selecciona la falla confirmada asociada al mantenimiento correctivo.");
        }
        Integer incidenciaVinculadaId = resolverIncidenciaVinculada(incidenciaId, fallaId);
        Incidencia incidencia = incidenciaVinculadaId == null ? null : incidencias.buscarParaModificar(incidenciaVinculadaId)
                .orElseThrow(() -> new IllegalArgumentException("La incidencia asociada al mantenimiento no existe."));
        if (incidencia != null) {
            validarIncidenciaParaMantenimiento(computadora, incidencia, fallaId);
        }
        if (fallaId != null) {
            Boolean confirmada = jdbcTemplate.queryForObject(
                    "SELECT EXISTS (SELECT 1 FROM falla WHERE falla_id = ? AND estado_verificacion = 'CONFIRMADA')",
                    Boolean.class, fallaId);
            if (!Boolean.TRUE.equals(confirmada)) {
                throw new ConflictoCampoMantenimientoException("fallaId", "La falla seleccionada debe estar confirmada.");
            }
        }
        LocalDateTime ahora = LocalDateTime.now(reloj);
        Mantenimiento mantenimiento = mantenimientos.saveAndFlush(new Mantenimiento(
                computadora, usuario, fallaId, incidenciaVinculadaId, tipo, descripcion.trim(), ahora));

        String accion = normalizarAccion(accionComponente);
        if (accion != null) {
            registrarAccionComponente(
                    mantenimiento.getId(),
                    computadora.getId(),
                    accion,
                    serieComponenteActual,
                    nombreComponenteNuevo,
                    tipoComponenteNuevo,
                    serieComponenteNuevo,
                    ahora);
        }

        if (incidencia != null) {
            incidencia.cerrar();
        }
        return MantenimientoResumenDto.desde(mantenimiento);
    }

    private Integer resolverIncidenciaVinculada(Integer incidenciaId, Integer fallaId) {
        if (fallaId == null) {
            return incidenciaId;
        }
        Integer incidenciaFalla = jdbcTemplate.query("SELECT incidencia_id FROM falla WHERE falla_id = ?",
                resultado -> resultado.next() ? resultado.getInt("incidencia_id") : null, fallaId);
        if (incidenciaFalla == null) {
            throw new ConflictoCampoMantenimientoException("fallaId", "La falla seleccionada no existe o pertenece a otro equipo.");
        }
        if (incidenciaId != null && !incidenciaId.equals(incidenciaFalla)) {
            throw new ConflictoCampoMantenimientoException("fallaId", "La falla seleccionada no corresponde a la incidencia indicada.");
        }
        return incidenciaFalla;
    }

    private void validarIncidenciaParaMantenimiento(Computadora computadora, Incidencia incidencia, Integer fallaId) {
        if (!computadora.getId().equals(incidencia.getComputadora().getId())) {
            if (fallaId != null) {
                throw new ConflictoCampoMantenimientoException("fallaId", "La falla seleccionada no existe o pertenece a otro equipo.");
            }
            throw new ConflictoCampoMantenimientoException("codigoQr", "La incidencia asociada pertenece a otro equipo.");
        }
        if (incidencia.isArchivada()) {
            throw new IllegalArgumentException("La incidencia está archivada y es de solo consulta.");
        }
    }

    @Transactional(readOnly = true)
    public List<MantenimientoResumenDto> consultarRecientes() {
        return mantenimientos.findTop50ByOrderByFechaDescIdDesc().stream()
                .map(MantenimientoResumenDto::desde)
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<MantenimientoResumenDto> consultarPagina(String equipo, String tipo, Pageable pageable) {
        String busqueda = equipo == null ? "" : equipo.strip();
        String filtroTipo = tipo == null || tipo.isBlank() ? "" : tipo.strip();
        return mantenimientos.buscar(busqueda, filtroTipo, pageable).map(MantenimientoResumenDto::desde);
    }

    @Transactional(readOnly = true)
    public MantenimientoDetalleDto consultarDetalle(Integer mantenimientoId) {
        Mantenimiento mantenimiento = mantenimientos.findById(mantenimientoId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el mantenimiento solicitado."));
        FallaAsociada falla = mantenimiento.getFallaId() == null ? null : jdbcTemplate.query(
                "SELECT tf.nombre, f.estado_verificacion FROM falla f JOIN tipo_falla tf ON tf.tipo_falla_id = f.tipo_falla_id "
                        + "WHERE f.falla_id = ?",
                resultado -> resultado.next() ? new FallaAsociada(resultado.getString("nombre"),
                        EstadoVerificacionFalla.valueOf(resultado.getString("estado_verificacion"))) : null,
                mantenimiento.getFallaId());
        List<ComponenteMantenimientoDto> movimientos = jdbcTemplate.query("""
                SELECT mc.accion, c.nombre, c.tipo, c.numero_serie
                FROM mantenimiento_componente mc
                JOIN componente c ON c.componente_id = mc.componente_id
                WHERE mc.mantenimiento_id = ?
                ORDER BY c.componente_id
                """, (resultado, numeroFila) -> new ComponenteMantenimientoDto(
                resultado.getString("accion"),
                resultado.getString("nombre"),
                resultado.getString("tipo"),
                resultado.getString("numero_serie")), mantenimientoId);
        return new MantenimientoDetalleDto(
                mantenimiento.getId(),
                mantenimiento.getComputadora().getCodigoQr(),
                mantenimiento.getTipo(),
                mantenimiento.getDescripcion(),
                mantenimiento.getUsuario().getNombres() + " " + mantenimiento.getUsuario().getApellidos(),
                mantenimiento.getFecha(),
                mantenimiento.getFallaId(),
                falla == null ? null : falla.tipo(),
                movimientos,
                mantenimiento.getIncidenciaId(),
                falla == null ? null : falla.estado());
    }

    @Transactional(readOnly = true)
    public EquipoMantenimientoDto consultarDatosEquipo(String codigoQr, Integer fallaSeleccionadaId) {
        return consultarDatosEquipo(codigoQr, fallaSeleccionadaId, null);
    }

    @Transactional(readOnly = true)
    public EquipoMantenimientoDto consultarDatosEquipo(String codigoQr, Integer fallaSeleccionadaId, Integer incidenciaId) {
        Computadora computadora = computadoras.findByCodigoQrIgnoreCase(codigoQr == null ? "" : codigoQr.strip())
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe una computadora con ese código QR."));
        if (incidenciaId != null) {
            Incidencia incidencia = incidencias.findById(incidenciaId)
                    .orElseThrow(() -> new RecursoNoEncontradoException("No existe la incidencia seleccionada."));
            validarIncidenciaParaMantenimiento(computadora, incidencia, null);
        }
        EquipoVerificacionDto equipo = new EquipoVerificacionDto(
                computadora.getId(),
                computadora.getCodigoQr(),
                computadora.getNumeroSerie(),
                computadora.getMarca(),
                computadora.getModelo(),
                DisponibilidadService.etiquetaUbicacion(computadora.getUbicacion()),
                computadora.getEstado().etiqueta());
        List<FallaResumenDto> fallasEquipo = jdbcTemplate.query("""
                SELECT f.falla_id, c.codigo_qr, tf.nombre AS tipo_falla,
                       f.descripcion_tecnica, f.fecha_registro
                FROM falla f
                JOIN incidencia i ON i.incidencia_id = f.incidencia_id
                JOIN computadora c ON c.computadora_id = i.computadora_id
                JOIN tipo_falla tf ON tf.tipo_falla_id = f.tipo_falla_id
                WHERE c.computadora_id = ? AND i.fecha_archivo IS NULL AND f.estado_verificacion = 'CONFIRMADA'
                  AND i.incidencia_id = COALESCE(?, i.incidencia_id)
                ORDER BY CASE WHEN f.falla_id = ? THEN 0 ELSE 1 END,
                         f.fecha_registro DESC, f.falla_id DESC
                LIMIT 50
                """, (resultado, numeroFila) -> new FallaResumenDto(
                resultado.getInt("falla_id"),
                resultado.getString("codigo_qr"),
                resultado.getString("tipo_falla"),
                resultado.getString("descripcion_tecnica"),
                resultado.getObject("fecha_registro", LocalDateTime.class)), computadora.getId(), incidenciaId, fallaSeleccionadaId);
        List<ComponenteResumenDto> componentesActuales = jdbcTemplate.query("""
                SELECT c.nombre, c.tipo, c.numero_serie
                FROM computadora_componente cc
                JOIN componente c ON c.componente_id = cc.componente_id
                WHERE cc.computadora_id = ? AND cc.fecha_retiro IS NULL
                ORDER BY c.tipo, c.nombre, c.componente_id
                """, (resultado, numeroFila) -> new ComponenteResumenDto(
                resultado.getString("nombre"),
                resultado.getString("tipo"),
                resultado.getString("numero_serie")), computadora.getId());
        return new EquipoMantenimientoDto(equipo, fallasEquipo, componentesActuales);
    }

    @Transactional(readOnly = true)
    public List<FallaResumenDto> consultarFallasRecientes() {
        return jdbcTemplate.query("""
                SELECT f.falla_id, c.codigo_qr, tf.nombre AS tipo_falla,
                       f.descripcion_tecnica, f.fecha_registro
                FROM falla f
                JOIN incidencia i ON i.incidencia_id = f.incidencia_id
                JOIN computadora c ON c.computadora_id = i.computadora_id
                JOIN tipo_falla tf ON tf.tipo_falla_id = f.tipo_falla_id
                WHERE i.fecha_archivo IS NULL AND f.estado_verificacion = 'CONFIRMADA'
                ORDER BY f.fecha_registro DESC, f.falla_id DESC
                LIMIT 50
                """, (resultado, numeroFila) -> new FallaResumenDto(
                resultado.getInt("falla_id"),
                resultado.getString("codigo_qr"),
                resultado.getString("tipo_falla"),
                resultado.getString("descripcion_tecnica"),
                resultado.getObject("fecha_registro", LocalDateTime.class)));
    }

    private void registrarAccionComponente(Integer mantenimientoId, Integer computadoraId, String accion, String serieActual, String nombreNuevo, String tipoNuevo, String serieNueva, LocalDateTime ahora) {
        if (!ACCIONES_COMPONENTE.contains(accion)) {
            throw new IllegalArgumentException("Selecciona una acción válida para el componente.");
        }

        if (accion.equals("intervenido") || accion.equals("retirado") || accion.equals("reemplazado")) {
            Componente actual = buscarComponenteActual(serieActual, computadoraId);
            if (accion.equals("intervenido")) {
                asignaciones.enlazarComponente(mantenimientoId, actual.getId(), accion);
                return;
            }

            int filasActualizadas = asignaciones.retirarDeComputadora(computadoraId, actual.getId(), ahora);
            if (filasActualizadas != 1) {
                throw new ConflictoCampoMantenimientoException("serieComponenteActual", "El componente ya no está instalado en el equipo indicado.");
            }
            asignaciones.enlazarComponente(mantenimientoId, actual.getId(), accion);
            if (accion.equals("retirado")) {
                return;
            }
        }

        Componente nuevo = crearComponenteNuevo(nombreNuevo, tipoNuevo, serieNueva);
        if (estaAsignado(nuevo.getId())) {
            throw new ConflictoCampoMantenimientoException("serieComponenteNuevo", "El componente ya está instalado en otra computadora.");
        }
        asignaciones.instalarEnComputadora(computadoraId, nuevo.getId(), ahora);
        asignaciones.enlazarComponente(mantenimientoId, nuevo.getId(), "instalado");
    }

    private Componente buscarComponenteActual(String numeroSerie, Integer computadoraId) {
        if (numeroSerie == null || numeroSerie.isBlank()) {
            throw new IllegalArgumentException("Ingresa la serie del componente instalado que se va a intervenir.");
        }
        Componente componente = componentes.findByNumeroSerieIgnoreCase(numeroSerie.trim())
                .orElseThrow(() -> new ConflictoCampoMantenimientoException("serieComponenteActual", "No existe un componente con esa serie."));
        Boolean asignado = jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM computadora_componente "
                        + "WHERE computadora_id = ? AND componente_id = ? AND fecha_retiro IS NULL)",
                Boolean.class,
                computadoraId,
                componente.getId());
        if (!Boolean.TRUE.equals(asignado)) {
            throw new ConflictoCampoMantenimientoException("serieComponenteActual", "El componente no está instalado actualmente en el equipo indicado.");
        }
        return componente;
    }

    private Componente crearComponenteNuevo(String nombre, String tipo, String serie) {
        if (nombre == null || nombre.isBlank() || tipo == null || tipo.isBlank()
                || serie == null || serie.isBlank()) {
            throw new IllegalArgumentException("Para instalar un componente, completa nombre, tipo y número de serie.");
        }
        if (nombre.trim().length() > 100 || tipo.trim().length() > 60 || serie.trim().length() > 80) {
            throw new IllegalArgumentException("Los datos del componente superan la longitud permitida.");
        }
        if (componentes.findByNumeroSerieIgnoreCase(serie.trim()).isPresent()) {
            throw new ConflictoCampoMantenimientoException("serieComponenteNuevo", "Ya existe un componente registrado con ese número de serie.");
        }
        return componentes.saveAndFlush(new Componente(nombre.trim(), tipo.trim(), serie.trim()));
    }

    private boolean estaAsignado(Integer componenteId) {
        Boolean asignado = jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM computadora_componente "
                        + "WHERE componente_id = ? AND fecha_retiro IS NULL)",
                Boolean.class,
                componenteId);
        return Boolean.TRUE.equals(asignado);
    }

    private String normalizarAccion(String accion) {
        if (accion == null || accion.isBlank()) {
            return null;
        }
        return accion.trim().toLowerCase(Locale.ROOT);
    }
}
