package com.utp.trazalab.trazabilidad.dto;

import com.utp.trazalab.trazabilidad.model.CausaIncidencia;
import com.utp.trazalab.trazabilidad.model.ResultadoDiagnostico;
import java.time.Instant;

public record IncidenciaRegistradaDto(Integer id, Integer usuarioId, String reportante, String codigoQr, String descripcion, Instant fechaRegistro, String estado, CausaIncidencia causa, ResultadoDiagnostico resultadoDiagnostico, boolean archivada) {
}
