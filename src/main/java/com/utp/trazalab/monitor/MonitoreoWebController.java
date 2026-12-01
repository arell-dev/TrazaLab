package com.utp.trazalab.monitor;

import com.utp.trazalab.operacion.FiltroActividad;
import com.utp.trazalab.trazabilidad.repository.UbicacionRepository;
import com.utp.trazalab.trazabilidad.service.EquipoService;
import com.utp.trazalab.usuarios.security.IdentidadSesion;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
class MonitoreoWebController {
    private final EquipoService equipos;
    private final UbicacionRepository ubicaciones;
    private final MonitoreoService monitoreo;
    private final MonitoreoFlujoWeb flujo;
    private final String sedeActiva;

    MonitoreoWebController(EquipoService equipos, UbicacionRepository ubicaciones, MonitoreoService monitoreo, MonitoreoFlujoWeb flujo, @Value("${trazalab.sede-activa}") String sedeActiva) {
        this.equipos = equipos;
        this.ubicaciones = ubicaciones;
        this.monitoreo = monitoreo;
        this.flujo = flujo;
        this.sedeActiva = sedeActiva;
    }

    @GetMapping(value = FiltroActividad.FLUJO_MONITOR, produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    ResponseEntity<SseEmitter> cambios(@AuthenticationPrincipal IdentidadSesion identidad, @RequestParam(required = false) String codigoQr, @RequestParam(required = false) Integer ubicacionId) {
        if (identidad == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if ((codigoQr == null) == (ubicacionId == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        Integer computadoraId = null;
        if (codigoQr != null) {
            computadoraId = equipos.buscarPorQr(codigoQr).getId();
        } else {
            ubicaciones.findByIdAndSede_NombreIgnoreCase(ubicacionId, sedeActiva)
                    .filter(ubicacion -> "AULA".equals(ubicacion.getTipo()) && ubicacion.getEdificio() != null && ubicacion.getPiso() != null)
                    .orElseThrow(MonitoreoWebController::noEncontrado);
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore().noTransform()).body(flujo.iniciar(identidad, computadoraId, ubicacionId));
    }

    @GetMapping("/monitoreo/equipo/{codigoQr}/resumen")
    ResponseEntity<ResumenMonitor> resumen(@PathVariable String codigoQr) {
        EstadoMonitor estado = monitoreo.estado(equipos.buscarPorQr(codigoQr).getId());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new ResumenMonitor(estado.instalado(), estado.conectividad(), estado.energia(), estado.ultimaComunicacion(), estado.mantenimientoActivo()));
    }

    @GetMapping("/monitoreo/equipo/{codigoQr}/detalle")
    ResponseEntity<DetalleMonitor> detalle(@PathVariable String codigoQr) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(monitoreo.detalle(equipos.buscarPorQr(codigoQr).getId()));
    }

    private static ResponseStatusException noEncontrado() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    private record ResumenMonitor(boolean instalado, String conectividad, String energia, Instant ultimaComunicacion, boolean mantenimientoActivo) {
    }
}
