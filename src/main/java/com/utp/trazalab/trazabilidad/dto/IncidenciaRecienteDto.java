package com.utp.trazalab.trazabilidad.dto;

import com.utp.trazalab.trazabilidad.model.CausaIncidencia;
import java.time.Instant;

public record IncidenciaRecienteDto(Integer id, String descripcion, Instant fechaRegistro, String estado, CausaIncidencia causa, boolean archivada) {
}
