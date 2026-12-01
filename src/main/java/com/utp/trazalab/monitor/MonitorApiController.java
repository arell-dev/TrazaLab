package com.utp.trazalab.monitor;

import com.utp.trazalab.usuarios.security.MonitorCredenciales;
import com.utp.trazalab.usuarios.security.MonitorCredenciales.SesionEmitida;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/monitor")
@ConditionalOnWebApplication
class MonitorApiController {
    private final MonitorCredenciales credenciales;
    private final MonitoreoService monitoreo;

    MonitorApiController(MonitorCredenciales credenciales, MonitoreoService monitoreo) {
        this.credenciales = credenciales;
        this.monitoreo = monitoreo;
    }

    @PostMapping("/instalacion")
    InstalacionRespuesta instalar(@Valid @RequestBody Codigo entrada, HttpServletRequest solicitud) {
        if (!credenciales.admiteInstalacion(solicitud.getRemoteAddr())) {
            throw limite();
        }
        var instalacion = credenciales.instalar(entrada.codigo(), entrada.numeroSerie(), entrada.marca(), entrada.modelo()).orElseThrow(this::invalido);
        return new InstalacionRespuesta(instalacion.token(), instalacion.instalacionId(), monitoreo.identidad(instalacion.computadoraId()));
    }

    @GetMapping("/identidad")
    MonitoreoService.EquipoMonitor identidad(@AuthenticationPrincipal MonitorPrincipal principal) {
        return monitoreo.identidad(principal.computadoraId());
    }

    @GetMapping("/sesion/identidad")
    MonitoreoService.EquipoMonitor identidadOperador(@AuthenticationPrincipal MonitorPrincipal operador) {
        return monitoreo.identidad(operador.computadoraId());
    }

    @PostMapping("/senal")
    MonitoreoService.EquipoMonitor senal(@AuthenticationPrincipal MonitorPrincipal instalacion) {
        return monitoreo.senal(instalacion);
    }

    @PostMapping("/eventos")
    EventosRespuesta eventos(@AuthenticationPrincipal MonitorPrincipal instalacion, @Valid @RequestBody MonitoreoService.Lote lote) {
        return new EventosRespuesta(monitoreo.registrarEventos(instalacion, lote));
    }

    @PostMapping("/sesion")
    SesionEmitida iniciar(@AuthenticationPrincipal MonitorPrincipal instalacion, @Valid @RequestBody Inicio inicio) {
        if (!credenciales.admiteSesion(inicio.correo(), instalacion.instalacionId())) {
            throw limite();
        }
        return credenciales.abrir(instalacion, inicio.correo(), inicio.codigo()).orElseThrow(this::invalido);
    }

    @PostMapping("/sesion/renovar")
    SesionEmitida renovar(@AuthenticationPrincipal MonitorPrincipal instalacion, @Valid @RequestBody Renovacion entrada) {
        return credenciales.renovar(instalacion, entrada.renovacion()).orElseThrow(this::invalido);
    }

    @PostMapping("/sesion/cerrar")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cerrar(@AuthenticationPrincipal MonitorPrincipal instalacion, @Valid @RequestBody Cierre entrada) {
        if ((entrada.revocacion() == null) == (entrada.renovacion() == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Indica una credencial de cierre.");
        }
        if (entrada.revocacion() != null) {
            credenciales.cerrarConRevocacion(instalacion, entrada.revocacion());
        } else {
            credenciales.cerrar(instalacion, entrada.renovacion());
        }
    }

    @PostMapping("/conexion")
    MonitoreoService.EquipoMonitor conexion(@AuthenticationPrincipal MonitorPrincipal operador) {
        return monitoreo.identidad(operador.computadoraId());
    }

    @PutMapping("/mantenimiento")
    MonitoreoService.EquipoMonitor mantenimiento(@AuthenticationPrincipal MonitorPrincipal operador, @Valid @RequestBody Modo modo) {
        return monitoreo.mantenimiento(operador, modo.activo());
    }

    private ResponseStatusException invalido() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Credencial inválida o vencida.");
    }

    private ResponseStatusException limite() {
        return new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Demasiados intentos. Vuelve a intentarlo más tarde.");
    }

    record Codigo(@NotBlank @Size(max = 100) String codigo, @Size(max = 80) String numeroSerie, @Size(max = 60) String marca, @Size(max = 80) String modelo) {
    }

    record Inicio(@NotBlank @Email @Size(max = 150) String correo, @NotBlank @Size(max = 100) String codigo) {
    }

    record Renovacion(@NotBlank @Size(max = 100) String renovacion) {
    }

    record Cierre(@Size(min = 1, max = 100) String revocacion, @Size(min = 1, max = 100) String renovacion) {
    }

    record Modo(@NotNull Boolean activo) {
    }

    record InstalacionRespuesta(String token, UUID instalacionId, MonitoreoService.EquipoMonitor equipo) {
    }

    record EventosRespuesta(List<UUID> confirmados) {
    }
}
