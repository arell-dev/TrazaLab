package com.utp.trazalab.trazabilidad.controller;

import com.utp.trazalab.trazabilidad.dto.EquipoSeleccionDto;
import com.utp.trazalab.trazabilidad.model.Computadora;
import com.utp.trazalab.trazabilidad.service.DisponibilidadService;
import com.utp.trazalab.trazabilidad.service.EquipoService;
import com.utp.trazalab.trazabilidad.service.HistorialService;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriUtils;

@Controller
public class EquipoController {
    private final EquipoService equipos;
    private final HistorialService historialTecnico;
    private final DisponibilidadService disponibilidad;

    public EquipoController(EquipoService equipos, HistorialService historialTecnico, DisponibilidadService disponibilidad) {
        this.equipos = equipos;
        this.historialTecnico = historialTecnico;
        this.disponibilidad = disponibilidad;
    }

    @GetMapping("/equipos/escaneo")
    public String escaneo(Model model) {
        cargarOpcionesUbicacion(model);
        return "equipos/escaneo";
    }

    @GetMapping("/equipos/buscar")
    public String buscarEquipo(@RequestParam(required = false) String codigoQr, @RequestParam(required = false) String texto, Model model) {
        if (codigoQr != null && !codigoQr.isBlank()) {
            try {
                return abrirFicha(equipos.buscarPorQr(codigoQr).getCodigoQr());
            } catch (ResponseStatusException error) {
                if (!error.getStatusCode().equals(HttpStatus.NOT_FOUND)) {
                    throw error;
                }
                model.addAttribute("textoBusqueda", codigoQr.strip());
                model.addAttribute("errorBusqueda", "No se encontró un equipo con ese código QR en la sede activa.");
                cargarOpcionesUbicacion(model);
                return "equipos/escaneo";
            }
        }
        if (texto == null) {
            return "redirect:/equipos/escaneo";
        }

        String consulta = texto.strip();
        model.addAttribute("textoBusqueda", consulta);
        if (consulta.length() < 2 || consulta.length() > 100) {
            model.addAttribute("errorBusqueda", "Escribe entre 2 y 100 caracteres para buscar un equipo.");
            cargarOpcionesUbicacion(model);
            return "equipos/escaneo";
        }

        List<EquipoSeleccionDto> coincidencias = equipos.buscarParaSeleccion(consulta);
        if (!coincidencias.isEmpty() && coincidencias.getFirst().codigoQr().equalsIgnoreCase(consulta)) {
            return abrirFicha(coincidencias.getFirst().codigoQr());
        }
        model.addAttribute("coincidencias", coincidencias);
        cargarOpcionesUbicacion(model);
        return "equipos/escaneo";
    }

    @GetMapping("/equipos/{codigoQr}")
    public String fichaEquipo(@PathVariable String codigoQr, @RequestParam(defaultValue = "0") int paginaHistorial, Model model) {
        Computadora computadora = equipos.buscarPorQr(codigoQr);

        model.addAttribute("computadora", computadora);
        model.addAttribute("etiquetaUbicacion", DisponibilidadService.etiquetaUbicacion(computadora.getUbicacion()));
        model.addAttribute("historialTecnico", historialTecnico.consultar(computadora, paginaHistorial, 10));

        return "equipos/ficha";
    }

    private String abrirFicha(String codigoQr) {
        return "redirect:/equipos/" + UriUtils.encodePathSegment(codigoQr, StandardCharsets.UTF_8);
    }

    private void cargarOpcionesUbicacion(Model model) {
        model.addAllAttributes(disponibilidad.consultarOpcionesUbicacion());
    }
}
