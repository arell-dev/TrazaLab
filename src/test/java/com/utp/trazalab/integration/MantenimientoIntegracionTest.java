package com.utp.trazalab.integration;

import com.utp.trazalab.trazabilidad.dto.IncidenciaRegistradaDto;
import com.utp.trazalab.trazabilidad.controller.form.MantenimientoForm;
import com.utp.trazalab.trazabilidad.model.Componente;
import com.utp.trazalab.trazabilidad.model.Computadora;
import com.utp.trazalab.trazabilidad.model.EstadoComputadora;
import com.utp.trazalab.trazabilidad.model.Mantenimiento;
import com.utp.trazalab.trazabilidad.model.Ubicacion;
import com.utp.trazalab.trazabilidad.repository.MantenimientoRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.IntStream;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.transaction.TestTransaction;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MantenimientoIntegracionTest extends BaseIntegracion {
    @Autowired MantenimientoRepository mantenimientos;

    @Test
    void permiteRegistrarAlAdministradorYConservaSuAutoria() throws Exception {
        var administrador = usuarios.findByCorreoIgnoreCase("admin-test@trazalab.local").orElseThrow();
        var sesionAdministradora = user(administrador.getCorreo()).authorities(new SimpleGrantedAuthority("ROLE_Administrador"));
        var sesionDocente = user(reportante.getCorreo()).authorities(new SimpleGrantedAuthority("ROLE_Docente"));
        IncidenciaRegistradaDto incidencia = registrarConClasificacionPredeterminada("Observación para registrar desde el detalle.");

        mockMvc.perform(get("/mantenimientos").with(sesionAdministradora))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"/mantenimientos/nuevo\"")));
        mockMvc.perform(get("/incidencias/{id}", incidencia.id()).with(sesionAdministradora))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/mantenimientos/nuevo?incidenciaId=" + incidencia.id())));
        mockMvc.perform(get("/mantenimientos/nuevo").with(sesionAdministradora))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Secciones del mantenimiento")))
                .andExpect(content().string(containsString("Equipo y tipo")))
                .andExpect(content().string(containsString("Trabajo realizado")))
                .andExpect(content().string(containsString("Componentes")))
                .andExpect(content().string(containsString("Revisión")));
        mockMvc.perform(post("/mantenimientos").with(sesionDocente).with(csrf())
                        .param("codigoQr", computadora.getCodigoQr()).param("tipo", "preventivo")
                        .param("descripcion", "Registro docente no autorizado."))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/mantenimientos").with(sesionAdministradora).with(csrf())
                        .param("codigoQr", computadora.getCodigoQr()).param("tipo", "preventivo")
                        .param("descripcion", "Mantenimiento registrado por administrador.")
                        .param("usuarioId", tecnico.getId().toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/mantenimientos/*"))
                .andExpect(flash().attribute("mensajeExito", "Mantenimiento guardado."));
        assertEquals(administrador.getId(), jdbcTemplate.queryForObject(
                "SELECT usuario_id FROM mantenimiento WHERE descripcion = ?", Integer.class,
                "Mantenimiento registrado por administrador."));
        assertNotNull(jdbcTemplate.queryForObject("SELECT fecha FROM mantenimiento", LocalDateTime.class));
    }

    @Test
    void conservaElBorradorYVuelveALaSeccionDelCampoInvalido() throws Exception {
        var sesionTecnica = user(tecnico.getCorreo()).authorities(new SimpleGrantedAuthority("ROLE_Técnico de Soporte"));
        mockMvc.perform(post("/mantenimientos").with(sesionTecnica).with(csrf())
                        .param("codigoQr", computadora.getCodigoQr()).param("tipo", "correctivo")
                        .param("descripcion", "Borrador del correctivo."))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("registroMantenimiento", "fallaId"))
                .andExpect(model().attribute("pasoInicialMantenimiento", 1))
                .andExpect(content().string(containsString("Selecciona la falla asociada al mantenimiento correctivo.")))
                .andExpect(content().string(containsString("Borrador del correctivo.")));

        componentes.saveAndFlush(new Componente("Memoria 8 GB", "RAM", "RAM-DUPLICADA"));
        mockMvc.perform(post("/mantenimientos").with(sesionTecnica).with(csrf())
                        .param("codigoQr", computadora.getCodigoQr()).param("tipo", "preventivo")
                        .param("descripcion", "Borrador para instalar memoria.").param("accionComponente", "instalado")
                        .param("nombreComponenteNuevo", "Memoria 16 GB").param("tipoComponenteNuevo", "RAM")
                        .param("serieComponenteNuevo", "RAM-DUPLICADA"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("registroMantenimiento", "serieComponenteNuevo"))
                .andExpect(model().attribute("pasoInicialMantenimiento", 3))
                .andExpect(content().string(containsString("Ya existe un componente registrado con ese número de serie.")))
                .andExpect(content().string(containsString("Borrador para instalar memoria.")));
    }

    @Test
    void registraMantenimientoSinCambiarEstadoNiCerrarIncidencia() throws Exception {
        IncidenciaRegistradaDto incidencia = registrarConClasificacionPredeterminada("Pantalla intermitente.");

        como(tecnico, () -> servicioMantenimiento.registrar(
                computadora.getCodigoQr(),
                "preventivo",
                null,
                "Se revisó el cable de video.",
                null,
                null,
                null,
                null,
                null));

        assertEquals("operativa", jdbcTemplate.queryForObject(
                "SELECT estado FROM computadora WHERE computadora_id = ?", String.class, computadora.getId()));
        assertEquals("registrada", jdbcTemplate.queryForObject(
                "SELECT estado FROM incidencia WHERE incidencia_id = ?", String.class, incidencia.id()));
        assertEquals(1, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM mantenimiento", Integer.class));
        mockMvc.perform(get("/mantenimientos")
                        .with(user(tecnico.getCorreo()).authorities(new SimpleGrantedAuthority("ROLE_Técnico de Soporte"))))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Se revisó el cable de video.")));
    }

    @Test
    void instalarYReemplazarComponenteMantieneHistorialDeAsignaciones() {
        como(tecnico, () -> servicioMantenimiento.registrar(
                computadora.getCodigoQr(), "preventivo", null, "Instalación inicial.",
                "instalado", null, "Memoria 8 GB", "RAM", "RAM-OLD"));
        Componente anterior = componentes.findByNumeroSerieIgnoreCase("RAM-OLD").orElseThrow();

        como(tecnico, () -> servicioMantenimiento.registrar(
                computadora.getCodigoQr(), "preventivo", null, "Se reemplazó la memoria.",
                "reemplazado", "RAM-OLD", "Memoria 16 GB", "RAM", "RAM-NEW"));

        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM computadora_componente "
                        + "WHERE computadora_id = ? AND componente_id = ? AND fecha_retiro IS NOT NULL",
                Integer.class,
                computadora.getId(),
                anterior.getId()));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM computadora_componente cc "
                        + "JOIN componente c ON c.componente_id = cc.componente_id "
                        + "WHERE cc.computadora_id = ? AND c.numero_serie = 'RAM-NEW' AND cc.fecha_retiro IS NULL",
                Integer.class,
                computadora.getId()));
        assertEquals("operativa", jdbcTemplate.queryForObject(
                "SELECT estado FROM computadora WHERE computadora_id = ?", String.class, computadora.getId()));
        assertEquals(3, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM mantenimiento_componente", Integer.class));
    }

    @Test
    void mantenimientoCorrectivoExigeFallaDelMismoEquipo() {
        Integer tipoFallaId = tiposFalla.findAllByOrderByCategoria_NombreAscNombreAsc().getFirst().getId();
        IncidenciaRegistradaDto incidencia = registrarIncidencia(
                computadora.getCodigoQr(), "Falla para correctivo.", tipoFallaId);
        Integer fallaId = confirmarFalla(incidencia.id(), tipoFallaId);

        Ubicacion otraUbicacion = ubicaciones.saveAndFlush(new Ubicacion("LAB-OTRO", "Equipo separado", sedePiura, "Torre A", 4, "LABORATORIO"));
        Computadora otroEquipo = computadoras.saveAndFlush(new Computadora(
                "QR-TEST-002", "SERIE-TEST-002", "Dell", "OptiPlex", otraUbicacion, EstadoComputadora.OPERATIVA));

        assertThrows(IllegalArgumentException.class, () -> como(tecnico, () -> servicioMantenimiento.registrar(
                otroEquipo.getCodigoQr(), "correctivo", fallaId, "Correctivo cruzado.",
                null, null, null, null, null)));
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM mantenimiento", Integer.class));

        como(tecnico, () -> servicioMantenimiento.registrar(
                computadora.getCodigoQr(), "correctivo", fallaId, "Correctivo asociado.",
                null, null, null, null, null));
        assertEquals(fallaId, jdbcTemplate.queryForObject(
                "SELECT falla_id FROM mantenimiento", Integer.class));
        assertEquals(incidencia.id(), jdbcTemplate.queryForObject("SELECT incidencia_id FROM mantenimiento", Integer.class));
    }

    @Test
    void abreYRegistraUnCorrectivoDesdeLaIncidenciaConFallaUnica() throws Exception {
        Integer tipoFallaId = tiposFalla.findAllByOrderByCategoria_NombreAscNombreAsc().getFirst().getId();
        IncidenciaRegistradaDto origen = registrarIncidencia(
                computadora.getCodigoQr(), "Falla inicial del equipo.", tipoFallaId);
        IncidenciaRegistradaDto posterior = registrarConClasificacionPredeterminada("Incidencia posterior.");
        Integer fallaId = confirmarFalla(origen.id(), tipoFallaId);
        jdbcTemplate.update("""
                INSERT INTO falla (incidencia_id, tipo_falla_id, descripcion_tecnica, fecha_registro)
                SELECT ?, ?, 'Falla posterior ' || numero, LOCALTIMESTAMP + INTERVAL '1 day'
                FROM generate_series(1, 50) AS numero
                """, posterior.id(), tipoFallaId);
        var sesionTecnica = user(tecnico.getCorreo()).authorities(new SimpleGrantedAuthority("ROLE_Técnico de Soporte"));
        var sesionDocente = user(reportante.getCorreo()).authorities(new SimpleGrantedAuthority("ROLE_Docente"));
        String detalle = "/incidencias/" + origen.id();
        String enlaceRegistro = "/mantenimientos/nuevo?incidenciaId=" + origen.id();

        mockMvc.perform(get(detalle).with(sesionTecnica))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(enlaceRegistro)));
        mockMvc.perform(get(detalle).with(sesionDocente))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString(enlaceRegistro))));
        var vista = mockMvc.perform(get(enlaceRegistro).with(sesionTecnica))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"" + detalle + "\"")))
                .andReturn().getModelAndView();
        MantenimientoForm formulario = (MantenimientoForm) vista.getModel().get("registroMantenimiento");
        assertEquals(computadora.getCodigoQr(), formulario.getCodigoQr());
        assertEquals("correctivo", formulario.getTipo());
        assertEquals(fallaId, formulario.getFallaId());

        mockMvc.perform(get("/api/mantenimientos/equipo").with(sesionTecnica)
                        .param("codigoQr", computadora.getCodigoQr()).param("fallaId", fallaId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fallas[0].id").value(fallaId))
                .andExpect(jsonPath("$.fallas.length()").value(1));
        mockMvc.perform(get("/api/mantenimientos/equipo").with(sesionTecnica)
                        .param("codigoQr", computadora.getCodigoQr()).param("incidenciaId", posterior.id().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fallas.length()").value(0));
        mockMvc.perform(post("/mantenimientos").with(sesionTecnica).with(csrf())
                        .param("incidenciaOrigenId", origen.id().toString())
                        .param("codigoQr", computadora.getCodigoQr()).param("tipo", "correctivo")
                        .param("fallaId", fallaId.toString()).param("descripcion", "Trabajo desde incidencia."))
                .andExpect(status().is3xxRedirection());
        incidencias.flush();
        assertEquals(fallaId, jdbcTemplate.queryForObject("SELECT falla_id FROM mantenimiento", Integer.class));
        assertEquals(origen.id(), jdbcTemplate.queryForObject("SELECT incidencia_id FROM mantenimiento", Integer.class));
        assertEquals("cerrada", jdbcTemplate.queryForObject(
                "SELECT estado FROM incidencia WHERE incidencia_id = ?", String.class, origen.id()));
        assertEquals("registrada", jdbcTemplate.queryForObject(
                "SELECT estado FROM incidencia WHERE incidencia_id = ?", String.class, posterior.id()));
    }

    @Test
    void abreElEquipoSinAsumirUnaFallaCuandoLaIncidenciaNoTieneDiagnostico() throws Exception {
        IncidenciaRegistradaDto origen = registrarConClasificacionPredeterminada("Observación sin falla asociada.");
        var sesionTecnica = user(tecnico.getCorreo()).authorities(new SimpleGrantedAuthority("ROLE_Técnico de Soporte"));

        var vista = mockMvc.perform(get("/mantenimientos/nuevo").with(sesionTecnica)
                        .param("incidenciaId", origen.id().toString()))
                .andExpect(status().isOk())
                .andReturn().getModelAndView();
        MantenimientoForm formulario = (MantenimientoForm) vista.getModel().get("registroMantenimiento");
        assertEquals(computadora.getCodigoQr(), formulario.getCodigoQr());
        assertEquals("preventivo", formulario.getTipo());
        assertNull(formulario.getFallaId());
    }

    @Test
    void cierraSoloLaIncidenciaVinculadaConUnPreventivoSinFalla() throws Exception {
        int origen = registrarConClasificacionPredeterminada("Revisar ventilación.").id();
        int otra = registrarConClasificacionPredeterminada("Observación distinta.").id();
        var sesionTecnica = user(tecnico.getCorreo()).authorities(new SimpleGrantedAuthority("ROLE_Técnico de Soporte"));
        mockMvc.perform(post("/mantenimientos").with(sesionTecnica).with(csrf())
                        .param("incidenciaOrigenId", String.valueOf(origen)).param("codigoQr", computadora.getCodigoQr())
                        .param("tipo", "preventivo").param("descripcion", "Se limpió el sistema de ventilación."))
                .andExpect(redirectedUrlPattern("/mantenimientos/*"));

        assertEquals("CERRADA", como(responsable, () -> servicio.consultarDetalle(origen)).estado());
        assertEquals("REGISTRADA", como(responsable, () -> servicio.consultarDetalle(otra)).estado());
        assertEquals(origen, jdbcTemplate.queryForObject("SELECT incidencia_id FROM mantenimiento", Integer.class));
        assertNull(jdbcTemplate.queryForObject("SELECT falla_id FROM mantenimiento", Integer.class));
        assertEquals("operativa", jdbcTemplate.queryForObject(
                "SELECT estado FROM computadora WHERE computadora_id = ?", String.class, computadora.getId()));
    }

    @Test
    void migraUnCorrectivoHistoricoSinInventarDiagnosticoNiCierre() throws Exception {
        String esquema = "prueba_diagnostico_v10";
        Flyway.configure().dataSource(dataSource).defaultSchema(esquema).target("9").load().migrate();
        try (var conexion = dataSource.getConnection()) {
            conexion.setSchema(esquema);
            JdbcTemplate historico = new JdbcTemplate(new SingleConnectionDataSource(conexion, true));
            try {
                Integer actor = historico.queryForObject("""
                        INSERT INTO usuario (rol_id, nombres, apellidos, correo)
                        SELECT rol_id, 'Técnico', 'Histórico', 'historico@prueba.local'
                        FROM rol WHERE nombre = 'Técnico de Soporte' RETURNING usuario_id
                        """, Integer.class);
                Integer equipo = historico.queryForObject("""
                        INSERT INTO computadora (codigo_qr, numero_serie, marca, modelo, ubicacion_id)
                        SELECT 'HISTORICO', 'HISTORICO-01', 'HP', 'Mini', ubicacion_id
                        FROM ubicacion WHERE nombre = 'A0301' LIMIT 1 RETURNING computadora_id
                        """, Integer.class);
                Integer origen = historico.queryForObject("""
                        INSERT INTO incidencia (computadora_id, usuario_id, descripcion, estado)
                        VALUES (?, ?, 'Síntoma histórico', 'atendida') RETURNING incidencia_id
                        """, Integer.class, equipo, actor);
                Integer falla = historico.queryForObject("""
                        INSERT INTO falla (incidencia_id, tipo_falla_id, descripcion_tecnica)
                        SELECT ?, MIN(tipo_falla_id), 'Falla registrada antes de V10' FROM tipo_falla RETURNING falla_id
                        """, Integer.class, origen);
                historico.update("""
                        INSERT INTO mantenimiento (computadora_id, falla_id, usuario_id, tipo, descripcion)
                        VALUES (?, ?, ?, 'correctivo', 'Correctivo histórico')
                        """, equipo, falla, actor);

                Flyway.configure().dataSource(dataSource).defaultSchema(esquema).load().migrate();

                assertEquals(origen, historico.queryForObject("SELECT incidencia_id FROM mantenimiento WHERE falla_id = ?",
                        Integer.class, falla));
                assertEquals("atendida", historico.queryForObject("SELECT estado FROM incidencia WHERE incidencia_id = ?",
                        String.class, origen));
                assertEquals("POR_VERIFICAR", historico.queryForObject("SELECT estado_verificacion FROM falla WHERE falla_id = ?",
                        String.class, falla));
            } finally {
                conexion.setSchema("public");
            }
        }
    }

    @Test
    void rechazaUnaFallaDeOtraIncidenciaDelMismoEquipo() throws Exception {
        int origen = registrarConClasificacionPredeterminada("Evaluar antes de intervenir.").id();
        int otra = registrarConClasificacionPredeterminada("Falla diferente.").id();
        Integer fallaId = confirmarFalla(otra, tiposFalla.findAll().getFirst().getId());
        var sesionTecnica = user(tecnico.getCorreo()).authorities(new SimpleGrantedAuthority("ROLE_Técnico de Soporte"));
        mockMvc.perform(post("/mantenimientos").with(sesionTecnica).with(csrf())
                        .param("incidenciaOrigenId", String.valueOf(origen)).param("codigoQr", computadora.getCodigoQr())
                        .param("tipo", "correctivo").param("fallaId", fallaId.toString())
                        .param("descripcion", "Trabajo con enlace discordante."))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasErrors("registroMantenimiento"));
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM mantenimiento", Integer.class));
        assertEquals("REGISTRADA", como(responsable, () -> servicio.consultarDetalle(origen)).estado());
    }

    @Test
    void revierteElMantenimientoVinculadoSiFallaElMovimientoDelComponente() {
        int id = registrarConClasificacionPredeterminada("Revisar la memoria del equipo.").id();
        int componenteId = componentes.saveAndFlush(new Componente("Memoria existente", "RAM", "RAM-ROLLBACK")).getId();
        TestTransaction.flagForCommit();
        TestTransaction.end();

        try {
            assertThrows(IllegalArgumentException.class, () -> como(tecnico, () -> servicioMantenimiento.registrar(
                    computadora.getCodigoQr(), "preventivo", null, id, "Intervención con serie repetida.",
                    "instalado", null, "Memoria nueva", "RAM", "RAM-ROLLBACK")));
            assertEquals("REGISTRADA", servicio.consultarDetalle(id).estado());
            assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM mantenimiento WHERE computadora_id = ?",
                    Integer.class, computadora.getId()));
        } finally {
            TestTransaction.start();
            jdbcTemplate.update("DELETE FROM mantenimiento WHERE computadora_id = ?", computadora.getId());
            jdbcTemplate.update("DELETE FROM incidencia WHERE incidencia_id = ?", id);
            jdbcTemplate.update("DELETE FROM componente WHERE componente_id = ?", componenteId);
            jdbcTemplate.update("DELETE FROM computadora WHERE codigo_qr IN (?, ?)", computadora.getCodigoQr(), "QR-LEGACY-001");
            jdbcTemplate.update("DELETE FROM usuario WHERE correo IN (?, ?, ?, ?)",
                    reportante.getCorreo(), tecnico.getCorreo(), responsable.getCorreo(), "admin-test@trazalab.local");
            jdbcTemplate.update("DELETE FROM ubicacion WHERE nombre = 'LAB-TEST'");
            TestTransaction.flagForCommit();
        }
    }

    @Test
    @WithMockUser(username = "docente@prueba.local", authorities = "ROLE_Administrador")
    void servicioRechazaUnaAutoridadQueYaNoCoincideConElRolActual() {
        assertThrows(AccessDeniedException.class, () -> servicioMantenimiento.consultarDatosEquipo(computadora.getCodigoQr(), null));
        assertThrows(AccessDeniedException.class, () -> servicioMantenimiento.registrar(
                computadora.getCodigoQr(), "preventivo", null, "Intervención sin permiso.",
                null, null, null, null, null));
        assertEquals(0, mantenimientos.count());
    }

    @Test
    void filtraElHistorialDeMantenimientosAntesDePaginar() throws Exception {
        LocalDateTime fechaReciente = LocalDateTime.of(2026, 11, 5, 12, 0);
        var equipoAnterior = computadoras.findByCodigoQrIgnoreCase("QR-LEGACY-001").orElseThrow();
        mantenimientos.saveAndFlush(new Mantenimiento(equipoAnterior, tecnico, null, "preventivo",
                "Trabajo anterior.", fechaReciente.minusDays(1)));
        mantenimientos.saveAllAndFlush(IntStream.rangeClosed(1, 26)
                .mapToObj(numero -> new Mantenimiento(computadora, tecnico, null, "preventivo",
                        "Trabajo reciente " + numero, fechaReciente))
                .toList());
        var sesionTecnica = user(tecnico.getCorreo()).authorities(new SimpleGrantedAuthority("ROLE_Técnico de Soporte"));

        mockMvc.perform(get("/mantenimientos").with(sesionTecnica))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Trabajo anterior."))));
        for (String criterio : List.of("QR-LEGACY", "serie-legacy", "Dell", "OptiPlex")) {
            mockMvc.perform(get("/mantenimientos/resultados").with(sesionTecnica)
                            .param("equipo", criterio).param("tipo", "preventivo"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("data-historial-resultados")))
                    .andExpect(content().string(containsString("data-total=\"1\"")))
                    .andExpect(content().string(containsString("Trabajo anterior.")))
                    .andExpect(content().string(not(containsString("<html"))));
        }
        mockMvc.perform(get("/mantenimientos/resultados").with(sesionTecnica)
                        .param("equipo", "OptiPlex").param("tipo", "correctivo"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Sin coincidencias")));
    }
}
