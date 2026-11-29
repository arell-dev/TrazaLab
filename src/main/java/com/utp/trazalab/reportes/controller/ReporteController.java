package com.utp.trazalab.reportes.controller;

import com.utp.trazalab.reportes.dto.ReportePaginaDto;
import com.utp.trazalab.reportes.dto.ResumenReporteDto;
import com.utp.trazalab.reportes.dto.FallaRecurrenteDto;
import com.utp.trazalab.reportes.export.FormatoExportacion;
import com.utp.trazalab.reportes.export.ExcelExporter;
import com.utp.trazalab.trazabilidad.service.IncidenciaService;
import com.utp.trazalab.reportes.service.ReporteService;
import com.utp.trazalab.trazabilidad.dto.TipoFallaResumenDto;
import com.utp.trazalab.trazabilidad.service.DisponibilidadService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@RequestMapping("/reportes")
public class ReporteController {
    private final ReporteService reportes;
    private final ExcelExporter exportadorExcel;
    private final IncidenciaService incidencias;
    private final DisponibilidadService disponibilidad;
    private final Clock reloj;

    public ReporteController(ReporteService reportes, ExcelExporter exportadorExcel, IncidenciaService incidencias, DisponibilidadService disponibilidad, Clock reloj) {
        this.reportes = reportes;
        this.exportadorExcel = exportadorExcel;
        this.incidencias = incidencias;
        this.disponibilidad = disponibilidad;
        this.reloj = reloj;
    }

    @GetMapping
    public String listar(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta, @RequestParam(required = false) String codigoQr, @RequestParam(required = false) Integer categoriaFallaId, @RequestParam(required = false) Integer tipoFallaId, @RequestParam(defaultValue = "0") int pagina, Model model) {
        model.addAttribute("seccion", "reportes");
        model.addAttribute("titulo", "Reportes y trazabilidad");
        Map<String, List<TipoFallaResumenDto>> tiposPorCategoria = incidencias.consultarTiposFallaAgrupados();
        List<CategoriaFallaFiltro> categoriasFalla = tiposPorCategoria.entrySet().stream()
                .map(entrada -> new CategoriaFallaFiltro(entrada.getValue().getFirst().categoriaId(), entrada.getKey()))
                .toList();
        model.addAttribute("categoriasFalla", categoriasFalla);
        model.addAllAttributes(disponibilidad.consultarOpcionesUbicacion());
        cargarResultados(desde, hasta, codigoQr, categoriaFallaId, tipoFallaId, pagina, model);
        return "reportes/listado";
    }

    @GetMapping("/resultados")
    public String resultados(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta, @RequestParam(required = false) String codigoQr, @RequestParam(required = false) Integer categoriaFallaId, @RequestParam(required = false) Integer tipoFallaId, @RequestParam(defaultValue = "0") int pagina, Model model) {
        cargarResultados(desde, hasta, codigoQr, categoriaFallaId, tipoFallaId, pagina, model);
        return "reportes/resultados :: resultados";
    }

    private void cargarResultados(LocalDate desde, LocalDate hasta, String codigoQr, Integer categoriaFallaId, Integer tipoFallaId, int pagina, Model model) {
        LocalDate hoy = LocalDate.now(reloj);
        LocalDate fechaDesde = desde == null ? hoy.minusDays(29) : desde;
        LocalDate fechaHasta = hasta == null ? hoy : hasta;
        model.addAttribute("hoy", hoy);
        model.addAttribute("desde", fechaDesde);
        model.addAttribute("hasta", fechaHasta);
        model.addAttribute("codigoQr", codigoQr);
        model.addAttribute("categoriaFallaId", categoriaFallaId);
        ReportePaginaDto resultado = new ReportePaginaDto(Page.empty(), new ResumenReporteDto(0, 0, 0, List.of()));
        try {
            var vista = reportes.consultarVista(fechaDesde, fechaHasta, codigoQr, categoriaFallaId, tipoFallaId, pagina, puedeConsultarMantenimientos(model));
            resultado = vista.recurrencias();
            model.addAttribute("informe", vista.informe());
        } catch (IllegalArgumentException error) {
            model.addAttribute("errorReporte", error.getMessage());
        }
        model.addAttribute("paginaRecurrencias", resultado.recurrencias());
        model.addAttribute("recurrencias", resultado.recurrencias().getContent());
        model.addAttribute("cantidadPatrones", resultado.resumen().cantidadPatrones());
        model.addAttribute("equiposAfectados", resultado.resumen().equiposAfectados());
        model.addAttribute("cantidadEventos", resultado.resumen().cantidadEventos());
        model.addAttribute("distribucionCategorias", resultado.resumen().distribucionCategorias());
    }

    @GetMapping("/exportar/{formato}")
    public ResponseEntity<byte[]> exportar(@PathVariable String formato, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta, @RequestParam(required = false) String codigoQr, @RequestParam(required = false) Integer categoriaFallaId, @RequestParam(required = false) Integer tipoFallaId, Model model) {
        FormatoExportacion formatoExportacion;
        try {
            formatoExportacion = FormatoExportacion.valueOf(formato.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException error) {
            return ResponseEntity.badRequest().build();
        }
        byte[] contenido;
        try {
            if (formatoExportacion == FormatoExportacion.PDF) {
                var informe = reportes.consultarPdf(desde, hasta, codigoQr, categoriaFallaId, tipoFallaId, puedeConsultarMantenimientos(model));
                contenido = reportes.exportarPdf(informe, desde, hasta, codigoQr, etiquetaFiltroFalla(categoriaFallaId, tipoFallaId));
            } else {
                List<FallaRecurrenteDto> recurrencias = reportes.consultarRecurrencias(desde, hasta, codigoQr, categoriaFallaId, tipoFallaId);
                contenido = formatoExportacion == FormatoExportacion.CSV
                        ? reportes.exportarCsv(recurrencias, desde, hasta)
                        : exportadorExcel.exportar(recurrencias, desde, hasta);
            }
        } catch (IllegalArgumentException error) {
            return ResponseEntity.badRequest().build();
        }
        MediaType tipoContenido = switch (formatoExportacion) {
            case CSV -> new MediaType("text", "csv", StandardCharsets.UTF_8);
            case EXCEL -> MediaType.parseMediaType(
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            case PDF -> MediaType.APPLICATION_PDF;
        };
        String nombreBase = (formatoExportacion == FormatoExportacion.PDF ? "trazalab-informe-tecnico-" : "trazalab-fallas-recurrentes-")
                + desde + "-" + hasta;
        ContentDisposition disposicion = ContentDisposition.attachment()
                .filename(nombreBase + "." + formatoExportacion.extension(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(tipoContenido)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposicion.toString())
                .body(contenido);
    }

    private boolean puedeConsultarMantenimientos(Model model) {
        return Boolean.TRUE.equals(model.getAttribute("puedeConsultarMantenimientos"));
    }

    private String etiquetaFiltroFalla(Integer categoriaFallaId, Integer tipoFallaId) {
        if (categoriaFallaId == null && tipoFallaId == null) {
            return null;
        }
        List<TipoFallaResumenDto> tipos = incidencias.consultarTiposFalla();
        if (tipoFallaId != null) {
            return tipos.stream()
                    .filter(tipo -> tipoFallaId.equals(tipo.id()))
                    .map(tipo -> tipo.categoria() + " / " + tipo.nombre())
                    .findFirst().orElse("Tipo de falla " + tipoFallaId);
        }
        return tipos.stream()
                .filter(tipo -> categoriaFallaId.equals(tipo.categoriaId()))
                .map(TipoFallaResumenDto::categoria)
                .findFirst().map(categoria -> "Categoría general: " + categoria)
                .orElse("Categoría de falla " + categoriaFallaId);
    }

    public record CategoriaFallaFiltro(Integer id, String nombre) {
    }
}
