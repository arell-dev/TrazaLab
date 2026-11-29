package com.utp.trazalab.usuarios.controller;

import com.utp.trazalab.usuarios.security.IdentidadSesion;
import com.utp.trazalab.usuarios.security.Permiso;
import com.utp.trazalab.usuarios.repository.UsuarioRepository;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

@ControllerAdvice
public class SesionAdvice {
    private final UsuarioRepository usuarios;

    public SesionAdvice(UsuarioRepository usuarios) {
        this.usuarios = usuarios;
    }

    @ModelAttribute
    public void agregarDatosDeSesion(Authentication autenticacion, Model model) {
        model.addAttribute("correoSesion", autenticacion == null || autenticacion instanceof AnonymousAuthenticationToken ? "" : autenticacion.getName());
        model.addAttribute("nombreSesion", "");
        model.addAttribute("rolSesion", "");

        if (autenticacion != null && autenticacion.getPrincipal() instanceof IdentidadSesion identidad) {
            usuarios.findByCorreoIgnoreCase(identidad.correo()).ifPresent(usuario -> {
                model.addAttribute("nombreSesion", usuario.getNombres());
                model.addAttribute("rolSesion", usuario.getRol().getNombre());
            });
        }

        boolean puedeGestionarMantenimientos = Permiso.MANTENIMIENTO.permite(autenticacion);
        model.addAttribute("puedeConsultarMantenimientos", puedeGestionarMantenimientos);
        model.addAttribute("puedeRegistrarMantenimiento", puedeGestionarMantenimientos);
        model.addAttribute("puedeConsultarReportes", Permiso.REPORTES.permite(autenticacion));
        model.addAttribute("puedeGestionarEquipos", Permiso.CONSULTAR_HISTORIAL.permite(autenticacion));
    }
}
