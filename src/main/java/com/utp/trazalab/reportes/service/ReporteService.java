package com.utp.trazalab.reportes.service;

import com.utp.trazalab.reportes.dto.FallaRecurrenteDto;
import com.utp.trazalab.reportes.dto.InformeTecnicoDto;
import com.utp.trazalab.reportes.dto.InformeTecnicoDto.EquipoPrioritario;
import com.utp.trazalab.reportes.dto.InformeTecnicoDto.Preventivo;
import com.utp.trazalab.reportes.dto.ReportePaginaDto;
import com.utp.trazalab.reportes.dto.ResumenReporteDto;
import com.utp.trazalab.reportes.export.CsvExporter;
import com.utp.trazalab.reportes.export.PdfExporter;
import com.utp.trazalab.reportes.repository.InformeTecnicoRepository;
import com.utp.trazalab.reportes.repository.InformeTecnicoRepository.FallasCategoria;
import com.utp.trazalab.reportes.repository.ReporteRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReporteService {
    private static final int MAXIMO_DIAS_FILTRO = 30;
    private static final int LIMITE_VISTA = 3;

    private final ReporteRepository reportes;
    private final InformeTecnicoRepository informes;
    private final CsvExporter csvExporter;
    private final PdfExporter pdfExporter;
    private final Clock reloj;

    public ReporteService(ReporteRepository reportes, InformeTecnicoRepository informes, CsvExporter csvExporter, PdfExporter pdfExporter, Clock reloj) {
        this.reportes = reportes;
        this.informes = informes;
        this.csvExporter = csvExporter;
        this.pdfExporter = pdfExporter;
        this.reloj = reloj;
    }

    @Transactional(readOnly = true)
    public List<FallaRecurrenteDto> consultarRecurrencias(LocalDate desde, LocalDate hasta, String codigoQr, Integer tipoFallaId) {
        return consultarRecurrencias(desde, hasta, codigoQr, null, tipoFallaId);
    }

    @Transactional(readOnly = true)
    public List<FallaRecurrenteDto> consultarRecurrencias(LocalDate desde, LocalDate hasta, String codigoQr, Integer categoriaFallaId, Integer tipoFallaId) {
        validarRango(desde, hasta);
        return reportes.consultarRecurrencias(desde, hasta, codigoQr, categoriaFallaId, tipoFallaId);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ReportePaginaDto consultarPagina(LocalDate desde, LocalDate hasta, String codigoQr, Integer tipoFallaId, int pagina) {
        return consultarPagina(desde, hasta, codigoQr, null, tipoFallaId, pagina);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ReportePaginaDto consultarPagina(LocalDate desde, LocalDate hasta, String codigoQr, Integer categoriaFallaId, Integer tipoFallaId, int pagina) {
        validarRango(desde, hasta);
        return paginarRecurrencias(desde, hasta, codigoQr, categoriaFallaId, tipoFallaId, pagina);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public VistaInforme consultarVista(LocalDate desde, LocalDate hasta, String codigoQr, Integer tipoFallaId, int pagina, boolean detalleMantenimientos) {
        return consultarVista(desde, hasta, codigoQr, null, tipoFallaId, pagina, detalleMantenimientos);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public VistaInforme consultarVista(LocalDate desde, LocalDate hasta, String codigoQr, Integer categoriaFallaId, Integer tipoFallaId, int pagina, boolean detalleMantenimientos) {
        validarRango(desde, hasta);
        ReportePaginaDto resultado = paginarRecurrencias(desde, hasta, codigoQr, categoriaFallaId, tipoFallaId, pagina);
        var recurrencias = resultado.recurrencias();
        var primeras = recurrencias.isFirst() ? recurrencias.getContent()
                : reportes.consultarPagina(desde, hasta, codigoQr, categoriaFallaId, tipoFallaId, 0, 1);
        InformeTecnicoDto informe = construirInforme(desde, hasta, codigoQr, categoriaFallaId, tipoFallaId, LIMITE_VISTA, detalleMantenimientos, primeras);
        return new VistaInforme(resultado, informe);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public InformePdf consultarPdf(LocalDate desde, LocalDate hasta, String codigoQr, Integer tipoFallaId, boolean detalleMantenimientos) {
        return consultarPdf(desde, hasta, codigoQr, null, tipoFallaId, detalleMantenimientos);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public InformePdf consultarPdf(LocalDate desde, LocalDate hasta, String codigoQr, Integer categoriaFallaId, Integer tipoFallaId, boolean detalleMantenimientos) {
        validarRango(desde, hasta);
        var recurrencias = reportes.consultarRecurrencias(desde, hasta, codigoQr, categoriaFallaId, tipoFallaId);
        InformeTecnicoDto informe = construirInforme(desde, hasta, codigoQr, categoriaFallaId, tipoFallaId, null, detalleMantenimientos, recurrencias);
        return new InformePdf(informe, recurrencias);
    }

    private ReportePaginaDto paginarRecurrencias(LocalDate desde, LocalDate hasta, String codigoQr, Integer categoriaFallaId, Integer tipoFallaId, int pagina) {
        int tamano = 20;
        ResumenReporteDto resumen = reportes.consultarResumen(desde, hasta, codigoQr, categoriaFallaId, tipoFallaId);
        long ultimaPagina = resumen.cantidadPatrones() == 0 ? 0 : (resumen.cantidadPatrones() - 1) / tamano;
        int paginaActual = (int) Math.min(Math.max(0L, pagina), ultimaPagina);
        var contenido = reportes.consultarPagina(desde, hasta, codigoQr, categoriaFallaId, tipoFallaId, paginaActual, tamano);
        return new ReportePaginaDto(new PageImpl<>(contenido, PageRequest.of(paginaActual, tamano), resumen.cantidadPatrones()), resumen);
    }

    private InformeTecnicoDto construirInforme(LocalDate desde, LocalDate hasta, String codigoQr, Integer categoriaFallaId, Integer tipoFallaId, Integer limite, boolean detalleMantenimientos, List<FallaRecurrenteDto> recurrencias) {
        var estados = informes.incidenciasPorEstado(desde, hasta, codigoQr);
        var categorias = informes.fallasPorCategoria(desde, hasta, codigoQr, categoriaFallaId, tipoFallaId);
        long sinCorrectivo = categorias.stream().mapToLong(FallasCategoria::sinCorrectivo).sum();
        var preventivos = informes.preventivos(hasta, codigoQr);
        var equiposPrioritarios = informes.equiposPrioritarios(desde, hasta, codigoQr, LIMITE_VISTA);
        return new InformeTecnicoDto(estados, informes.causas(desde, hasta, codigoQr),
                categorias.stream().map(FallasCategoria::barra).toList(), informes.mantenimientosPorTipo(desde, hasta, codigoQr),
                informes.incidencias(desde, hasta, codigoQr, limite),
                detalleMantenimientos ? informes.mantenimientos(desde, hasta, codigoQr, limite) : List.of(),
                sinCorrectivo, sinCorrectivo > 0 ? informes.fallasSinCorrectivo(desde, hasta, codigoQr, categoriaFallaId, tipoFallaId, limite) : List.of(),
                preventivos, equiposPrioritarios, recomendar(equiposPrioritarios, recurrencias, sinCorrectivo, preventivos), detalleMantenimientos);
    }

    private List<String> recomendar(List<EquipoPrioritario> equiposPrioritarios, List<FallaRecurrenteDto> recurrencias, long sinCorrectivo, List<Preventivo> preventivos) {
        List<String> recomendaciones = new ArrayList<>();
        if (!recurrencias.isEmpty()) {
            FallaRecurrenteDto principal = recurrencias.getFirst();
            recomendaciones.add("Prioriza la revisión de %s en %s. Se confirmó %d veces en el periodo."
                    .formatted(principal.tipoFalla(), principal.codigoQr(), principal.frecuencia()));
        }
        if (sinCorrectivo > 0) {
            recomendaciones.add("Verifica si las fallas confirmadas sin correctivo vinculado requieren intervención. Total: %d."
                    .formatted(sinCorrectivo));
        }
        if (!equiposPrioritarios.isEmpty() && equiposPrioritarios.getFirst().pendientes() > 0) {
            var equipo = equiposPrioritarios.getFirst();
            recomendaciones.add("Revisa la cola de %s (%s), con %d de %d incidencias del periodo aún abiertas."
                    .formatted(equipo.codigoQr(), equipo.aula(), equipo.pendientes(), equipo.incidencias()));
        }
        if (!preventivos.isEmpty()) {
            Preventivo primero = preventivos.getFirst();
            recomendaciones.add(primero.dias() == null
                    ? "Revisa el historial preventivo de %s. No hay un preventivo registrado al cierre.".formatted(primero.codigoQr())
                    : "Revisa la prioridad preventiva de %s. Su último preventivo fue hace %d días al cierre."
                            .formatted(primero.codigoQr(), primero.dias()));
        }
        return List.copyOf(recomendaciones);
    }

    public byte[] exportarCsv(List<FallaRecurrenteDto> recurrencias, LocalDate desde, LocalDate hasta) {
        return csvExporter.exportar(recurrencias, desde, hasta);
    }

    public byte[] exportarPdf(List<FallaRecurrenteDto> recurrencias, LocalDate desde, LocalDate hasta) {
        return pdfExporter.exportar(recurrencias, desde, hasta);
    }

    public byte[] exportarPdf(InformePdf resultado, LocalDate desde, LocalDate hasta, String codigoQr, String tipoFalla) {
        return pdfExporter.exportarInforme(resultado.informe(), resultado.recurrencias(), desde, hasta, codigoQr, tipoFalla);
    }

    private void validarRango(LocalDate desde, LocalDate hasta) {
        if (desde == null || hasta == null || desde.isAfter(hasta)) {
            throw new IllegalArgumentException("Selecciona un periodo válido para el reporte.");
        }
        if (desde.isBefore(hasta.minusDays(MAXIMO_DIAS_FILTRO - 1L))) {
            throw new IllegalArgumentException("El reporte admite periodos de hasta 30 días.");
        }
        if (hasta.isAfter(LocalDate.now(reloj))) {
            throw new IllegalArgumentException("La fecha final no puede ser futura.");
        }
    }

    public record VistaInforme(ReportePaginaDto recurrencias, InformeTecnicoDto informe) {
    }

    public record InformePdf(InformeTecnicoDto informe, List<FallaRecurrenteDto> recurrencias) {
    }
}
