package com.utp.trazalab.trazabilidad.dto;

import com.utp.trazalab.trazabilidad.model.CausaIncidencia;
import java.time.LocalDateTime;

public record EventoHistorialDto(Long id, String tipo, String titulo, String descripcion, String estado, LocalDateTime fecha, CausaIncidencia causa, boolean archivada, String tipoMantenimiento, Long incidenciaId) {
}
