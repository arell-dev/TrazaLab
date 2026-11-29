package com.utp.trazalab.trazabilidad.controller;

import com.utp.trazalab.exception.ClasificacionIncidenciaInvalidaException;
import com.utp.trazalab.exception.EquipoNoEncontradoException;
import com.utp.trazalab.exception.SintomaPersonalizadoInvalidoException;
import com.utp.trazalab.trazabilidad.controller.form.ArchivoIncidenciaForm;
import com.utp.trazalab.trazabilidad.controller.form.DescarteFallaForm;
import com.utp.trazalab.trazabilidad.controller.form.DiagnosticoIncidenciaForm;
import com.utp.trazalab.trazabilidad.controller.form.IncidenciaEdicionForm;
import com.utp.trazalab.trazabilidad.controller.form.IncidenciaForm;
import com.utp.trazalab.trazabilidad.dto.IncidenciaDetalleDto;
import com.utp.trazalab.trazabilidad.dto.IncidenciaRegistradaDto;
import com.utp.trazalab.trazabilidad.dto.IncidenciaSolicitudDto;
import com.utp.trazalab.trazabilidad.model.CausaIncidencia;
import com.utp.trazalab.trazabilidad.model.EstadoIncidencia;
import com.utp.trazalab.trazabilidad.model.ResultadoDiagnostico;
import com.utp.trazalab.trazabilidad.service.IncidenciaService;
import jakarta.validation.Valid;
import java.util.Locale;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/incidencias")
public class IncidenciaController {
    private static final int TAMANO_PAGINA = 25;

    private final IncidenciaService servicio;

    public IncidenciaController(IncidenciaService servicio) {
        this.servicio = servicio;
    }

    @GetMapping
    public String listar(@RequestParam(defaultValue = "0") int pagina, @RequestParam(required = false) String equipo, @RequestParam(required = false) String estado, @RequestParam(required = false) String causa, @RequestParam(defaultValue = "activas") String archivo, Model model) {
        prepararListado(pagina, equipo, estado, causa, archivo, model);
        return "incidencias/listado";
    }

    @GetMapping("/resultados")
    public String resultados(@RequestParam(defaultValue = "0") int pagina, @RequestParam(required = false) String equipo, @RequestParam(required = false) String estado, @RequestParam(required = false) String causa, @RequestParam(defaultValue = "activas") String archivo, Model model) {
        prepararListado(pagina, equipo, estado, causa, archivo, model);
        return "incidencias/resultados :: resultados";
    }

    @GetMapping("/{incidenciaId}")
    public String detalle(@PathVariable Integer incidenciaId, @RequestParam(defaultValue = "0") int pagina, @RequestParam(required = false) String equipo, @RequestParam(required = false) String estado, @RequestParam(required = false) String causa, @RequestParam(required = false) String archivo, Model model) {
        String vista = prepararDetalle(incidenciaId, model);
        String archivoFiltro = archivo == null ? (String) model.getAttribute("archivoFiltro") : interpretarArchivo(archivo, model);
        prepararFiltros(equipo, interpretarEstado(estado, model), interpretarCausa(causa, model), archivoFiltro, Math.max(pagina, 0), model);
        return vista;
    }

    @GetMapping("/nueva")
    public String nueva(@RequestParam(required = false) String codigoQr, Model model) {
        IncidenciaForm formulario = new IncidenciaForm();
        formulario.setCodigoQr(codigoQr);
        model.addAttribute("registroIncidencia", formulario);
        agregarTiposFalla(model);
        return "incidencias/nueva";
    }

    @PostMapping
    public String registrar(@Valid @ModelAttribute("registroIncidencia") IncidenciaForm formulario, BindingResult errores, Model model, RedirectAttributes redireccion) {
        if (errores.hasErrors()) {
            agregarTiposFalla(model);
            return "incidencias/nueva";
        }

        try {
            IncidenciaSolicitudDto solicitud = new IncidenciaSolicitudDto();
            solicitud.setUsuarioId(usuarioId(SecurityContextHolder.getContext().getAuthentication()));
            solicitud.setCodigoQr(formulario.getCodigoQr());
            solicitud.setDescripcion(formulario.getDescripcion());
            servicio.registrar(solicitud, formulario.getTipoFallaId(), formulario.getDetalleClasificacionPersonalizada());
            redireccion.addFlashAttribute("mensajeExito", "Incidencia registrada.");
            return "redirect:/incidencias";
        } catch (EquipoNoEncontradoException error) {
            errores.rejectValue("codigoQr", "equipo.no-encontrado", error.getMessage());
        } catch (ClasificacionIncidenciaInvalidaException error) {
            errores.rejectValue("tipoFallaId", "incidencia.clasificacion", error.getMessage());
        } catch (SintomaPersonalizadoInvalidoException error) {
            errores.rejectValue("detalleClasificacionPersonalizada", "incidencia.sintoma-personalizado", error.getMessage());
        } catch (IllegalArgumentException error) {
            errores.reject("incidencia.invalida", error.getMessage());
        } catch (IllegalStateException error) {
            errores.reject("incidencia.no-disponible", "No se pudo registrar el reporte con la configuración actual.");
        }
        agregarTiposFalla(model);
        return "incidencias/nueva";
    }

    @GetMapping("/{incidenciaId}/editar")
    public String editar(@PathVariable Integer incidenciaId, Model model) {
        IncidenciaDetalleDto incidencia = servicio.consultarDetalle(incidenciaId);
        if (incidencia.archivada()) {
            return "redirect:/incidencias/" + incidenciaId;
        }

        model.addAttribute("edicionIncidencia", new IncidenciaEdicionForm(
                incidencia.descripcion(), EstadoIncidencia.valueOf(incidencia.estado()), incidencia.clasificacionId(), incidencia.detalleClasificacionPersonalizada()));
        model.addAttribute("incidencia", incidencia);
        agregarTiposFalla(model);
        return "incidencias/editar";
    }

    @PostMapping("/{incidenciaId}/editar")
    public String guardarEdicion(@PathVariable Integer incidenciaId, @Valid @ModelAttribute("edicionIncidencia") IncidenciaEdicionForm formulario, BindingResult errores, Model model, RedirectAttributes redireccion) {
        if (!errores.hasErrors()) {
            try {
                servicio.revisar(incidenciaId, formulario.descripcion(), formulario.estado(), formulario.tipoFallaId(), formulario.detalleClasificacionPersonalizada());
                redireccion.addFlashAttribute("mensajeExito", "Incidencia actualizada.");
                return "redirect:/incidencias/" + incidenciaId;
            } catch (ClasificacionIncidenciaInvalidaException error) {
                errores.rejectValue("tipoFallaId", "incidencia.clasificacion", error.getMessage());
            } catch (SintomaPersonalizadoInvalidoException error) {
                errores.rejectValue("detalleClasificacionPersonalizada", "incidencia.sintoma-personalizado", error.getMessage());
            } catch (IllegalArgumentException error) {
                errores.reject("incidencia.edicion.invalida", error.getMessage());
            }
        }
        IncidenciaDetalleDto incidencia = servicio.consultarDetalle(incidenciaId);
        if (incidencia.archivada()) {
            redireccion.addFlashAttribute("mensajeError", "La incidencia archivada está disponible para consulta.");
            return "redirect:/incidencias/" + incidenciaId;
        }

        model.addAttribute("incidencia", incidencia);
        agregarTiposFalla(model);
        return "incidencias/editar";
    }

    @PostMapping("/{incidenciaId}/diagnostico")
    public String diagnosticar(@PathVariable Integer incidenciaId, @Valid @ModelAttribute("diagnosticoForm") DiagnosticoIncidenciaForm formulario, BindingResult errores, Authentication autenticacion, Model model, RedirectAttributes redireccion) {
        if (formulario.resultado() == ResultadoDiagnostico.SIN_FALLA_COMPROBADA && (formulario.accion() == null || formulario.accion().isBlank())) {
            errores.rejectValue("accion", "incidencia.diagnostico.accion", "Indica la acción que resolvió la incidencia.");
        }
        if (formulario.resultado() == ResultadoDiagnostico.FALLA_CONFIRMADA && formulario.fallaId() == null && formulario.tipoFallaId() == null) {
            errores.rejectValue("tipoFallaId", "incidencia.diagnostico.tipo", "Selecciona el tipo de falla confirmada.");
        }
        if (!errores.hasErrors()) {
            try {
                servicio.diagnosticar(incidenciaId, usuarioId(autenticacion), formulario.causa(), formulario.resultado(), formulario.evidencia(), formulario.accion(), formulario.tipoFallaId(), formulario.fallaId());
                String mensaje = formulario.resultado() == ResultadoDiagnostico.SIN_FALLA_COMPROBADA
                        ? "Incidencia cerrada sin falla comprobada."
                        : "Diagnóstico guardado.";
                redireccion.addFlashAttribute("mensajeExito", mensaje);
                return "redirect:/incidencias/" + incidenciaId;
            } catch (IllegalArgumentException error) {
                errores.reject("incidencia.diagnostico.invalido", error.getMessage());
            }
        }
        return prepararDetalle(incidenciaId, model);
    }

    @PostMapping("/{incidenciaId}/fallas/{fallaId}/descartar")
    public String descartarFalla(@PathVariable Integer incidenciaId, @PathVariable Integer fallaId, @Valid @ModelAttribute("descarteFallaForm") DescarteFallaForm formulario, BindingResult errores, Authentication autenticacion, Model model, RedirectAttributes redireccion) {
        if (!errores.hasErrors()) {
            try {
                servicio.descartarFallaHistorica(incidenciaId, usuarioId(autenticacion), fallaId, formulario.evidencia());
                redireccion.addFlashAttribute("mensajeExito", "Falla histórica descartada.");
                return "redirect:/incidencias/" + incidenciaId;
            } catch (IllegalArgumentException error) {
                errores.reject("incidencia.falla.descarte.invalido", error.getMessage());
            }
        }
        model.addAttribute("fallaDescarteId", fallaId);
        return prepararDetalle(incidenciaId, model);
    }

    @PostMapping("/{incidenciaId}/archivar")
    public String archivar(@PathVariable Integer incidenciaId, @Valid @ModelAttribute("archivoForm") ArchivoIncidenciaForm formulario, BindingResult errores, Authentication autenticacion, Model model, RedirectAttributes redireccion) {
        if (!errores.hasErrors()) {
            try {
                servicio.archivar(incidenciaId, usuarioId(autenticacion), formulario.motivo());
                redireccion.addFlashAttribute("mensajeExito", "Incidencia archivada. Sigue disponible en el historial.");
                return "redirect:/incidencias/" + incidenciaId;
            } catch (IllegalArgumentException error) {
                errores.reject("incidencia.archivo.invalido", error.getMessage());
            }
        }
        return prepararDetalle(incidenciaId, model);
    }

    private String prepararDetalle(Integer incidenciaId, Model model) {
        IncidenciaDetalleDto incidencia = servicio.consultarDetalle(incidenciaId);
        if (!model.containsAttribute("archivoFiltro")) {
            prepararFiltros(null, null, null, incidencia.archivada() ? "archivadas" : "activas", 0, model);
        }
        model.addAttribute("incidencia", incidencia);
        model.addAttribute("titulo", "Incidencia");
        model.addAttribute("seccion", "incidencias");
        model.addAttribute("tiposFalla", servicio.consultarTiposFalla());
        model.addAttribute("resultadosDiagnostico", ResultadoDiagnostico.values());
        if (!model.containsAttribute("diagnosticoForm")) {
            model.addAttribute("diagnosticoForm", new DiagnosticoIncidenciaForm(incidencia.causa(), null, null, null, null, null));
        }
        if (!model.containsAttribute("archivoForm")) {
            model.addAttribute("archivoForm", new ArchivoIncidenciaForm(null));
        }
        if (!model.containsAttribute("descarteFallaForm")) {
            model.addAttribute("descarteFallaForm", new DescarteFallaForm(null));
        }
        return "incidencias/detalle";
    }

    private int usuarioId(Authentication autenticacion) {
        return servicio.consultarUsuarioAutenticado(autenticacion.getName()).id();
    }

    private void prepararListado(int pagina, String equipo, String estado, String causa, String archivo, Model model) {
        int paginaActual = Math.max(pagina, 0);
        EstadoIncidencia estadoFiltro = interpretarEstado(estado, model);
        CausaIncidencia causaFiltro = interpretarCausa(causa, model);
        String archivoFiltro = interpretarArchivo(archivo, model);
        Page<IncidenciaRegistradaDto> incidencias = servicio.consultarIncidencias(
                equipo, estadoFiltro, causaFiltro, archivoFiltro, PageRequest.of(paginaActual, TAMANO_PAGINA));
        if (paginaActual > 0 && paginaActual >= incidencias.getTotalPages()) {
            incidencias = servicio.consultarIncidencias(equipo, estadoFiltro, causaFiltro, archivoFiltro, PageRequest.of(0, TAMANO_PAGINA));
        }

        prepararFiltros(equipo, estadoFiltro, causaFiltro, archivoFiltro, incidencias.getNumber(), model);
        model.addAttribute("incidencias", incidencias);
    }

    private void agregarTiposFalla(Model model) {
        model.addAttribute("tiposFallaPorCategoria", servicio.consultarTiposFallaAgrupados());
    }

    private EstadoIncidencia interpretarEstado(String estado, Model model) {
        if (estado == null || estado.isBlank()) {
            return null;
        }

        try {
            return EstadoIncidencia.valueOf(estado.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException error) {
            model.addAttribute("errorFiltro", "Selecciona un estado válido.");
            return null;
        }
    }

    private CausaIncidencia interpretarCausa(String causa, Model model) {
        if (causa == null || causa.isBlank()) {
            return null;
        }

        try {
            return CausaIncidencia.valueOf(causa.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException error) {
            model.addAttribute("errorFiltro", "Selecciona una causa válida.");
            return null;
        }
    }

    private String interpretarArchivo(String archivo, Model model) {
        String valor = archivo.strip().toLowerCase(Locale.ROOT);
        if (valor.equals("activas") || valor.equals("archivadas") || valor.equals("todas")) {
            return valor;
        }

        model.addAttribute("errorFiltro", "Selecciona una opción de archivo válida.");
        return "activas";
    }

    private void prepararFiltros(String equipo, EstadoIncidencia estado, CausaIncidencia causa, String archivo, int pagina, Model model) {
        model.addAttribute("equipoFiltro", equipo == null ? "" : equipo.strip());
        model.addAttribute("estadoFiltro", estado == null ? "" : estado.name());
        model.addAttribute("causaFiltro", causa == null ? "" : causa.name());
        model.addAttribute("archivoFiltro", archivo);
        model.addAttribute("causasIncidencia", CausaIncidencia.values());
        model.addAttribute("paginaFiltro", pagina);
    }
}
