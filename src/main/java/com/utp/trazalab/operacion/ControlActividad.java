package com.utp.trazalab.operacion;

import java.time.Duration;
import java.util.function.LongSupplier;

public final class ControlActividad {
    private final LongSupplier reloj;
    private long ultimaActividad;
    private int solicitudesActivas;
    private int solicitudesPasivas;
    private boolean drenando;

    public ControlActividad() {
        this(System::nanoTime);
    }

    ControlActividad(LongSupplier reloj) {
        this.reloj = reloj;
        this.ultimaActividad = reloj.getAsLong();
    }

    public synchronized boolean admitirSolicitud() {
        if (drenando) {
            return false;
        }
        ultimaActividad = reloj.getAsLong();
        solicitudesActivas++;

        return true;
    }

    public synchronized void finalizarSolicitud() {
        finalizar();
        ultimaActividad = reloj.getAsLong();
    }

    synchronized boolean admitirSolicitudPasiva() {
        if (drenando) {
            return false;
        }
        solicitudesPasivas++;
        return true;
    }

    synchronized void finalizarSolicitudPasiva() {
        if (solicitudesPasivas <= 0) {
            throw new IllegalStateException("No hay una solicitud pasiva para finalizar.");
        }
        solicitudesPasivas--;
    }

    public synchronized boolean admitirInicioSesion() {
        if (drenando) {
            return false;
        }

        solicitudesActivas++;
        return true;
    }

    public synchronized void finalizarInicioSesion() {
        finalizar();
    }

    private void finalizar() {
        if (solicitudesActivas <= 0) {
            throw new IllegalStateException("No hay una solicitud activa para finalizar.");
        }

        solicitudesActivas--;
    }

    public synchronized void registrarInicioSesion() {
        ultimaActividad = reloj.getAsLong();
    }

    public synchronized boolean iniciarDrenaje(Duration inactividad) {
        if (inactividad.isNegative() || inactividad.isZero()) {
            throw new IllegalArgumentException("El plazo debe ser positivo.");
        }

        long transcurrido = reloj.getAsLong() - ultimaActividad;

        if (drenando || solicitudesActivas != 0 || solicitudesPasivas != 0 || transcurrido < 0 || transcurrido < inactividad.toNanos()) {
            return false;
        }

        drenando = true;
        return true;
    }

    public synchronized boolean drenajeVigente() {
        return drenando && solicitudesActivas == 0;
    }

    public synchronized void cancelarDrenaje() {
        if (drenando) {
            ultimaActividad = reloj.getAsLong();
        }
        drenando = false;
    }

    public synchronized EstadoActividad estado() {
        long transcurrido = reloj.getAsLong() - ultimaActividad;
        return new EstadoActividad(transcurrido >= 0, transcurrido, solicitudesActivas, drenando);
    }
}
