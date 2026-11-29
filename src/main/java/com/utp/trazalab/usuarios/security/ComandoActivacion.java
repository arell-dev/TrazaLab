package com.utp.trazalab.usuarios.security;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnNotWebApplication;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
@Profile("operacion-seguridad")
@ConditionalOnNotWebApplication
class ComandoActivacion implements ApplicationRunner {
    private final Activaciones activaciones;
    private final Environment entorno;

    ComandoActivacion(Activaciones activaciones, Environment entorno) {
        this.activaciones = activaciones;
        this.entorno = entorno;
    }

    @Override
    public void run(ApplicationArguments argumentos) {
        String correo = entorno.getRequiredProperty("trazalab.operacion.usuario").strip();
        boolean recuperar = entorno.getProperty("trazalab.operacion.recuperar", Boolean.class, false);
        String codigo = activaciones.emitir(correo, recuperar);
        if (recuperar) {
            System.out.println("Credenciales y sesiones revocadas. La persona puede registrar otra llave desde Seguridad.");
        } else {
            System.out.println("Código de activación (24 h): " + codigo);
        }
    }
}
