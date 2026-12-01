package com.utp.trazalab.usuarios.security;

import java.util.Arrays;
import org.springframework.security.core.Authentication;

public enum Permiso {
    CONSULTAR_EQUIPO(Roles.TODOS),
    CONSULTAR_HISTORIAL(Roles.CONSULTA_TECNICA),
    REGISTRAR_INCIDENCIA(Roles.TODOS),
    GESTIONAR_INCIDENCIA(Roles.TECNICOS),
    MANTENIMIENTO(Roles.TECNICOS),
    REPORTES(Roles.CONSULTA_TECNICA),
    ADMINISTRAR_MONITOR(Roles.ADMIN);

    private final String[] autoridades;

    Permiso(String... autoridades) {
        this.autoridades = autoridades;
    }

    public boolean permite(String autoridad) {
        return Arrays.asList(autoridades).contains(autoridad);
    }

    public boolean permite(Authentication autenticacion) {
        return autenticacion != null && autenticacion.getAuthorities().stream()
                .anyMatch(autoridad -> permite(autoridad.getAuthority()));
    }

    public String[] autoridades() {
        return autoridades.clone();
    }

    private static final class Roles {
        private static final String ADMIN = "ROLE_Administrador";
        private static final String SOPORTE = "ROLE_Técnico de Soporte";
        private static final String LABORATORIO = "ROLE_Técnico de Laboratorio";
        private static final String RESPONSABLE = "ROLE_Responsable";
        private static final String DOCENTE = "ROLE_Docente";
        private static final String[] TECNICOS = {ADMIN, SOPORTE, LABORATORIO};
        private static final String[] CONSULTA_TECNICA = {ADMIN, SOPORTE, LABORATORIO, RESPONSABLE};
        private static final String[] TODOS = {ADMIN, SOPORTE, LABORATORIO, RESPONSABLE, DOCENTE};
    }
}
