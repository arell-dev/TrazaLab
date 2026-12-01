package com.utp.trazalab.monitor;

import java.time.Instant;

public record EstadoMonitor(boolean instalado, String conectividad, String energia, Instant ultimaComunicacion, boolean mantenimientoActivo, String mantenimientoAutor, Instant mantenimientoDesde) {
    static final EstadoMonitor SIN_DATOS = new EstadoMonitor(false, "DESCONOCIDA", "DESCONOCIDA", null, false, null, null);
}
