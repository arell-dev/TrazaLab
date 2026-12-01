package com.utp.trazalab.monitor;

import com.utp.trazalab.operacion.ControlActividad;
import com.utp.trazalab.usuarios.security.IdentidadSesion;
import com.utp.trazalab.usuarios.security.Permiso;
import com.utp.trazalab.usuarios.security.SesionesAutenticadas;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Duration;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Service
class MonitoreoFlujoWeb {
    private static final int MAXIMO_FLUJOS = 128;
    private static final int MAXIMO_POR_CUENTA = 6;
    private static final Duration INTERVALO_SESION = Duration.ofSeconds(10);

    private final ControlActividad actividad;
    private final SesionesAutenticadas sesiones;
    private final Set<Suscripcion> suscripciones = Collections.newSetFromMap(new IdentityHashMap<>());
    private final ThreadPoolExecutor envios = new ThreadPoolExecutor(4, 4, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(MAXIMO_FLUJOS * 3), Thread.ofPlatform().daemon().name("monitor-sse-", 0).factory());
    private long ultimaRevision = System.nanoTime();

    MonitoreoFlujoWeb(ObjectProvider<ControlActividad> actividad, SesionesAutenticadas sesiones) {
        this.actividad = actividad.getIfAvailable();
        this.sesiones = sesiones;
        envios.allowCoreThreadTimeOut(true);
    }

    SseEmitter iniciar(IdentidadSesion identidad, Integer computadoraId, Integer ubicacionId) {
        SseEmitter emisor = new SseEmitter(Duration.ofMinutes(15).toMillis());
        Suscripcion suscripcion = new Suscripcion(identidad, computadoraId, ubicacionId, emisor, new AtomicBoolean(), new AtomicBoolean(), new ConcurrentHashMap<>());
        synchronized (suscripciones) {
            if (drenando() || suscripciones.size() >= MAXIMO_FLUJOS) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
            }
            long cuenta = suscripciones.stream().filter(actual -> actual.identidad().usuarioId() == identidad.usuarioId()).count();
            if (cuenta >= MAXIMO_POR_CUENTA) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
            }
            suscripciones.add(suscripcion);
        }
        emisor.onCompletion(() -> quitar(suscripcion));
        emisor.onTimeout(() -> cerrar(suscripcion));
        emisor.onError(error -> quitar(suscripcion));
        programar(suscripcion, () -> enviar(suscripcion, SseEmitter.event().name("sincronizar").data("{}")));
        return emisor;
    }

    @TransactionalEventListener(fallbackExecution = true)
    void publicar(MonitoreoCambio cambio) {
        for (Suscripcion suscripcion : activas()) {
            if (suscripcion.observa(cambio.computadoraId(), cambio.ubicacionId())) {
                suscripcion.cambio().set(true);
                notificar(suscripcion);
            }
        }
    }

    @TransactionalEventListener(fallbackExecution = true)
    void publicar(MonitoreoSenal senal) {
        for (Suscripcion suscripcion : activas()) {
            if (suscripcion.observa(senal.computadoraId(), senal.ubicacionId())) {
                suscripcion.senales().merge(senal.computadoraId(), senal, (anterior, nueva) ->
                        anterior.ultimaComunicacion().isAfter(nueva.ultimaComunicacion()) ? anterior : nueva);
                notificar(suscripcion);
            }
        }
    }

    private void notificar(Suscripcion suscripcion) {
        if (suscripcion.pendiente().compareAndSet(false, true)) {
            programar(suscripcion, () -> {
                if (suscripcion.cambio().getAndSet(false)) {
                    enviar(suscripcion, SseEmitter.event().name("cambio").data("{}"));
                }
                List<MonitoreoSenal> senales = List.copyOf(suscripcion.senales().values());
                if (!senales.isEmpty()) {
                    senales.forEach(senal -> suscripcion.senales().remove(senal.computadoraId(), senal));
                    enviar(suscripcion, SseEmitter.event().name("senal").data(senales, MediaType.APPLICATION_JSON));
                }
                suscripcion.pendiente().set(false);
                if (suscripcion.cambio().get() || !suscripcion.senales().isEmpty()) {
                    notificar(suscripcion);
                }
            });
        }
    }

    @Scheduled(fixedDelay = 250)
    void mantener() {
        if (drenando()) {
            activas().forEach(this::cerrar);
            return;
        }
        long ahora = System.nanoTime();
        if (ahora - ultimaRevision < INTERVALO_SESION.toNanos()) {
            return;
        }
        ultimaRevision = ahora;
        for (Suscripcion suscripcion : activas()) {
            programar(suscripcion, () -> {
                if (sesiones.conservaPermiso(suscripcion.identidad(), Permiso.CONSULTAR_EQUIPO)) {
                    enviar(suscripcion, SseEmitter.event().comment("latido"));
                } else {
                    cerrar(suscripcion);
                }
            });
        }
    }

    private void programar(Suscripcion suscripcion, Runnable operacion) {
        try {
            envios.execute(() -> {
                if (drenando()) {
                    cerrar(suscripcion);
                    return;
                }
                try {
                    operacion.run();
                } catch (RuntimeException excepcion) {
                    cerrar(suscripcion);
                }
            });
        } catch (RejectedExecutionException saturado) {
            cerrar(suscripcion);
        }
    }

    private void enviar(Suscripcion suscripcion, SseEmitter.SseEventBuilder evento) {
        try {
            suscripcion.emisor().send(evento);
        } catch (IOException | IllegalStateException excepcion) {
            quitar(suscripcion);
        }
    }

    private List<Suscripcion> activas() {
        synchronized (suscripciones) {
            return List.copyOf(suscripciones);
        }
    }

    private void quitar(Suscripcion suscripcion) {
        synchronized (suscripciones) {
            suscripciones.remove(suscripcion);
        }
    }

    private void cerrar(Suscripcion suscripcion) {
        quitar(suscripcion);
        suscripcion.emisor().complete();
    }

    private boolean drenando() {
        return actividad != null && actividad.drenajeVigente();
    }

    @PreDestroy
    void detener() {
        activas().forEach(this::cerrar);
        envios.shutdownNow();
    }

    private record Suscripcion(IdentidadSesion identidad, Integer computadoraId, Integer ubicacionId, SseEmitter emisor, AtomicBoolean pendiente, AtomicBoolean cambio, ConcurrentHashMap<Integer, MonitoreoSenal> senales) {
        boolean observa(int equipoObservado, int aulaObservada) {
            return computadoraId != null ? computadoraId == equipoObservado : ubicacionId == aulaObservada;
        }
    }
}
