package com.utp.trazalab.trazabilidad.controller.api;

import com.utp.trazalab.trazabilidad.dto.EquipoMantenimientoDto;
import com.utp.trazalab.trazabilidad.service.MantenimientoService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping({"/api/mantenimientos", "/api/v1/mantenimientos"})
public class MantenimientoApiController {
    private final MantenimientoService mantenimientos;

    public MantenimientoApiController(MantenimientoService mantenimientos) {
        this.mantenimientos = mantenimientos;
    }

    @GetMapping("/equipo")
    public EquipoMantenimientoDto consultarEquipo(@RequestParam String codigoQr, @RequestParam(required = false) Integer fallaId, @RequestParam(required = false) Integer incidenciaId) {
        return mantenimientos.consultarDatosEquipo(codigoQr, fallaId, incidenciaId);
    }
}
