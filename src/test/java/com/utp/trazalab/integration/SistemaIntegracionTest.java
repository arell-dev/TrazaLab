package com.utp.trazalab.integration;

import com.utp.trazalab.trazabilidad.model.Computadora;
import com.utp.trazalab.trazabilidad.model.EstadoComputadora;
import com.utp.trazalab.trazabilidad.model.Sede;
import com.utp.trazalab.trazabilidad.model.Ubicacion;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.support.WithAnonymousUser;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SistemaIntegracionTest extends BaseIntegracion {
    @Test
    void devuelveHastaOchoEquiposYOrdenaPrimeroElQrExacto() throws Exception {
        Ubicacion aula = computadora.getUbicacion();
        computadoras.saveAndFlush(new Computadora("QR-COMUN", "SERIE-EXACTA", "HP", "Mini", aula,
                EstadoComputadora.OPERATIVA));
        for (int numero = 1; numero <= 9; numero++) {
            computadoras.save(new Computadora("A-QR-COMUN-" + numero, "SERIE-COMUN-" + numero,
                    "HP", "Mini", aula, EstadoComputadora.OPERATIVA));
        }
        computadoras.flush();

        mockMvc.perform(get("/api/computadoras/buscar").param("texto", " qr-Comun "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(8))
                .andExpect(jsonPath("$[0].codigoQr").value("QR-COMUN"))
                .andExpect(jsonPath("$[0].modelo").value("Mini"))
                .andExpect(jsonPath("$[0].ubicacion").value("A0301 · Torre A, piso 3"));
    }

    @Test
    void permiteAlDocenteBuscarIdentificacionEnSuSedeYConservaPermisosDeHistorial() throws Exception {
        Sede otraSede = sedes.saveAndFlush(new Sede("Otra sede para pruebas"));
        Ubicacion otraAula = ubicaciones.saveAndFlush(new Ubicacion("A0301", null, otraSede, "Torre A", 3, "AULA"));
        computadoras.saveAndFlush(new Computadora("QR-OTRA-SEDE", "SERIE-OTRA-SEDE", "HP", "Mini", otraAula,
                EstadoComputadora.OPERATIVA));
        var docente = user(reportante.getCorreo()).authorities(new SimpleGrantedAuthority("ROLE_Docente"));

        for (String criterio : List.of("QR-TEST", "serie-test", "HP", "Mini", "A0301")) {
            mockMvc.perform(get("/api/computadoras/buscar").with(docente).param("texto", criterio))
                    .andExpect(status().isOk())
                    .andExpect(content().json("""
                            [{"codigoQr":"QR-TEST-001","modelo":"Mini","ubicacion":"A0301 · Torre A, piso 3"}]
                            """, org.springframework.test.json.JsonCompareMode.STRICT));
        }
        mockMvc.perform(get("/api/computadoras/buscar").with(docente).param("texto", "H"))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
        mockMvc.perform(get("/api/computadoras/historial").with(docente).param("codigoQr", computadora.getCodigoQr()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/incidencias/resultados").with(docente))
                .andExpect(status().isOk());
        mockMvc.perform(get("/mantenimientos/resultados").with(docente))
                .andExpect(status().isForbidden());
    }

    @Test
    void renderizaLosPanelesWebActivos() throws Exception {
        registrarConClasificacionPredeterminada("La pantalla no enciende.");

        mockMvc.perform(get("/incidencias"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Cerrar sesión")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Historial de incidencias")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("La pantalla no enciende.")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/css/colores.css")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/css/componentes.css")))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("/incidencias/exportar/"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("CSV"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("PDF"))));

        mockMvc.perform(get("/mantenimientos")
                        .with(user(tecnico.getCorreo()).authorities(new SimpleGrantedAuthority("ROLE_Técnico de Soporte"))))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Historial de mantenimientos")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Sin mantenimientos")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Nuevo mantenimiento")));

        mockMvc.perform(get("/reportes"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Fallas recurrentes")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("href=\"/reportes/exportar/csv?")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("href=\"/reportes/exportar/excel?")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("href=\"/reportes/exportar/pdf?")));

        mockMvc.perform(get("/incidencias/exportar/excel"))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithAnonymousUser
    void permiteConsultarLaAplicacionYLaBaseDeDatosSinSesion() throws Exception {
        mockMvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"status\":\"UP\"}"));

        mockMvc.perform(get("/db-health"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"status\":\"UP\"}"));
    }

    @Test
    void informaElEstadoDeLaApiConConexionPostgresql() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"estado\":\"disponible\"}"));
    }

}
