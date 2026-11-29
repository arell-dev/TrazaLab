package com.utp.trazalab.trazabilidad.dto;

import com.utp.trazalab.trazabilidad.model.EstadoVerificacionFalla;
import java.time.LocalDateTime;
import java.util.List;

public record MantenimientoDetalleDto(Integer id, String codigoQr, String tipo, String descripcion, String reportante, LocalDateTime fecha, Integer fallaId, String tipoFalla, List<ComponenteMantenimientoDto> componentes, Integer incidenciaId, EstadoVerificacionFalla estadoVerificacionFalla) {
}
