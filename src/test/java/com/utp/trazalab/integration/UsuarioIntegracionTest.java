package com.utp.trazalab.integration;

import com.utp.trazalab.usuarios.model.Rol;
import com.utp.trazalab.usuarios.model.Usuario;
import org.junit.jupiter.api.Test;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UsuarioIntegracionTest extends BaseIntegracion {
    @Test
    @WithMockUser(username = "docente@trazalab.local", authorities = "ROLE_Docente")
    void docentePuedeVerificarEquipoSinAccederAlHistorialTecnico() throws Exception {
        mockMvc.perform(get("/api/computadoras/verificacion")
                        .param("codigoQr", computadora.getCodigoQr()))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(computadora.getCodigoQr())));

        mockMvc.perform(get("/api/computadoras/historial")
                        .param("codigoQr", computadora.getCodigoQr()))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin-test@trazalab.local", authorities = "ROLE_Administrador")
    void administracionWebDeCuentasQuedaDeshabilitada() throws Exception {
        mockMvc.perform(get("/usuarios"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/usuarios").with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/usuarios/{usuarioId}/estado", tecnico.getId()).with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithAnonymousUser
    void usuarioAnonimoDebeIniciarSesionParaConsultarIncidencias() throws Exception {
        mockMvc.perform(get("/incidencias"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/usuarios/login"));
    }

    @Test
    @WithAnonymousUser
    void loginDeUsuariosMuestraLaMarcaInstitucional() throws Exception {
        mockMvc.perform(get("/usuarios/login"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/images/utp-labtrace.svg")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("action=\"/usuarios/login\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("rel=\"icon\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Trazabilidad técnica para los laboratorios de la UTP.")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Iniciar sesión</button>")))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("autofocus"))));
    }

    @Test
    @WithAnonymousUser
    void muestraElErrorDeAutenticacionEnElFormularioDeAcceso() throws Exception {
        mockMvc.perform(get("/usuarios/login").param("error", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Correo o contraseña incorrectos, o cuenta inactiva.")));
    }

    @Test
    @WithAnonymousUser
    void cuentaSinLlavesPuedeIngresarYConfigurarlasEnSeguridad() throws Exception {
        mockMvc.perform(post("/usuarios/login")
                        .with(csrf())
                        .param("username", "admin-test@trazalab.local")
                        .param("password", "clave-segura-de-pruebas"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/disponibilidad"));
    }

    @Test
    @WithAnonymousUser
    void rechazaContrasenaIncorrectaYCuentaInactiva() throws Exception {
        Rol rolDocente = roles.findByNombreIgnoreCase("Docente").orElseThrow();
        usuarios.saveAndFlush(new Usuario(
                rolDocente,
                "Cuenta",
                "Inactiva",
                "cuenta.inactiva@trazalab.local",
                "inactivo",
                codificadorContrasenas.encode("contrasena-valida-123")));

        mockMvc.perform(post("/usuarios/login")
                        .with(csrf())
                        .param("username", "admin-test@trazalab.local")
                        .param("password", "incorrecta"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/usuarios/login?error"));

        mockMvc.perform(post("/usuarios/login")
                        .with(csrf())
                        .param("username", "cuenta.inactiva@trazalab.local")
                        .param("password", "contrasena-valida-123"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/usuarios/login?error"));
    }

    @Test
    void cerrarSesionRegresaAlFormularioDeAcceso() throws Exception {
        mockMvc.perform(post("/logout").with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/usuarios/login?salio"));
    }
}
