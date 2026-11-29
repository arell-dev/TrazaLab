package com.utp.trazalab.integration;

import com.utp.trazalab.trazabilidad.dto.IncidenciaRegistradaDto;
import com.utp.trazalab.trazabilidad.model.CausaIncidencia;
import com.utp.trazalab.trazabilidad.model.EstadoIncidencia;
import com.utp.trazalab.trazabilidad.model.Incidencia;
import com.utp.trazalab.trazabilidad.model.ResultadoDiagnostico;
import com.utp.trazalab.usuarios.security.IdentidadSesion;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.util.HtmlUtils;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class IncidenciaIntegracionTest extends BaseIntegracion {
    @Test
    void registraYRecuperaLaIncidenciaEnPostgresql() {
        IncidenciaRegistradaDto creada = registrarConClasificacionPredeterminada("No enciende.");

        List<Incidencia> guardadas = incidencias
                .findAllByComputadora_IdOrderByFechaRegistroAscIdAsc(computadora.getId(), PageRequest.of(0, 10))
                .getContent();
        assertEquals(1, guardadas.size());
        assertEquals(creada.id(), guardadas.getFirst().getId());
        assertEquals("No enciende.", guardadas.getFirst().getDescripcion());
        assertEquals("activo", guardadas.getFirst().getUsuario().getEstado());
        assertEquals("QR-TEST-001", guardadas.getFirst().getComputadora().getCodigoQr());
    }

    @Test
    void rechazaDescripcionVaciaSinGuardar() {
        assertThrows(IllegalArgumentException.class, () -> registrarIncidencia(computadora.getCodigoQr(), "  ", null));
        assertEquals(0, incidencias.count());
    }

    @Test
    void elServicioCompruebaLaCuentaYRestringeCambiosTecnicosAlRolAutorizado() {
        Integer catalogo = tipoFallaPredeterminado().getId();
        var identidadDiscordante = new IdentidadSesion(UUID.randomUUID(), tecnico.getId(), reportante.getCorreo());
        assertThrows(AccessDeniedException.class, () -> como(identidadDiscordante, reportante.getRol().getNombre(),
                () -> servicio.registrar(computadora.getCodigoQr(), "Reporte con identidad discordante.", catalogo, null)));
        assertEquals(0, incidencias.count());

        int id = registrarConClasificacionPredeterminada("Reporte pendiente de revisión.").id();
        assertThrows(AccessDeniedException.class, () -> como(reportante,
                () -> servicio.revisar(id, "Edición sin permiso.", EstadoIncidencia.ATENDIDA, catalogo, null)));
        assertThrows(AccessDeniedException.class, () -> como(reportante,
                () -> servicio.diagnosticar(id, CausaIncidencia.COMPONENTE, ResultadoDiagnostico.FALLA_CONFIRMADA,
                        "Diagnóstico sin permiso.", null, catalogo, null)));
        assertThrows(AccessDeniedException.class, () -> como(reportante,
                () -> servicio.archivar(id, "Archivo sin permiso.")));
        assertEquals("REGISTRADA", servicio.consultarDetalle(id).estado());
    }

    @Test
    void conservaElSintomaReportadoYResuelveConfiguracionSinCrearUnaFalla() throws Exception {
        Integer tipoFallaId = tiposFalla.findAll().getFirst().getId();
        int id = registrarIncidencia(computadora.getCodigoQr(), "El teclado no funciona.", tipoFallaId).id();
        String ruta = "/incidencias/" + id;
        var sesionTecnica = user(tecnico.getCorreo()).authorities(new SimpleGrantedAuthority("ROLE_Técnico de Soporte"));
        var sesionDocente = user(reportante.getCorreo()).authorities(new SimpleGrantedAuthority("ROLE_Docente"));

        var reporte = servicio.consultarDetalle(id);
        assertEquals(tipoFallaId, reporte.clasificacionId());
        assertEquals(CausaIncidencia.POR_DETERMINAR, reporte.causa());
        assertEquals(CausaIncidencia.POR_DETERMINAR, reporte.sugerencia().causa());
        assertFalse(reporte.sugerencia().comprobaciones().isEmpty());
        assertTrue(reporte.fallas().isEmpty());
        mockMvc.perform(post(ruta + "/diagnostico").with(sesionDocente).with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(ruta + "/diagnostico").with(sesionTecnica))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(ruta + "/diagnostico").with(sesionTecnica).with(csrf())
                        .param("causa", "SISTEMA_CONFIGURACION").param("resultado", "SIN_FALLA_COMPROBADA")
                        .param("evidencia", "El teclado funcionó al volver a habilitarlo."))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("diagnosticoForm", "accion"));

        mockMvc.perform(post(ruta + "/diagnostico").with(sesionTecnica).with(csrf())
                        .param("causa", "SISTEMA_CONFIGURACION").param("resultado", "SIN_FALLA_COMPROBADA")
                        .param("evidencia", "El teclado funcionó al volver a habilitarlo.")
                        .param("accion", "Se habilitó el teclado en Windows.")
                        .param("usuarioId", reportante.getId().toString()))
                .andExpect(redirectedUrl(ruta));
        incidencias.flush();
        var diagnosticada = como(responsable, () -> servicio.consultarDetalle(id));
        assertEquals("CERRADA", diagnosticada.estado());
        assertEquals(CausaIncidencia.SISTEMA_CONFIGURACION, diagnosticada.causa());
        assertEquals(tecnico.getNombres() + " " + tecnico.getApellidos(), diagnosticada.diagnosticadaPor());
        assertEquals(tecnico.getId(), jdbcTemplate.queryForObject(
                "SELECT diagnosticada_por_id FROM incidencia WHERE incidencia_id = ?", Integer.class, id));
        assertNotNull(diagnosticada.fechaDiagnostico());
        assertTrue(diagnosticada.fallas().isEmpty());
    }

    @Test
    void archivaSoloCerradasYConservaElRegistroEnLosHistoriales() throws Exception {
        int id = registrarConClasificacionPredeterminada("Se encontró un cable desconectado.").id();
        String ruta = "/incidencias/" + id;
        var sesionTecnica = user(tecnico.getCorreo()).authorities(new SimpleGrantedAuthority("ROLE_Técnico de Soporte"));
        var sesionDocente = user(reportante.getCorreo()).authorities(new SimpleGrantedAuthority("ROLE_Docente"));

        mockMvc.perform(post(ruta + "/archivar").with(sesionDocente).with(csrf()).param("motivo", "Intento sin permiso"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(ruta + "/archivar").with(sesionTecnica).with(csrf()).param("motivo", "Todavía abierta"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasErrors("archivoForm"));
        assertFalse(como(responsable, () -> servicio.consultarDetalle(id)).archivada());

        mockMvc.perform(post(ruta + "/diagnostico").with(sesionTecnica).with(csrf())
                        .param("causa", "ACCION_HUMANA").param("resultado", "SIN_FALLA_COMPROBADA")
                        .param("evidencia", "El encargado confirmó que había retirado el cable.")
                        .param("accion", "Se reconectó y se probó el equipo."))
                .andExpect(redirectedUrl(ruta));
        mockMvc.perform(post(ruta + "/archivar").with(sesionTecnica).with(csrf())
                        .param("motivo", "Atención completada.")
                        .param("usuarioId", reportante.getId().toString()))
                .andExpect(redirectedUrl(ruta));
        incidencias.flush();

        var archivada = como(responsable, () -> servicio.consultarDetalle(id));
        assertTrue(archivada.archivada());
        assertEquals("CERRADA", archivada.estado());
        assertEquals("Atención completada.", archivada.motivoArchivo());
        assertEquals(tecnico.getNombres() + " " + tecnico.getApellidos(), archivada.archivadaPor());
        assertEquals(tecnico.getId(), jdbcTemplate.queryForObject(
                "SELECT archivada_por_id FROM incidencia WHERE incidencia_id = ?", Integer.class, id));
        assertNotNull(archivada.fechaArchivo());
        assertEquals(1, incidencias.count());
        mockMvc.perform(get("/incidencias/resultados").with(sesionTecnica))
                .andExpect(content().string(containsString("data-total=\"0\"")));
        mockMvc.perform(get("/incidencias/resultados").with(sesionTecnica)
                        .param("archivo", "archivadas").param("causa", "ACCION_HUMANA"))
                .andExpect(content().string(containsString("data-total=\"1\"")));
        mockMvc.perform(get(ruta).with(sesionTecnica)).andExpect(status().isOk())
                .andExpect(content().string(not(containsString(ruta + "/editar"))));
        mockMvc.perform(get("/equipos/{qr}", computadora.getCodigoQr()).with(sesionTecnica))
                .andExpect(content().string(containsString(ruta)));
    }

    @Test
    void revisaFallasHistoricasConservandoSuIdentidadYTipo() throws Exception {
        int tipoFallaId = tiposFalla.findAll().getFirst().getId();
        int id = registrarIncidencia(computadora.getCodigoQr(), "Equipo presenta reinicios.", tipoFallaId).id();
        String ruta = "/incidencias/" + id;
        String insertar = """
                INSERT INTO falla (incidencia_id, tipo_falla_id, descripcion_tecnica, fecha_registro)
                VALUES (?, ?, ?, LOCALTIMESTAMP) RETURNING falla_id
                """;
        int porConfirmar = jdbcTemplate.queryForObject(insertar, Integer.class, id, tipoFallaId, "Señal registrada.");
        int porDescartar = jdbcTemplate.queryForObject(insertar, Integer.class, id, tipoFallaId, "Fila anterior sin diagnóstico.");
        var sesionTecnica = user(tecnico.getCorreo()).authorities(new SimpleGrantedAuthority("ROLE_Técnico de Soporte"));

        assertTrue(servicio.consultarDetalle(id).fallas().stream().allMatch(falla -> falla.estado().name().equals("POR_VERIFICAR")));
        mockMvc.perform(post(ruta + "/fallas/" + porDescartar + "/descartar").with(sesionTecnica).with(csrf())
                        .param("evidencia", "Se comprobó que era un registro duplicado."))
                .andExpect(redirectedUrl(ruta));
        mockMvc.perform(post(ruta + "/diagnostico").with(sesionTecnica).with(csrf())
                        .param("causa", "COMPONENTE").param("resultado", "FALLA_CONFIRMADA")
                        .param("fallaId", String.valueOf(porConfirmar))
                        .param("evidencia", "El problema se reprodujo con el componente original."))
                .andExpect(redirectedUrl(ruta));

        var detalle = como(responsable, () -> servicio.consultarDetalle(id));
        assertEquals(2, detalle.fallas().size());
        assertEquals(porConfirmar, detalle.fallaUnicaId());
        assertTrue(detalle.fallas().stream().anyMatch(falla -> falla.id().equals(porDescartar) && falla.estado().name().equals("DESCARTADA")));
        assertEquals(tipoFallaId, jdbcTemplate.queryForObject("SELECT tipo_falla_id FROM falla WHERE falla_id = ?", Integer.class, porConfirmar));
    }

    @Test
    void renderizaElFormularioWebSinTextoDeIdentidadDemostracion() throws Exception {
        mockMvc.perform(get("/incidencias/nueva"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Registrar incidencia")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Revisa antes de guardar")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Incidencias recientes")))
                .andExpect(content().string(containsString("Buscar equipo")))
                .andExpect(content().string(containsString("/api/computadoras/buscar")))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Sin autenticación"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("identidad de demostración"))));
    }

    @Test
    void registraLaIncidenciaConUsuarioFijadoPorElServidor() throws Exception {
        mockMvc.perform(post("/incidencias")
                        .with(csrf())
                        .with(user(reportante.getCorreo()).authorities(new SimpleGrantedAuthority("ROLE_Docente")))
                        .param("codigoQr", computadora.getCodigoQr())
                        .param("descripcion", "La pantalla no enciende.")
                        .param("tipoFallaId", tipoFallaPredeterminado().getId().toString())
                        .param("usuarioId", "9999"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/incidencias"));

        List<Incidencia> guardadas = incidencias.findAll();
        assertEquals(1, guardadas.size());
        assertEquals(reportante.getId(), guardadas.getFirst().getUsuario().getId());
    }

    @Test
    void mantieneElFormularioYValidaLosCamposObligatorios() throws Exception {
        mockMvc.perform(post("/incidencias")
                        .with(csrf())
                        .param("codigoQr", " ")
                        .param("descripcion", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Ingresa el código QR del equipo.")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("La descripción de la incidencia es obligatoria.")));
    }

    @Test
    void paginaIncidenciasSinDuplicadosConDesempatePorId() {
        guardarIncidencias(11);

        Page<IncidenciaRegistradaDto> primera = servicio.consultarIncidencias(PageRequest.of(0, 10));
        Page<IncidenciaRegistradaDto> ultima = servicio.consultarIncidencias(PageRequest.of(1, 10));
        Page<IncidenciaRegistradaDto> vacia = servicio.consultarIncidencias(PageRequest.of(2, 10));

        assertEquals(11, primera.getTotalElements());
        assertEquals(10, primera.getNumberOfElements());
        assertEquals(1, ultima.getNumberOfElements());
        assertTrue(ultima.isLast());
        assertTrue(vacia.isEmpty());
        List<Integer> idsPagina = Stream.concat(
                primera.getContent().stream(),
                ultima.getContent().stream())
                .map(IncidenciaRegistradaDto::id)
                .toList();

        assertEquals(11, new HashSet<>(idsPagina).size());
        assertTrue(primera.getContent().getFirst().id() > primera.getContent().getLast().id());
        assertTrue(primera.getContent().getLast().id() > ultima.getContent().getFirst().id());
    }

    @Test
    void limitaElTamanoSolicitadoParaMantenerConsultasAcotadas() {
        guardarIncidencias(11);

        Page<IncidenciaRegistradaDto> pagina = servicio.consultarIncidencias(PageRequest.of(0, 1_000));
        Page<IncidenciaRegistradaDto> paginaSinLimite = servicio.consultarIncidencias(Pageable.unpaged());

        assertEquals(100, pagina.getSize());
        assertEquals(11, pagina.getNumberOfElements());
        assertEquals(11, pagina.getTotalElements());
        assertEquals(100, paginaSinLimite.getSize());
        assertEquals(11, paginaSinLimite.getNumberOfElements());
    }

    @Test
    void mantieneElFormularioCuandoElCodigoQrNoExiste() throws Exception {
        mockMvc.perform(post("/incidencias")
                        .with(csrf())
                        .param("codigoQr", "QR-INEXISTENTE")
                        .param("descripcion", "La computadora no inicia.")
                        .param("tipoFallaId", tipoFallaPredeterminado().getId().toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "No existe una computadora con ese código QR.")))
                .andExpect(content().string(containsString("La computadora no inicia.")));

        assertEquals(0, incidencias.count());
    }

    @Test
    void administracionEditaUnaIncidenciaSinModificarElDiagnosticoTecnico() throws Exception {
        var clasificaciones = tiposFalla.findAll();
        Integer diagnostico = clasificaciones.getFirst().getId();
        Integer clasificacionNueva = clasificaciones.get(1).getId();
        Integer id = registrarIncidencia(computadora.getCodigoQr(), "Descripción inicial.", diagnostico).id();
        confirmarFalla(id, diagnostico);
        String detalle = "/incidencias/" + id;
        var administrador = user("admin-test@trazalab.local").authorities(new SimpleGrantedAuthority("ROLE_Administrador"));

        mockMvc.perform(get(detalle).with(administrador))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"" + detalle + "/editar\"")))
                .andExpect(content().string(containsString("Editar incidencia")));
        mockMvc.perform(get(detalle + "/editar").with(administrador))
                .andExpect(status().isOk())
                .andExpect(resultado -> assertTrue(HtmlUtils.htmlUnescape(resultado.getResponse().getContentAsString())
                        .contains("Descripción inicial.")));
        mockMvc.perform(post(detalle + "/editar").with(administrador).with(csrf())
                        .param("descripcion", "Descripción revisada.")
                        .param("estado", "ATENDIDA")
                        .param("tipoFallaId", clasificacionNueva.toString()))
                .andExpect(redirectedUrl(detalle))
                .andExpect(flash().attribute("mensajeExito", "Incidencia actualizada."));

        incidencias.flush();
        Incidencia actualizada = incidencias.findById(id).orElseThrow();
        assertEquals("Descripción revisada.", actualizada.getDescripcion());
        assertEquals(EstadoIncidencia.ATENDIDA, actualizada.getEstado());
        assertEquals(clasificacionNueva, actualizada.getClasificacionReportada().getId());
        assertEquals(reportante.getId(), actualizada.getUsuario().getId());
        assertEquals(diagnostico, jdbcTemplate.queryForObject(
                "SELECT tipo_falla_id FROM falla WHERE incidencia_id = ?", Integer.class, id));
    }

    @Test
    void muestraLosErroresDeEdicionEnSusCamposYRestringeElCambioAlPersonalAutorizado() throws Exception {
        Integer id = registrarConClasificacionPredeterminada("Descripción inicial.").id();
        String ruta = "/incidencias/" + id + "/editar";
        var administrador = user("admin-test@trazalab.local").authorities(new SimpleGrantedAuthority("ROLE_Administrador"));
        var docente = user(reportante.getCorreo()).authorities(new SimpleGrantedAuthority("ROLE_Docente"));
        mockMvc.perform(get(ruta).with(docente)).andExpect(status().isForbidden());
        mockMvc.perform(post(ruta).with(docente).with(csrf())).andExpect(status().isForbidden());
        mockMvc.perform(post(ruta).with(administrador).with(csrf())
                        .param("descripcion", " ")
                        .param("estado", "NUEVA"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Describe lo observado.")))
                .andExpect(content().string(containsString("Selecciona un estado de la lista.")));
        mockMvc.perform(post(ruta).with(administrador).with(csrf())
                        .param("descripcion", "Borrador conservado.")
                        .param("estado", "REGISTRADA")
                        .param("tipoFallaId", String.valueOf(Integer.MAX_VALUE)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Selecciona una clasificación del catálogo.")))
                .andExpect(content().string(containsString("Borrador conservado.")));
        mockMvc.perform(post(ruta).with(administrador).with(csrf())
                        .param("descripcion", "Intento de cierre por edición.")
                        .param("estado", "CERRADA"))
                .andExpect(content().string(containsString("Para cerrar la incidencia, registra el diagnóstico o el mantenimiento asociado.")));
        assertEquals(EstadoIncidencia.REGISTRADA, incidencias.findById(id).orElseThrow().getEstado());
    }

    @Test
    void filtraElHistorialDeIncidenciasAntesDePaginar() throws Exception {
        guardarIncidencias(26);
        var equipoAnterior = computadoras.findByCodigoQrIgnoreCase("QR-LEGACY-001").orElseThrow();
        incidencias.saveAndFlush(new Incidencia(equipoAnterior, reportante, "Hallazgo anterior.",
                Instant.parse("2026-11-04T12:00:00Z"), EstadoIncidencia.ATENDIDA, tipoFallaPredeterminado()));

        mockMvc.perform(get("/incidencias"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Hallazgo anterior."))));
        for (String criterio : List.of("QR-LEGACY", "serie-legacy", "Dell", "OptiPlex")) {
            mockMvc.perform(get("/incidencias/resultados").param("equipo", criterio).param("estado", "ATENDIDA"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("data-historial-resultados")))
                    .andExpect(content().string(containsString("data-total=\"1\"")))
                    .andExpect(content().string(containsString("Hallazgo anterior.")))
                    .andExpect(content().string(not(containsString("<html"))));
        }
        mockMvc.perform(get("/incidencias/resultados").param("equipo", "OptiPlex").param("estado", "CERRADA"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Sin coincidencias")));
    }
}
