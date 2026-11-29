package com.utp.trazalab.trazabilidad.controller.api;

import com.utp.trazalab.trazabilidad.dto.FichaEquipoDto;
import com.utp.trazalab.trazabilidad.dto.EquipoSeleccionDto;
import com.utp.trazalab.trazabilidad.dto.EquipoVerificacionDto;
import com.utp.trazalab.trazabilidad.model.Computadora;
import com.utp.trazalab.trazabilidad.service.IncidenciaService;
import com.utp.trazalab.trazabilidad.service.EquipoService;
import com.utp.trazalab.trazabilidad.service.DisponibilidadService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping({"/api/computadoras", "/api/v1/computadoras"})
public class ComputadoraApiController {
    private final IncidenciaService servicio;
    private final EquipoService equipos;

    public ComputadoraApiController(IncidenciaService servicio, EquipoService equipos) {
        this.servicio = servicio;
        this.equipos = equipos;
    }

    @GetMapping("/historial")
    public FichaEquipoDto consultarHistorialReciente(@RequestParam String codigoQr) {
        return servicio.consultarHistorialRecienteComputadora(codigoQr);
    }

    @GetMapping("/verificacion")
    public EquipoVerificacionDto verificarEquipo(@RequestParam String codigoQr) {
        Computadora computadora = equipos.buscarPorQr(codigoQr);
        return new EquipoVerificacionDto(
                computadora.getId(),
                computadora.getCodigoQr(),
                computadora.getNumeroSerie(),
                computadora.getMarca(),
                computadora.getModelo(),
                DisponibilidadService.etiquetaUbicacion(computadora.getUbicacion()),
                computadora.getEstado().etiqueta());
    }

    @GetMapping("/buscar")
    public List<EquipoSeleccionDto> buscarEquipos(@RequestParam(defaultValue = "") String texto, @RequestParam(required = false) Integer ubicacionId) {
        return equipos.buscarParaSeleccion(texto, ubicacionId);
    }
}
