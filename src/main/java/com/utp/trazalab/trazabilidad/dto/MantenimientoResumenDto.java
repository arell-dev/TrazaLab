package com.utp.trazalab.trazabilidad.dto;

import com.utp.trazalab.trazabilidad.model.Mantenimiento;
import java.time.LocalDateTime;

public record MantenimientoResumenDto(Integer id, String codigoQr, String reportante, String tipo, String descripcion, LocalDateTime fecha) {
    public static MantenimientoResumenDto desde(Mantenimiento mantenimiento) {
        return new MantenimientoResumenDto(
                mantenimiento.getId(),
                mantenimiento.getComputadora().getCodigoQr(),
                mantenimiento.getUsuario().getNombres() + " " + mantenimiento.getUsuario().getApellidos(),
                mantenimiento.getTipo(),
                mantenimiento.getDescripcion(),
                mantenimiento.getFecha());
    }
}
