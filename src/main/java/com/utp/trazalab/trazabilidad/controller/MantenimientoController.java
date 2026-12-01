package com.utp.trazalab.trazabilidad.controller;

import com.utp.trazalab.exception.EquipoNoEncontradoException;
import com.utp.trazalab.trazabilidad.controller.form.MantenimientoForm;
import com.utp.trazalab.trazabilidad.dto.IncidenciaDetalleDto;
import com.utp.trazalab.trazabilidad.dto.MantenimientoDetalleDto;
import com.utp.trazalab.trazabilidad.dto.MantenimientoResumenDto;
import com.utp.trazalab.trazabilidad.service.ConflictoCampoMantenimientoException;
import com.utp.trazalab.trazabilidad.service.DisponibilidadService;
import com.utp.trazalab.trazabilidad.service.IncidenciaService;
import com.utp.trazalab.trazabilidad.service.MantenimientoService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/mantenimientos")
public class MantenimientoController {
    private static final int TAMANO_PAGINA = 25;

    private final MantenimientoService mantenimientos;
    private final IncidenciaService incidencias;
    private final DisponibilidadService disponibilidad;

    public MantenimientoController(MantenimientoService mantenimientos, IncidenciaService incidencias, DisponibilidadService disponibilidad) {
        this.mantenimientos = mantenimientos;
        this.incidencias = incidencias;
        this.disponibilidad = disponibilidad;
    }

    @GetMapping
    public String listar(@RequestParam(defaultValue = "0") int pagina, @RequestParam(required = false) String equipo, @RequestParam(required = false) String tipo, Model model) {
        prepararListado(pagina, equipo, tipo, model);
        return "mantenimientos/listado";
    }

    @GetMapping("/resultados")
    public String resultados(@RequestParam(defaultValue = "0") int pagina, @RequestParam(required = false) String equipo, @RequestParam(required = false) String tipo, Model model) {
        prepararListado(pagina, equipo, tipo, model);
        return "mantenimientos/resultados :: resultados";
    }

    @GetMapping(params = "codigoQr")
    public String redirigirQrAntiguo(@RequestParam String codigoQr) {
        return "redirect:/mantenimientos/nuevo?codigoQr=" + org.springframework.web.util.UriUtils.encodeQueryParam(codigoQr, java.nio.charset.StandardCharsets.UTF_8);
    }

    @GetMapping("/nuevo")
    public String nuevo(@RequestParam(required = false) String codigoQr, @RequestParam(required = false) Integer incidenciaId, Model model) {
        MantenimientoForm formulario = new MantenimientoForm();
        formulario.setCodigoQr(codigoQr);
        if (incidenciaId != null) {
            IncidenciaDetalleDto incidencia = incidencias.consultarDetalle(incidenciaId);
            if (incidencia.archivada()) {
                return "redirect:/incidencias/" + incidenciaId;
            }

            formulario.setCodigoQr(incidencia.codigoQr());
            if (incidencia.fallaUnicaId() != null) {
                formulario.setTipo("correctivo");
                formulario.setFallaId(incidencia.fallaUnicaId());
            }
        }
        model.addAttribute("registroMantenimiento", formulario);
        model.addAttribute("incidenciaOrigenId", incidenciaId);
        prepararModelo(model);
        agregarOpcionesUbicacion(model);
        return "mantenimientos/nuevo";
    }

    @GetMapping("/{mantenimientoId}")
    public String detalle(@PathVariable Integer mantenimientoId, @RequestParam(defaultValue = "0") int pagina, @RequestParam(required = false) String equipo, @RequestParam(required = false) String tipo, Model model) {
        prepararFiltros(equipo, interpretarTipo(tipo), Math.max(pagina, 0), model);
        MantenimientoDetalleDto detalle = mantenimientos.consultarDetalle(mantenimientoId);
        model.addAttribute("mantenimiento", detalle);
        prepararModelo(model);
        return "mantenimientos/detalle";
    }

    @PostMapping
    public String registrar(@Valid @ModelAttribute("registroMantenimiento") MantenimientoForm formulario, BindingResult errores, @RequestParam(required = false) Integer incidenciaOrigenId, Model model, RedirectAttributes redireccion) {
        model.addAttribute("incidenciaOrigenId", incidenciaOrigenId);
        validarDependencias(formulario, errores);
        if (errores.hasErrors()) {
            return prepararFormularioConErrores(errores, model);
        }

        try {
            var registrado = mantenimientos.registrar(
                    formulario.getCodigoQr(),
                    formulario.getTipo(),
                    formulario.getFallaId(),
                    incidenciaOrigenId,
                    formulario.getDescripcion(),
                    formulario.getAccionComponente(),
                    formulario.getSerieComponenteActual(),
                    formulario.getNombreComponenteNuevo(),
                    formulario.getTipoComponenteNuevo(),
                    formulario.getSerieComponenteNuevo());
            redireccion.addFlashAttribute("mensajeExito", "Mantenimiento guardado.");
            return "redirect:/mantenimientos/" + registrado.id();
        } catch (EquipoNoEncontradoException error) {
            errores.rejectValue("codigoQr", "equipo.no-encontrado", error.getMessage());
        } catch (ConflictoCampoMantenimientoException error) {
            errores.rejectValue(error.getCampo(), "mantenimiento.conflicto", error.getMessage());
        } catch (IllegalArgumentException error) {
            errores.reject("mantenimiento.invalido", error.getMessage());
        }
        return prepararFormularioConErrores(errores, model);
    }

    private void validarDependencias(MantenimientoForm formulario, BindingResult errores) {
        if ("correctivo".equals(formulario.getTipo()) && formulario.getFallaId() == null && !errores.hasFieldErrors("fallaId")) {
            errores.rejectValue("fallaId", "mantenimiento.falla.requerida", "Selecciona la falla asociada al mantenimiento correctivo.");
        }

        String accion = formulario.getAccionComponente();
        if (accion == null) {
            return;
        }
        if (List.of("intervenido", "reemplazado", "retirado").contains(accion) && !StringUtils.hasText(formulario.getSerieComponenteActual())) {
            errores.rejectValue("serieComponenteActual", "mantenimiento.componente.requerido", "Selecciona el componente instalado.");
        }
        if (List.of("instalado", "reemplazado").contains(accion)) {
            if (!StringUtils.hasText(formulario.getNombreComponenteNuevo())) {
                errores.rejectValue("nombreComponenteNuevo", "mantenimiento.componente.nombre", "Ingresa el nombre del componente.");
            }
            if (!StringUtils.hasText(formulario.getTipoComponenteNuevo())) {
                errores.rejectValue("tipoComponenteNuevo", "mantenimiento.componente.tipo", "Ingresa el tipo de componente.");
            }
            if (!StringUtils.hasText(formulario.getSerieComponenteNuevo())) {
                errores.rejectValue("serieComponenteNuevo", "mantenimiento.componente.serie", "Ingresa la serie del componente nuevo.");
            }
        }
    }

    private String prepararFormularioConErrores(BindingResult errores, Model model) {
        int paso = 1;
        if (List.of("codigoQr", "tipo", "fallaId").stream().noneMatch(errores::hasFieldErrors)) {
            if (errores.hasFieldErrors("descripcion")) {
                paso = 2;
            } else if (errores.hasFieldErrors()) {
                paso = 3;
            }
        }
        model.addAttribute("pasoInicialMantenimiento", paso);
        prepararModelo(model);
        agregarOpcionesUbicacion(model);
        return "mantenimientos/nuevo";
    }

    private void prepararListado(int pagina, String equipo, String tipo, Model model) {
        int paginaActual = Math.max(pagina, 0);
        String tipoFiltro = interpretarTipo(tipo);
        Page<MantenimientoResumenDto> registros = mantenimientos.consultarPagina(
                equipo, tipoFiltro, PageRequest.of(paginaActual, TAMANO_PAGINA));
        if (paginaActual > 0 && paginaActual >= registros.getTotalPages()) {
            registros = mantenimientos.consultarPagina(equipo, tipoFiltro, PageRequest.of(0, TAMANO_PAGINA));
        }

        prepararFiltros(equipo, tipoFiltro, registros.getNumber(), model);
        prepararModelo(model);
        model.addAttribute("registros", registros);
    }

    private String interpretarTipo(String tipo) {
        return "preventivo".equals(tipo) || "correctivo".equals(tipo) ? tipo : "";
    }

    private void prepararFiltros(String equipo, String tipo, int pagina, Model model) {
        model.addAttribute("equipoFiltro", equipo == null ? "" : equipo.strip());
        model.addAttribute("tipoFiltro", tipo);
        model.addAttribute("paginaFiltro", pagina);
    }

    private void prepararModelo(Model model) {
        model.addAttribute("seccion", "mantenimientos");
        model.addAttribute("titulo", "Mantenimientos");
    }

    private void agregarOpcionesUbicacion(Model model) {
        if (model.getAttribute("incidenciaOrigenId") == null) {
            model.addAllAttributes(disponibilidad.consultarOpcionesUbicacion());
        }
    }
}
