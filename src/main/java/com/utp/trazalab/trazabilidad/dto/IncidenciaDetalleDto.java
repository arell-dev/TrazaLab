package com.utp.trazalab.trazabilidad.dto;

import com.utp.trazalab.trazabilidad.model.CausaIncidencia;
import com.utp.trazalab.trazabilidad.model.ResultadoDiagnostico;
import java.time.Instant;
import java.util.List;

public record IncidenciaDetalleDto(
        Integer id, String codigoQr, String descripcion, String estado, String reportante, Instant fechaRegistro,
        String tipoFalla, Integer fallaUnicaId, Integer clasificacionId, String detalleClasificacionPersonalizada,
        CausaIncidencia causa, ResultadoDiagnostico resultadoDiagnostico, String evidenciaDiagnostico,
        String accionDiagnostico, String diagnosticadaPor, Instant fechaDiagnostico, boolean archivada,
        String motivoArchivo, String archivadaPor, Instant fechaArchivo, SugerenciaDiagnosticoDto sugerencia,
        List<FallaIncidenciaDto> fallas, List<MantenimientoResumenDto> mantenimientos) {
}
