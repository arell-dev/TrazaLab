package com.utp.trazalab.trazabilidad.service;

import com.utp.trazalab.trazabilidad.model.EstadoIncidencia;
import com.utp.trazalab.trazabilidad.model.CausaIncidencia;
import com.utp.trazalab.trazabilidad.model.EstadoVerificacionFalla;
import com.utp.trazalab.trazabilidad.model.ResultadoDiagnostico;
import com.utp.trazalab.trazabilidad.dto.FallaIncidenciaDto;
import com.utp.trazalab.trazabilidad.dto.FichaEquipoDto;
import com.utp.trazalab.trazabilidad.dto.HistorialComputadoraDto;
import com.utp.trazalab.trazabilidad.dto.IncidenciaRecienteDto;
import com.utp.trazalab.trazabilidad.dto.IncidenciaRegistradaDto;
import com.utp.trazalab.trazabilidad.dto.IncidenciaDetalleDto;
import com.utp.trazalab.trazabilidad.dto.MantenimientoResumenDto;
import com.utp.trazalab.exception.EquipoNoEncontradoException;
import com.utp.trazalab.exception.ClasificacionIncidenciaInvalidaException;
import com.utp.trazalab.exception.SintomaPersonalizadoInvalidoException;
import com.utp.trazalab.exception.RecursoNoEncontradoException;
import com.utp.trazalab.trazabilidad.model.Computadora;
import com.utp.trazalab.trazabilidad.model.Falla;
import com.utp.trazalab.trazabilidad.model.Incidencia;
import com.utp.trazalab.trazabilidad.model.TipoFalla;
import com.utp.trazalab.usuarios.dto.UsuarioResumenDto;
import com.utp.trazalab.usuarios.model.Usuario;
import com.utp.trazalab.trazabilidad.repository.ComputadoraRepository;
import com.utp.trazalab.trazabilidad.repository.FallaRepository;
import com.utp.trazalab.trazabilidad.repository.IncidenciaRepository;
import com.utp.trazalab.trazabilidad.repository.MantenimientoRepository;
import com.utp.trazalab.trazabilidad.repository.TipoFallaRepository;
import com.utp.trazalab.usuarios.service.UsuarioService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RegistroIncidencia {
    private static final int TAMANO_PAGINA_MAXIMO = 100;

    private final UsuarioService usuarios;
    private final ComputadoraRepository computadoras;
    private final IncidenciaRepository incidencias;
    private final FallaRepository fallas;
    private final TipoFallaRepository tiposFalla;
    private final MantenimientoRepository mantenimientos;
    private final Clock reloj;

    public RegistroIncidencia(UsuarioService usuarios, ComputadoraRepository computadoras, IncidenciaRepository incidencias, FallaRepository fallas, TipoFallaRepository tiposFalla, MantenimientoRepository mantenimientos, Clock reloj) {
        this.usuarios = usuarios;
        this.computadoras = computadoras;
        this.incidencias = incidencias;
        this.fallas = fallas;
        this.tiposFalla = tiposFalla;
        this.mantenimientos = mantenimientos;
        this.reloj = reloj;
    }

    @Transactional
    public IncidenciaRegistradaDto registrar(long usuarioId, String codigoQr, String descripcion) {
        return registrar(usuarioId, codigoQr, descripcion, null, null);
    }

    @Transactional
    public IncidenciaRegistradaDto registrar(long usuarioId, String codigoQr, String descripcion, Integer tipoFallaId) {
        return registrar(usuarioId, codigoQr, descripcion, tipoFallaId, null);
    }

    @Transactional
    public IncidenciaRegistradaDto registrar(long usuarioId, String codigoQr, String descripcion, Integer tipoFallaId, String detalleClasificacionPersonalizada) {
        Usuario usuario = usuarios.buscarPorId(Math.toIntExact(usuarioId))
                .orElseThrow(() -> new RecursoNoEncontradoException("El usuario indicado no existe."));
        if (!"activo".equalsIgnoreCase(usuario.getEstado())) {
            throw new IllegalArgumentException("El usuario está inactivo.");
        }
        if (!rolPuedeReportar(usuario.getRol().getNombre())) {
            throw new IllegalArgumentException("El rol del usuario no puede registrar incidencias.");
        }
        if (codigoQr == null || codigoQr.isBlank()) {
            throw new IllegalArgumentException("Ingresa un código QR de computadora.");
        }
        if (descripcion == null || descripcion.isBlank()) {
            throw new IllegalArgumentException("La descripción de la incidencia es obligatoria.");
        }
        if (descripcion.trim().length() > 500) {
            throw new IllegalArgumentException("La descripción no puede superar 500 caracteres.");
        }

        Computadora computadora = computadoras.findByCodigoQrIgnoreCase(codigoQr.trim())
                .orElseThrow(EquipoNoEncontradoException::new);
        TipoFalla tipoFalla = buscarClasificacionRequerida(tipoFallaId);
        String detalleValidado = validarDetalleClasificacion(tipoFalla, detalleClasificacionPersonalizada);
        Instant fechaRegistro = Instant.now(reloj);
        Incidencia guardada = incidencias.saveAndFlush(new Incidencia(
                computadora, usuario, descripcion.trim(), fechaRegistro, EstadoIncidencia.REGISTRADA, tipoFalla, detalleValidado));
        return convertirIncidencia(guardada);
    }

    @Transactional(readOnly = true)
    public List<com.utp.trazalab.trazabilidad.dto.TipoFallaResumenDto> consultarTiposFalla() {
        return tiposFalla.findAllByOrderByCategoria_NombreAscNombreAsc().stream()
                .map(tipo -> new com.utp.trazalab.trazabilidad.dto.TipoFallaResumenDto(
                        tipo.getId(), tipo.getCategoria().getNombre(), tipo.getNombre()))
                .toList();
    }

    @Transactional(readOnly = true)
    public Map<String, List<com.utp.trazalab.trazabilidad.dto.TipoFallaResumenDto>> consultarTiposFallaAgrupados() {
        Map<String, List<com.utp.trazalab.trazabilidad.dto.TipoFallaResumenDto>> grupos = new LinkedHashMap<>();
        consultarTiposFalla().forEach(tipo -> grupos.computeIfAbsent(tipo.categoria(), categoria -> new java.util.ArrayList<>()).add(tipo));
        Map<String, List<com.utp.trazalab.trazabilidad.dto.TipoFallaResumenDto>> gruposOrdenados = new LinkedHashMap<>();
        grupos.keySet().stream()
                .sorted(Comparator.comparing((String categoria) -> "Otros".equals(categoria))
                        .thenComparing(String.CASE_INSENSITIVE_ORDER))
                .forEach(categoria -> gruposOrdenados.put(categoria, grupos.get(categoria)));
        return gruposOrdenados;
    }

    @Transactional(readOnly = true)
    public Page<IncidenciaRegistradaDto> consultarIncidencias(Pageable pageable) {
        return consultarIncidencias(null, null, null, "activas", pageable);
    }

    @Transactional(readOnly = true)
    public Page<IncidenciaRegistradaDto> consultarIncidencias(String equipo, EstadoIncidencia estado, Pageable pageable) {
        return consultarIncidencias(equipo, estado, null, "activas", pageable);
    }

    @Transactional(readOnly = true)
    public Page<IncidenciaRegistradaDto> consultarIncidencias(String equipo, EstadoIncidencia estado, CausaIncidencia causa, String archivo, Pageable pageable) {
        Pageable ordenado = PageRequest.of(
                numeroPagina(pageable),
                limitarTamanoPagina(pageable),
                ordenIncidenciasDescendente());
        String busqueda = equipo == null ? "" : equipo.strip();
        boolean incluirActivas = !"archivadas".equals(archivo);
        boolean incluirArchivadas = "archivadas".equals(archivo) || "todas".equals(archivo);
        return incidencias.buscar(busqueda, estado, causa, incluirActivas, incluirArchivadas, ordenado).map(this::convertirIncidencia);
    }

    @Transactional(readOnly = true)
    public IncidenciaDetalleDto consultarDetalle(Integer incidenciaId) {
        Incidencia incidencia = buscarIncidencia(incidenciaId);
        List<Falla> fallasIncidencia = fallas.findAllByIncidencia_IdOrderByIdDesc(incidenciaId);
        List<Falla> confirmadas = fallasIncidencia.stream()
                .filter(falla -> falla.getEstadoVerificacion() == EstadoVerificacionFalla.CONFIRMADA)
                .limit(2)
                .toList();
        TipoFalla clasificacion = incidencia.getClasificacionReportada();
        Integer fallaUnicaId = confirmadas.size() == 1 ? confirmadas.getFirst().getId() : null;
        return new IncidenciaDetalleDto(
                incidencia.getId(),
                incidencia.getComputadora().getCodigoQr(),
                incidencia.getDescripcion(),
                incidencia.getEstado().name(),
                nombreCompleto(incidencia.getUsuario()),
                incidencia.getFechaRegistro(),
                clasificacion == null ? null : clasificacion.getNombre(),
                fallaUnicaId,
                clasificacion == null ? null : clasificacion.getId(),
                incidencia.getDetalleClasificacionPersonalizada(),
                incidencia.getCausa(),
                incidencia.getResultadoDiagnostico(),
                incidencia.getEvidenciaDiagnostico(),
                incidencia.getAccionDiagnostico(),
                nombreCompleto(incidencia.getDiagnosticadaPor()),
                incidencia.getFechaDiagnostico(),
                incidencia.isArchivada(),
                incidencia.getMotivoArchivo(),
                nombreCompleto(incidencia.getArchivadaPor()),
                incidencia.getFechaArchivo(),
                AsistenteDiagnostico.sugerir(incidencia.getDescripcion()),
                fallasIncidencia.stream().map(this::convertirFalla).toList(),
                mantenimientos.findAllByIncidenciaIdOrderByFechaDescIdDesc(incidenciaId).stream()
                        .map(MantenimientoResumenDto::desde).toList());
    }

    @Transactional
    public Integer revisar(Integer incidenciaId, String descripcion, EstadoIncidencia estado, Integer tipoFallaId, String detalleClasificacionPersonalizada) {
        Incidencia incidencia = buscarIncidenciaEditable(incidenciaId);
        if (estado == null) {
            throw new IllegalArgumentException("Selecciona el estado de la incidencia.");
        }
        if (incidencia.getEstado() == EstadoIncidencia.CERRADA && estado != EstadoIncidencia.CERRADA) {
            throw new IllegalArgumentException("La incidencia ya está cerrada.");
        }
        if (incidencia.getEstado() != EstadoIncidencia.CERRADA && estado == EstadoIncidencia.CERRADA) {
            throw new IllegalArgumentException("Para cerrar la incidencia, registra el diagnóstico o el mantenimiento asociado.");
        }
        TipoFalla tipoFalla = tipoFallaId == null
                ? incidencia.getClasificacionReportada()
                : buscarClasificacion(tipoFallaId);
        String detalleValidado = tipoFallaId == null
                ? incidencia.getDetalleClasificacionPersonalizada()
                : validarDetalleClasificacion(tipoFalla, detalleClasificacionPersonalizada);
        incidencia.revisar(textoRequerido(descripcion, 500, "la descripción"), estado, tipoFalla, detalleValidado);
        return incidencia.getId();
    }

    @Transactional
    public Integer diagnosticar(Integer incidenciaId, Integer usuarioId, CausaIncidencia causa, ResultadoDiagnostico resultado, String evidencia, String accion, Integer tipoFallaId, Integer fallaHistoricaId) {
        Usuario responsable = buscarTecnico(usuarioId);
        Incidencia incidencia = buscarIncidenciaEditable(incidenciaId);
        if (causa == null || resultado == null) {
            throw new IllegalArgumentException("Selecciona la causa y el resultado del diagnóstico.");
        }
        String evidenciaValidada = textoRequerido(evidencia, 1000, "la evidencia");
        String accionValidada = accion == null || accion.isBlank() ? null : textoRequerido(accion, 1000, "la acción");
        Instant fecha = Instant.now(reloj);
        if (resultado == ResultadoDiagnostico.FALLA_CONFIRMADA) {
            confirmarFalla(incidencia, tipoFallaId, fallaHistoricaId, evidenciaValidada, responsable, fecha);
        } else {
            if (tipoFallaId != null || fallaHistoricaId != null) {
                throw new IllegalArgumentException("Selecciona una falla solo al confirmarla.");
            }
            if (fallas.existsByIncidencia_IdAndEstadoVerificacion(incidenciaId, EstadoVerificacionFalla.CONFIRMADA)) {
                throw new IllegalArgumentException("La incidencia ya tiene una falla confirmada.");
            }
            if (resultado == ResultadoDiagnostico.SIN_FALLA_COMPROBADA && accionValidada == null) {
                throw new IllegalArgumentException("Registra la acción realizada para cerrar la incidencia.");
            }
        }
        incidencia.diagnosticar(causa, resultado, evidenciaValidada, accionValidada, responsable, fecha);
        return incidenciaId;
    }

    @Transactional
    public Integer descartarFallaHistorica(Integer incidenciaId, Integer usuarioId, Integer fallaId, String evidencia) {
        Usuario responsable = buscarTecnico(usuarioId);
        buscarIncidenciaEditable(incidenciaId);
        Falla falla = buscarFallaPendiente(incidenciaId, fallaId);
        falla.verificar(EstadoVerificacionFalla.DESCARTADA, textoRequerido(evidencia, 1000, "la evidencia"),
                responsable, Instant.now(reloj));
        return incidenciaId;
    }

    @Transactional
    public Integer archivar(Integer incidenciaId, Integer usuarioId, String motivo) {
        Usuario responsable = buscarTecnico(usuarioId);
        Incidencia incidencia = buscarIncidenciaEditable(incidenciaId);
        if (incidencia.getEstado() != EstadoIncidencia.CERRADA) {
            throw new IllegalArgumentException("Solo se pueden archivar incidencias cerradas.");
        }
        incidencia.archivar(textoRequerido(motivo, 500, "el motivo de archivo"), responsable, Instant.now(reloj));
        return incidenciaId;
    }

    private void confirmarFalla(Incidencia incidencia, Integer tipoFallaId, Integer fallaHistoricaId, String evidencia, Usuario responsable, Instant fecha) {
        if (fallaHistoricaId != null) {
            Falla falla = buscarFallaPendiente(incidencia.getId(), fallaHistoricaId);
            if (tipoFallaId != null && !tipoFallaId.equals(falla.getTipo().getId())) {
                throw new IllegalArgumentException("La falla histórica conserva su tipo de falla original.");
            }
            falla.verificar(EstadoVerificacionFalla.CONFIRMADA, evidencia, responsable, fecha);
            return;
        }
        if (tipoFallaId == null) {
            throw new IllegalArgumentException("Selecciona el tipo de falla confirmada.");
        }
        TipoFalla tipo = buscarClasificacion(tipoFallaId);
        if (fallas.existsByIncidencia_IdAndTipo_IdAndEstadoVerificacionAndEvidenciaVerificacion(
                incidencia.getId(), tipoFallaId, EstadoVerificacionFalla.CONFIRMADA, evidencia)) {
            return;
        }
        Falla nueva = new Falla(incidencia, tipo, evidencia, LocalDateTime.ofInstant(fecha, reloj.getZone()));
        nueva.verificar(EstadoVerificacionFalla.CONFIRMADA, evidencia, responsable, fecha);
        fallas.save(nueva);
    }

    private Falla buscarFallaPendiente(Integer incidenciaId, Integer fallaId) {
        if (fallaId == null) {
            throw new IllegalArgumentException("Selecciona una falla histórica.");
        }
        return fallas.findById(fallaId)
                .filter(falla -> Objects.equals(falla.getIncidencia().getId(), incidenciaId))
                .filter(falla -> falla.getEstadoVerificacion() == EstadoVerificacionFalla.POR_VERIFICAR)
                .orElseThrow(() -> new IllegalArgumentException("La falla indicada no está pendiente de revisión en esta incidencia."));
    }

    private Incidencia buscarIncidenciaEditable(Integer incidenciaId) {
        Incidencia incidencia = incidencias.buscarParaModificar(incidenciaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el reporte solicitado."));
        if (incidencia.isArchivada()) {
            throw new IllegalArgumentException("La incidencia está archivada y es de solo consulta.");
        }
        return incidencia;
    }

    private Usuario buscarTecnico(Integer usuarioId) {
        return usuarios.buscarPorId(usuarioId)
                .filter(usuario -> "activo".equalsIgnoreCase(usuario.getEstado()))
                .filter(usuario -> List.of("Administrador", "Técnico de Soporte", "Técnico de Laboratorio")
                        .contains(usuario.getRol().getNombre()))
                .orElseThrow(() -> new IllegalArgumentException("Tu cuenta no tiene permiso para gestionar incidencias."));
    }

    private String textoRequerido(String texto, int maximo, String campo) {
        if (texto == null || texto.isBlank() || texto.strip().length() > maximo) {
            throw new IllegalArgumentException("Completa " + campo + " con un máximo de " + maximo + " caracteres.");
        }
        return texto.strip();
    }

    private Incidencia buscarIncidencia(Integer incidenciaId) {
        return incidencias.findById(incidenciaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el reporte solicitado."));
    }

    private TipoFalla buscarClasificacion(Integer tipoFallaId) {
        if (tipoFallaId == null) {
            return null;
        }
        return tiposFalla.findById(tipoFallaId).orElseThrow(ClasificacionIncidenciaInvalidaException::new);
    }

    private TipoFalla buscarClasificacionRequerida(Integer tipoFallaId) {
        if (tipoFallaId == null) {
            throw new ClasificacionIncidenciaInvalidaException();
        }
        return buscarClasificacion(tipoFallaId);
    }

    private String validarDetalleClasificacion(TipoFalla tipoFalla, String detalleClasificacionPersonalizada) {
        String detalle = detalleClasificacionPersonalizada == null ? null : detalleClasificacionPersonalizada.strip();
        if (esClasificacionOtro(tipoFalla)) {
            if (detalle == null || detalle.isBlank()) {
                throw new SintomaPersonalizadoInvalidoException("Describe el síntoma para la opción «Otro».");
            }
            if (detalle.length() > 160) {
                throw new SintomaPersonalizadoInvalidoException("El detalle personalizado no puede superar 160 caracteres.");
            }
            return detalle;
        }
        if (detalle != null && !detalle.isBlank()) {
            throw new SintomaPersonalizadoInvalidoException("El detalle personalizado solo se utiliza con la opción «Otro».");
        }
        return null;
    }

    private boolean esClasificacionOtro(TipoFalla tipoFalla) {
        return "Otros".equalsIgnoreCase(tipoFalla.getCategoria().getNombre())
                && "Otro".equalsIgnoreCase(tipoFalla.getNombre());
    }

    @Transactional(readOnly = true)
    public UsuarioResumenDto consultarUsuarioAutenticado(String correo) {
        if (correo == null || correo.isBlank()) {
            throw new IllegalStateException("No se encontró el correo del usuario autenticado.");
        }

        Usuario usuario = usuarios.buscarPorCorreo(correo.trim())
                .orElseThrow(() -> new IllegalStateException(
                        "La cuenta autenticada no existe en la base de datos."));
        if (!"activo".equalsIgnoreCase(usuario.getEstado())
                || !rolPuedeReportar(usuario.getRol().getNombre())) {
            throw new IllegalStateException(
                    "La cuenta autenticada debe estar activa y tener un rol autorizado para registrar incidencias.");
        }

        return convertirUsuario(usuario);
    }

    @Transactional(readOnly = true)
    public HistorialComputadoraDto consultarHistorialComputadora(String codigoQr, Pageable pageable) {
        Computadora computadora = buscarComputadora(codigoQr);
        Pageable ordenado = PageRequest.of(
                numeroPagina(pageable),
                limitarTamanoPagina(pageable),
                ordenIncidenciasAscendente());
        Page<IncidenciaRegistradaDto> historial = incidencias
                .findAllByComputadora_IdOrderByFechaRegistroAscIdAsc(computadora.getId(), ordenado)
                .map(this::convertirIncidencia);
        return convertirHistorialComputadora(computadora, historial);
    }

    @Transactional(readOnly = true)
    public FichaEquipoDto consultarHistorialRecienteComputadora(String codigoQr) {
        Computadora computadora = buscarComputadora(codigoQr);
        List<IncidenciaRecienteDto> historial = incidencias
                .findTop5ByComputadora_IdOrderByFechaRegistroDescIdDesc(computadora.getId())
                .stream()
                .map(this::convertirIncidenciaHistorialReciente)
                .toList();

        return new FichaEquipoDto(
                computadora.getId(),
                computadora.getCodigoQr(),
                computadora.getNumeroSerie(),
                computadora.getMarca(),
                computadora.getModelo(),
                convertirUbicacion(computadora),
                computadora.getEstado().etiqueta(),
                historial);
    }

    private Computadora buscarComputadora(String codigoQr) {
        if (codigoQr == null || codigoQr.isBlank()) {
            throw new IllegalArgumentException("Ingresa el código QR de la computadora.");
        }

        return computadoras.findByCodigoQrIgnoreCase(codigoQr.trim())
                .orElseThrow(() -> new RecursoNoEncontradoException(
                        "No existe una computadora con ese código QR."));
    }

    private HistorialComputadoraDto convertirHistorialComputadora(Computadora computadora, Page<IncidenciaRegistradaDto> historial) {
        return new HistorialComputadoraDto(
                computadora.getId(),
                computadora.getCodigoQr(),
                computadora.getNumeroSerie(),
                computadora.getMarca(),
                computadora.getModelo(),
                convertirUbicacion(computadora),
                computadora.getEstado().etiqueta(),
                historial);
    }

    private String convertirUbicacion(Computadora computadora) {
        String ubicacion = computadora.getUbicacion().getNombre();
        String edificio = computadora.getUbicacion().getEdificio();
        Integer piso = computadora.getUbicacion().getPiso();
        String detalle = computadora.getUbicacion().getDetalle();
        if (edificio != null && !edificio.isBlank()) {
            ubicacion += " · " + edificio;
        }
        if (piso != null) {
            ubicacion += ", piso " + piso;
        }
        if (detalle != null && !detalle.isBlank()) {
            ubicacion += " · " + detalle;
        }

        return ubicacion;
    }

    private IncidenciaRegistradaDto convertirIncidencia(Incidencia incidencia) {
        return new IncidenciaRegistradaDto(
                incidencia.getId(),
                incidencia.getUsuario().getId(),
                incidencia.getUsuario().getNombres() + " " + incidencia.getUsuario().getApellidos(),
                incidencia.getComputadora().getCodigoQr(),
                incidencia.getDescripcion(),
                incidencia.getFechaRegistro(),
                incidencia.getEstado().name().toLowerCase(Locale.ROOT),
                incidencia.getCausa(),
                incidencia.getResultadoDiagnostico(),
                incidencia.isArchivada());
    }

    private IncidenciaRecienteDto convertirIncidenciaHistorialReciente(Incidencia incidencia) {
        return new IncidenciaRecienteDto(
                incidencia.getId(),
                incidencia.getDescripcion(),
                incidencia.getFechaRegistro(),
                incidencia.getEstado().name().toLowerCase(Locale.ROOT),
                incidencia.getCausa(),
                incidencia.isArchivada());
    }

    private FallaIncidenciaDto convertirFalla(Falla falla) {
        return new FallaIncidenciaDto(falla.getId(), falla.getTipo().getNombre(), falla.getDescripcionTecnica(),
                falla.getEstadoVerificacion(), falla.getEvidenciaVerificacion(), nombreCompleto(falla.getVerificadaPor()),
                falla.getFechaVerificacion());
    }

    private String nombreCompleto(Usuario usuario) {
        return usuario == null ? null : usuario.getNombres() + " " + usuario.getApellidos();
    }

    private UsuarioResumenDto convertirUsuario(Usuario usuario) {
        return new UsuarioResumenDto(
                usuario.getId(),
                usuario.getNombres(),
                usuario.getApellidos(),
                usuario.getRol().getNombre(),
                usuario.getEstado());
    }

    private boolean rolPuedeReportar(String nombreRol) {
        String normalizado = nombreRol.toLowerCase(Locale.ROOT);
        return normalizado.equals("administrador") || normalizado.equals("docente") || normalizado.equals("responsable")
                || normalizado.equals("técnico de soporte") || normalizado.equals("técnico de laboratorio");
    }

    private Sort ordenIncidenciasDescendente() {
        return Sort.by(Incidencia::getFechaRegistro, Incidencia::getId)
                .descending();
    }

    private Sort ordenIncidenciasAscendente() {
        return Sort.by(Incidencia::getFechaRegistro, Incidencia::getId)
                .ascending();
    }

    private int limitarTamanoPagina(Pageable pageable) {
        if (pageable.isUnpaged()) {
            return TAMANO_PAGINA_MAXIMO;
        }

        return Math.max(1, Math.min(pageable.getPageSize(), TAMANO_PAGINA_MAXIMO));
    }

    private int numeroPagina(Pageable pageable) {
        return pageable.isPaged() ? pageable.getPageNumber() : 0;
    }
}
