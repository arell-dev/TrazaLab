package com.utp.trazalab.trazabilidad.dto;

import java.util.List;

public record EquipoMantenimientoDto(EquipoVerificacionDto equipo, List<FallaResumenDto> fallas, List<ComponenteResumenDto> componentes) {
}
