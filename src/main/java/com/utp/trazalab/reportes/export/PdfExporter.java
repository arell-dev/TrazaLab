package com.utp.trazalab.reportes.export;

import com.utp.trazalab.reportes.dto.FallaRecurrenteDto;
import com.utp.trazalab.reportes.dto.InformeTecnicoDto;
import com.utp.trazalab.reportes.dto.InformeTecnicoDto.Barra;
import com.utp.trazalab.reportes.dto.InformeTecnicoDto.IncidenciaInforme;
import com.utp.trazalab.reportes.dto.InformeTecnicoDto.MantenimientoInforme;
import com.utp.trazalab.reportes.dto.InformeTecnicoDto.Preventivo;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.stereotype.Component;

@Component
public class PdfExporter {
    private static final PDType1Font FUENTE = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    private static final PDType1Font FUENTE_NEGRITA = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter FECHA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    public byte[] exportar(List<FallaRecurrenteDto> recurrencias, LocalDate desde, LocalDate hasta) {
        try (PDDocument documento = new PDDocument(IOUtils.createTempFileOnlyStreamCache());
                ByteArrayOutputStream salida = new ByteArrayOutputStream()) {
            documento.getDocumentInformation().setTitle("TrazaLab - Fallas recurrentes");
            documento.getDocumentInformation().setAuthor("TrazaLab");
            float ancho = PDRectangle.A4.getWidth();
            float alto = PDRectangle.A4.getHeight();
            PDPage pagina = new PDPage(PDRectangle.A4);
            documento.addPage(pagina);
            PDPageContentStream contenido = new PDPageContentStream(documento, pagina);
            float y = escribirEncabezado(contenido, alto, desde, hasta, false);

            for (FallaRecurrenteDto falla : recurrencias) {
                String fila = falla.codigoQr() + " / " + falla.numeroSerie() + " | "
                        + falla.categoria() + ": " + falla.tipoFalla() + " | "
                        + falla.frecuencia() + " | " + falla.ultimaIdentificacion();
                List<String> lineas = envolver(normalizarPdf(fila), FUENTE, 7.5f, ancho - 80);
                for (String linea : lineas) {
                    if (y < 45) {
                        contenido.close();
                        pagina = new PDPage(PDRectangle.A4);
                        documento.addPage(pagina);
                        contenido = new PDPageContentStream(documento, pagina);
                        y = escribirEncabezado(contenido, alto, desde, hasta, true);
                    }
                    escribir(contenido, linea, 40, y, FUENTE, 7.5f);
                    y -= 13;
                }
                y -= 3;
            }
            if (recurrencias.isEmpty()) {
                escribir(contenido, "No se encontraron fallas recurrentes para los filtros indicados.", 40, y, FUENTE, 9);
            }
            contenido.close();
            documento.save(salida);
            return salida.toByteArray();
        } catch (IOException error) {
            throw new IllegalStateException("No se pudo generar el PDF de recurrencias.", error);
        }
    }

    public byte[] exportarInforme(InformeTecnicoDto informe, List<FallaRecurrenteDto> recurrencias, LocalDate desde, LocalDate hasta, String codigoQr, String tipoFalla) {
        String periodo = "Periodo: " + FECHA.format(desde) + " a " + FECHA.format(hasta);
        try (PDDocument documento = new PDDocument(IOUtils.createTempFileOnlyStreamCache());
                ByteArrayOutputStream salida = new ByteArrayOutputStream()) {
            documento.getDocumentInformation().setTitle("TrazaLab - Informe técnico");
            documento.getDocumentInformation().setAuthor("TrazaLab");

            try (InformePdf pdf = new InformePdf(documento, periodo)) {
                pdf.parrafo("Equipo: " + filtro(codigoQr, "Todos los equipos"));
                pdf.parrafo("Filtro de fallas y recurrencias: " + filtro(tipoFalla, "Todos los tipos"));
                pdf.resumen(informe);
                pdf.graficos(
                        new Grafico("Incidencias por estado", informe.incidenciasPorEstado(), "Sin incidencias en el periodo."),
                        new Grafico("Causas diagnosticadas", informe.causas(), "Sin causas diagnosticadas en el periodo."));
                pdf.graficos(
                        new Grafico("Fallas confirmadas por categoría", informe.fallasPorCategoria(), "Sin fallas confirmadas con estos filtros."),
                        new Grafico("Mantenimientos por tipo", informe.mantenimientosPorTipo(), "Sin mantenimientos en el periodo."));

                pdf.seccion("Hallazgos y recomendaciones");
                if (informe.recomendaciones().isEmpty()) {
                    pdf.parrafo("Sin hallazgos que requieran seguimiento con estos filtros.");
                }
                for (String recomendacion : informe.recomendaciones()) {
                    pdf.parrafo("· " + recomendacion);
                }

                escribirSeguimiento(pdf, informe, recurrencias);
                escribirIncidencias(pdf, informe.incidencias());
                if (informe.detalleMantenimientos()) {
                    escribirMantenimientos(pdf, informe.mantenimientos());
                }
            }
            documento.save(salida);
            return salida.toByteArray();
        } catch (IOException error) {
            throw new IllegalStateException("No se pudo generar el informe técnico en PDF.", error);
        }
    }

    private void escribirSeguimiento(InformePdf pdf, InformeTecnicoDto informe, List<FallaRecurrenteDto> recurrencias) throws IOException {
        pdf.tabla("Equipos a priorizar", "Ordenados por incidencias abiertas y total del periodo.", "Sin equipos con incidencias en el periodo.",
                List.of(new Columna("Equipo", 32), new Columna("Aula", 28), new Columna("Incidencias", 20, true), new Columna("Pendientes", 20, true)),
                informe.equiposPrioritarios(), equipo -> List.of(equipo.codigoQr(), equipo.aula(), Long.toString(equipo.incidencias()), Long.toString(equipo.pendientes())));

        pdf.tabla("Fallas recurrentes", "Dos o más fallas confirmadas del mismo tipo por equipo dentro del periodo.", "Sin fallas recurrentes con estos filtros.",
                List.of(new Columna("Equipo y serie", 29), new Columna("Categoría y tipo", 36), new Columna("Casos", 12, true), new Columna("Último registro", 23)),
                recurrencias, falla -> List.of(falla.codigoQr() + "\n" + falla.numeroSerie(), falla.categoria() + "\n" + falla.tipoFalla(),
                        Long.toString(falla.frecuencia()), FECHA_HORA.format(falla.ultimaIdentificacion())));

        pdf.tabla("Fallas sin correctivo vinculado", "Seguimiento al cierre del periodo.", "Sin fallas pendientes de vincular a un correctivo.",
                List.of(new Columna("Equipo", 25), new Columna("Tipo de falla", 29), new Columna("Fecha", 23), new Columna("Referencias", 23)),
                informe.pendientesCorrectivo(), falla -> List.of(falla.codigoQr(), falla.tipo(), FECHA_HORA.format(falla.fecha()),
                        "Falla " + falla.id() + "\nIncidencia " + falla.incidenciaId()));

        pdf.tabla("Último mantenimiento preventivo por equipo", "Días transcurridos hasta el cierre del periodo.", "Sin equipos para los filtros seleccionados.",
                List.of(new Columna("Equipo", 26), new Columna("Aula", 23), new Columna("Último preventivo", 35), new Columna("Días", 16, true)),
                informe.preventivos(), this::filaPreventivo);
    }

    private List<String> filaPreventivo(Preventivo preventivo) {
        String ultimo = preventivo.ultimoPreventivo() == null ? "Sin preventivo registrado" : FECHA_HORA.format(preventivo.ultimoPreventivo());
        String dias = preventivo.dias() == null ? "-" : Long.toString(preventivo.dias());
        return List.of(preventivo.codigoQr(), preventivo.aula(), ultimo, dias);
    }

    private void escribirIncidencias(InformePdf pdf, List<IncidenciaInforme> incidencias) throws IOException {
        pdf.tabla("Detalle de incidencias y diagnósticos", null, "Sin incidencias en el periodo.",
                List.of(new Columna("Equipo e ID", 19), new Columna("Fecha y estado", 19), new Columna("Reporte", 28), new Columna("Diagnóstico y acción", 34)),
                incidencias, incidencia -> {
            List<String> detalles = new ArrayList<>();
            agregarCampo(detalles, "Causa", incidencia.causa());
            agregarCampo(detalles, "Resultado del diagnóstico", incidencia.resultado());
            agregarCampo(detalles, "Acción documentada", incidencia.accion());
            String estado = incidencia.estado() + (incidencia.archivada() ? "\nArchivada" : "");
            return List.of(incidencia.codigoQr() + "\nIncidencia " + incidencia.id(),
                    FECHA_HORA.format(incidencia.fecha()) + "\n" + estado, incidencia.descripcion(), detalles.isEmpty() ? "-" : String.join("\n", detalles));
        });
    }

    private void escribirMantenimientos(InformePdf pdf, List<MantenimientoInforme> mantenimientos) throws IOException {
        pdf.tabla("Detalle de mantenimientos y componentes", null, "Sin mantenimientos en el periodo.",
                List.of(new Columna("Equipo e ID", 19), new Columna("Fecha y tipo", 19), new Columna("Trabajo y vínculos", 33), new Columna("Componentes", 29)),
                mantenimientos, mantenimiento -> {
            List<String> detalles = new ArrayList<>();
            detalles.add(mantenimiento.trabajo());
            if (mantenimiento.incidenciaId() != null) {
                detalles.add("Incidencia vinculada: " + mantenimiento.incidenciaId());
            }
            if (mantenimiento.fallaId() != null) {
                detalles.add("Falla vinculada: " + mantenimiento.fallaId());
            }
            return List.of(mantenimiento.codigoQr() + "\nMantenimiento " + mantenimiento.id(),
                    FECHA_HORA.format(mantenimiento.fecha()) + "\n" + mantenimiento.tipo(), String.join("\n", detalles), filtro(mantenimiento.componentes(), "-"));
        });
    }

    private void agregarCampo(List<String> detalles, String etiqueta, String valor) {
        if (valor != null && !valor.isBlank()) {
            detalles.add(etiqueta + ": " + valor);
        }
    }

    private String filtro(String valor, String predeterminado) {
        return valor == null || valor.isBlank() ? predeterminado : valor.trim();
    }

    private record Columna(String etiqueta, int porcentaje, boolean derecha) {
        Columna(String etiqueta, int porcentaje) {
            this(etiqueta, porcentaje, false);
        }
    }

    private record Grafico(String titulo, List<Barra> datos, String vacio) {
    }


    private String normalizarPdf(String texto) {
        return Normalizer.normalize(texto, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replaceAll("[^\\u0020-\\u007E]", "?");
    }

    private float escribirEncabezado(PDPageContentStream contenido, float alto, LocalDate desde, LocalDate hasta, boolean continuacion) throws IOException {
        float y = alto - 48;
        String titulo = continuacion
                ? "TrazaLab | Fallas recurrentes (continuacion)"
                : "TrazaLab | Fallas recurrentes";
        escribir(contenido, titulo, 40, y, FUENTE_NEGRITA, 14);
        y -= 18;
        escribir(contenido, "Periodo: " + desde + " a " + hasta + " | Criterio: dos o mas fallas del mismo tipo por equipo", 40, y, FUENTE, 8);
        y -= 24;
        escribir(contenido, "Equipo / serie | Categoria y tipo | Casos | Ultima fecha", 40, y, FUENTE_NEGRITA, 8);
        return y - 14;
    }

    private static List<String> envolver(String texto, PDType1Font fuente, float tamano, float anchoMaximo) throws IOException {
        List<String> lineas = new ArrayList<>();
        StringBuilder linea = new StringBuilder();

        for (String palabra : texto.split("\\s+")) {
            String candidata = linea.isEmpty() ? palabra : linea + " " + palabra;
            if (anchoTexto(candidata, fuente, tamano) <= anchoMaximo) {
                linea.setLength(0);
                linea.append(candidata);
                continue;
            }

            if (!linea.isEmpty()) {
                lineas.add(linea.toString());
                linea.setLength(0);
            }

            StringBuilder fragmento = new StringBuilder();
            for (int indice = 0; indice < palabra.length(); indice++) {
                String candidato = fragmento.toString() + palabra.charAt(indice);
                if (!fragmento.isEmpty() && anchoTexto(candidato, fuente, tamano) > anchoMaximo) {
                    lineas.add(fragmento.toString());
                    fragmento.setLength(0);
                }
                fragmento.append(palabra.charAt(indice));
            }
            linea.append(fragmento);
        }

        if (!linea.isEmpty()) {
            lineas.add(linea.toString());
        }
        return lineas;
    }

    private static float anchoTexto(String texto, PDType1Font fuente, float tamano) throws IOException {
        return fuente.getStringWidth(texto) * tamano / 1000;
    }

    private static void escribir(PDPageContentStream contenido, String texto, float x, float y, PDType1Font fuente, float tamano) throws IOException {
        contenido.beginText();
        contenido.setFont(fuente, tamano);
        contenido.newLineAtOffset(x, y);
        contenido.showText(texto);
        contenido.endText();
    }

    private static class InformePdf implements AutoCloseable {
        private static final Color ACENTO = new Color(181, 13, 48);
        private static final Color TINTA = new Color(28, 27, 27);
        private static final Color TINTA_SECUNDARIA = new Color(91, 64, 64);
        private static final Color SUPERFICIE = new Color(246, 243, 242);
        private static final Color PRIMARIO_SUAVE = new Color(248, 233, 237);
        private static final Color FILA_ALTERNA = new Color(250, 247, 248);
        private static final Color BORDE = new Color(229, 231, 235);
        private static final List<Color> COLORES = List.of(ACENTO, new Color(37, 99, 235), new Color(5, 150, 105),
                new Color(217, 119, 6), TINTA_SECUNDARIA, new Color(6, 24, 62));
        private static final float MARGEN = 40;
        private static final float ANCHO = PDRectangle.A4.getWidth() - MARGEN * 2;
        private static final float ALTO = PDRectangle.A4.getHeight();
        private static final float LIMITE_INFERIOR = 56;
        private static final float INICIO_CONTINUACION = ALTO - 88;
        private static final float CUERPO = 10;
        private static final float INTERLINEADO = 14;
        private static final float ALTO_SECCION = 31;
        private static final float ALTO_CABECERA_TABLA = 25;
        private static final float MARGEN_CELDA = 7;
        private static final float FUENTE_CELDA = 9;
        private static final float INTERLINEADO_CELDA = 12;
        private static final float SEPARACION_GRAFICOS = 12;
        private static final float RADIO_GRAFICO = 35;
        private static final float FUENTE_LEYENDA = 8.5f;
        private static final float INTERLINEADO_LEYENDA = 11;

        private final PDDocument documento;
        private final String periodo;
        private PDPageContentStream contenido;
        private float y;

        InformePdf(PDDocument documento, String periodo) throws IOException {
            this.documento = documento;
            this.periodo = periodo;
            nuevaPagina();
        }

        private void nuevaPagina() throws IOException {
            close();
            PDPage pagina = new PDPage(PDRectangle.A4);
            documento.addPage(pagina);
            contenido = new PDPageContentStream(documento, pagina);
            boolean primera = documento.getNumberOfPages() == 1;
            try {
                texto("TrazaLab", MARGEN, ALTO - 44, FUENTE_NEGRITA, 10, ACENTO);
                if (primera) {
                    texto("Informe técnico de laboratorio", MARGEN, ALTO - 70, FUENTE_NEGRITA, 22, TINTA);
                }
                y = primera ? ALTO - 89 : ALTO - 60;
                texto(periodo, MARGEN, y, FUENTE, 9, TINTA_SECUNDARIA);
                rectangulo(MARGEN, y - 11, ANCHO, 1, SUPERFICIE);
                y -= 28;
                String numero = "Página " + documento.getNumberOfPages();
                texto(numero, MARGEN + ANCHO - anchoTexto(numero, FUENTE, 8), 30, FUENTE, 8, TINTA_SECUNDARIA);
            } catch (IOException error) {
                try {
                    close();
                } catch (IOException falloCierre) {
                    error.addSuppressed(falloCierre);
                }
                throw error;
            }
        }

        private void reservar(float espacio) throws IOException {
            if (y - espacio < LIMITE_INFERIOR) {
                nuevaPagina();
            }
        }

        private void seccion(String titulo) throws IOException {
            reservar(48);
            y -= 12;
            texto(titulo, MARGEN, y, FUENTE_NEGRITA, 13, TINTA);
            y -= ALTO_SECCION - 12;
        }

        private void parrafo(String valor) throws IOException {
            for (String linea : envolver(compatible(valor), FUENTE, CUERPO, ANCHO)) {
                reservar(INTERLINEADO);
                texto(linea, MARGEN, y, FUENTE, CUERPO, TINTA);
                y -= INTERLINEADO;
            }
            y -= 3;
        }

        private void resumen(InformeTecnicoDto informe) throws IOException {
            reservar(94);
            y -= 2;
            float anchoTarjeta = (ANCHO - 2 * SEPARACION_GRAFICOS) / 3;
            totalResumen(MARGEN, anchoTarjeta, "Incidencias del periodo", informe.totalIncidencias());
            totalResumen(MARGEN + anchoTarjeta + SEPARACION_GRAFICOS, anchoTarjeta, "Fallas confirmadas", informe.totalFallasConfirmadas());
            totalResumen(MARGEN + 2 * (anchoTarjeta + SEPARACION_GRAFICOS), anchoTarjeta, "Mantenimientos ejecutados", informe.totalMantenimientos());
            y -= 65;
            parrafo("Incidencias pendientes: " + informe.incidenciasPendientes());
            if (informe.totalFallasConfirmadas() == 0) {
                parrafo("Cobertura correctiva: sin fallas confirmadas en el periodo.");
            } else {
                long cobertura = Math.round(informe.fallasConCorrectivo() * 100.0 / informe.totalFallasConfirmadas());
                parrafo("Cobertura correctiva: " + informe.fallasConCorrectivo() + " de " + informe.totalFallasConfirmadas()
                        + " (" + cobertura + " %) · Sin correctivo vinculado: " + informe.fallasSinCorrectivo());
            }
            y -= 5;
        }

        private void totalResumen(float x, float ancho, String etiqueta, long total) throws IOException {
            rectangulo(x, y - 52, ancho, 52, SUPERFICIE);
            texto(etiqueta, x + 11, y - 16, FUENTE_NEGRITA, 8.5f, TINTA_SECUNDARIA);
            texto(Long.toString(total), x + 11, y - 40, FUENTE_NEGRITA, 20, TINTA);
        }

        private void graficos(Grafico izquierdo, Grafico derecho) throws IOException {
            float anchoPanel = (ANCHO - SEPARACION_GRAFICOS) / 2;
            List<List<String>> leyendaIzquierda = prepararLeyenda(izquierdo, anchoPanel);
            List<List<String>> leyendaDerecha = prepararLeyenda(derecho, anchoPanel);
            float altoLeyenda = Math.max(altoLeyenda(leyendaIzquierda), altoLeyenda(leyendaDerecha));
            float altoPanel = 50 + Math.max(altoLeyenda, RADIO_GRAFICO * 2);
            reservar(altoPanel + SEPARACION_GRAFICOS);
            grafico(izquierdo, leyendaIzquierda, MARGEN, anchoPanel, altoPanel);
            grafico(derecho, leyendaDerecha, MARGEN + anchoPanel + SEPARACION_GRAFICOS, anchoPanel, altoPanel);
            y -= altoPanel + SEPARACION_GRAFICOS;
        }

        private List<List<String>> prepararLeyenda(Grafico grafico, float anchoPanel) throws IOException {
            List<List<String>> leyenda = new ArrayList<>();
            for (Barra barra : grafico.datos()) {
                float anchoCantidad = anchoTexto(Long.toString(barra.cantidad()), FUENTE_NEGRITA, FUENTE_LEYENDA);
                leyenda.add(envolver(compatible(barra.etiqueta()), FUENTE, FUENTE_LEYENDA, anchoPanel - 114 - anchoCantidad));
            }
            return leyenda;
        }

        private float altoLeyenda(List<List<String>> leyenda) {
            return leyenda.stream().mapToInt(fila -> Math.max(1, fila.size())).sum() * INTERLINEADO_LEYENDA + leyenda.size() * 4;
        }

        private void grafico(Grafico grafico, List<List<String>> leyenda, float x, float ancho, float alto) throws IOException {
            rectangulo(x, y - alto, ancho, alto, FILA_ALTERNA);
            texto(grafico.titulo(), x + 11, y - 18, FUENTE_NEGRITA, 11, TINTA);
            long total = grafico.datos().stream().mapToLong(Barra::cantidad).sum();
            if (total == 0) {
                texto(grafico.vacio(), x + 11, y - 38, FUENTE, FUENTE_LEYENDA, TINTA_SECUNDARIA);
                return;
            }

            float centroX = x + 11 + RADIO_GRAFICO;
            float centroY = y - 40 - RADIO_GRAFICO;
            float etiquetaY = y - 46;
            float etiquetaX = x + RADIO_GRAFICO * 2 + 29;
            double inicio = Math.PI / 2;
            for (int indice = 0; indice < grafico.datos().size(); indice++) {
                Barra barra = grafico.datos().get(indice);
                Color color = COLORES.get(indice % COLORES.size());
                double angulo = -2 * Math.PI * barra.cantidad() / total;
                if (barra.cantidad() > 0) {
                    sector(centroX, centroY, RADIO_GRAFICO, inicio, angulo, color);
                    inicio += angulo;
                }
                rectangulo(etiquetaX - 12, etiquetaY, 6, 6, color);
                escribirAlineado(Long.toString(barra.cantidad()), x + ancho - 11, etiquetaY, FUENTE_NEGRITA, FUENTE_LEYENDA, TINTA);
                for (String etiqueta : leyenda.get(indice)) {
                    texto(etiqueta, etiquetaX, etiquetaY, FUENTE, FUENTE_LEYENDA, TINTA);
                    etiquetaY -= INTERLINEADO_LEYENDA;
                }
                etiquetaY -= 4;
            }
            sector(centroX, centroY, RADIO_GRAFICO * 0.69f, 0, 2 * Math.PI, FILA_ALTERNA);
            String totalGrafico = Long.toString(total);
            float medida = Math.min(15f, 15f * (RADIO_GRAFICO * 1.2f) / anchoTexto(totalGrafico, FUENTE_NEGRITA, 15));
            float anchoTexto = anchoTexto(totalGrafico, FUENTE_NEGRITA, medida);
            texto(totalGrafico, centroX - anchoTexto / 2, centroY - medida / 3, FUENTE_NEGRITA, medida, TINTA);
        }

        private void sector(float cx, float cy, float radio, double inicio, double angulo, Color color) throws IOException {
            int segmentos = (int) Math.ceil(Math.abs(angulo) / (Math.PI / 2));
            double paso = angulo / segmentos;
            double factor = (4.0 / 3) * Math.tan(paso / 4);
            double x = cx + radio * Math.cos(inicio);
            double yInicial = cy + radio * Math.sin(inicio);
            contenido.setNonStrokingColor(color);
            contenido.moveTo(cx, cy);
            contenido.lineTo((float) x, (float) yInicial);
            for (int segmento = 0; segmento < segmentos; segmento++) {
                double finalSegmento = inicio + paso;
                double xFinal = cx + radio * Math.cos(finalSegmento);
                double yFinal = cy + radio * Math.sin(finalSegmento);
                contenido.curveTo((float) (x - factor * radio * Math.sin(inicio)), (float) (yInicial + factor * radio * Math.cos(inicio)),
                        (float) (xFinal + factor * radio * Math.sin(finalSegmento)), (float) (yFinal - factor * radio * Math.cos(finalSegmento)),
                        (float) xFinal, (float) yFinal);
                x = xFinal;
                yInicial = yFinal;
                inicio = finalSegmento;
            }
            contenido.closePath();
            contenido.fill();
        }

        private <T> void tabla(String titulo, String descripcion, String vacio, List<Columna> columnas, List<T> filas, Function<T, List<String>> valores) throws IOException {
            if (filas.isEmpty()) {
                seccion(titulo);
                parrafo(vacio);
                return;
            }

            List<List<String>> primera = prepararCeldas(columnas, valores.apply(filas.getFirst()));
            float alturaDescripcion = descripcion == null ? 0 : envolver(descripcion, FUENTE, CUERPO, ANCHO).size() * INTERLINEADO + 3;
            float alturaCabecera = ALTO_SECCION + ALTO_CABECERA_TABLA;
            float alturaMaxima = INICIO_CONTINUACION - LIMITE_INFERIOR;
            reservar(Math.min(alturaCabecera + alturaDescripcion + alturaFila(longitudFila(primera)), alturaMaxima));
            seccion(titulo);
            if (descripcion != null) {
                parrafo(descripcion);
            }
            cabeceraTabla(columnas);

            for (int indice = 0; indice < filas.size(); indice++) {
                List<List<String>> celdas = indice == 0 ? primera : prepararCeldas(columnas, valores.apply(filas.get(indice)));
                int longitud = longitudFila(celdas);
                float altoFila = alturaFila(longitud);
                if (altoFila <= alturaMaxima - alturaCabecera && y - altoFila < LIMITE_INFERIOR) {
                    continuarTabla(titulo, columnas);
                }

                int desde = 0;
                while (desde < longitud) {
                    int visibles = (int) ((y - LIMITE_INFERIOR - 2 * MARGEN_CELDA) / INTERLINEADO_CELDA);
                    if (visibles < 2 && longitud - desde > visibles) {
                        continuarTabla(titulo, columnas);
                        continue;
                    }
                    int cantidad = Math.min(visibles, longitud - desde);
                    filaTabla(columnas, celdas, desde, cantidad, indice % 2 == 1);
                    desde += cantidad;
                }
            }
            y -= 8;
        }

        private List<List<String>> prepararCeldas(List<Columna> columnas, List<String> valores) throws IOException {
            List<List<String>> celdas = new ArrayList<>();
            for (int indice = 0; indice < columnas.size(); indice++) {
                float ancho = anchoColumna(columnas.get(indice)) - 2 * MARGEN_CELDA;
                List<String> lineas = new ArrayList<>();
                for (String valor : valores.get(indice).split("\\R")) {
                    lineas.addAll(envolver(compatible(valor), FUENTE, FUENTE_CELDA, ancho));
                }
                celdas.add(lineas);
            }
            return celdas;
        }

        private int longitudFila(List<List<String>> celdas) {
            return celdas.stream().mapToInt(List::size).max().orElse(1);
        }

        private float alturaFila(int lineas) {
            return 2 * MARGEN_CELDA + lineas * INTERLINEADO_CELDA;
        }

        private void continuarTabla(String titulo, List<Columna> columnas) throws IOException {
            nuevaPagina();
            seccion(titulo + " (continuación)");
            cabeceraTabla(columnas);
        }

        private void cabeceraTabla(List<Columna> columnas) throws IOException {
            rectangulo(MARGEN, y - ALTO_CABECERA_TABLA, ANCHO, ALTO_CABECERA_TABLA, PRIMARIO_SUAVE);
            float x = MARGEN;
            for (Columna columna : columnas) {
                escribirEnCelda(columna, columna.etiqueta(), x, y - 16, FUENTE_NEGRITA, TINTA_SECUNDARIA);
                x += anchoColumna(columna);
            }
            y -= ALTO_CABECERA_TABLA;
        }

        private void filaTabla(List<Columna> columnas, List<List<String>> celdas, int desde, int cantidad, boolean alterna) throws IOException {
            float altura = alturaFila(cantidad);
            if (alterna) {
                rectangulo(MARGEN, y - altura, ANCHO, altura, FILA_ALTERNA);
            }
            float x = MARGEN;
            for (int indice = 0; indice < columnas.size(); indice++) {
                Columna columna = columnas.get(indice);
                List<String> celda = celdas.get(indice);
                float lineaY = y - MARGEN_CELDA - FUENTE_CELDA;
                if (indice == 0 && desde > 0 && celda.size() <= desde && !celda.isEmpty()) {
                    for (int linea = 0; linea < Math.min(Math.min(cantidad, celda.size()), 2); linea++) {
                        escribirEnCelda(columna, celda.get(linea), x, lineaY, FUENTE, TINTA_SECUNDARIA);
                        lineaY -= INTERLINEADO_CELDA;
                    }
                }
                for (int linea = desde; linea < Math.min(desde + cantidad, celda.size()); linea++) {
                    escribirEnCelda(columna, celda.get(linea), x, lineaY, FUENTE, TINTA);
                    lineaY -= INTERLINEADO_CELDA;
                }
                x += anchoColumna(columna);
            }
            y -= altura;
            rectangulo(MARGEN, y, ANCHO, 0.5f, BORDE);
        }

        private float anchoColumna(Columna columna) {
            return ANCHO * columna.porcentaje() / 100;
        }

        private void escribirEnCelda(Columna columna, String valor, float x, float lineaY, PDType1Font fuente, Color color) throws IOException {
            if (columna.derecha()) {
                escribirAlineado(valor, x + anchoColumna(columna) - MARGEN_CELDA, lineaY, fuente, FUENTE_CELDA, color);
            } else {
                texto(valor, x + MARGEN_CELDA, lineaY, fuente, FUENTE_CELDA, color);
            }
        }

        private void escribirAlineado(String valor, float derecha, float lineaY, PDType1Font fuente, float tamano, Color color) throws IOException {
            texto(valor, derecha - anchoTexto(valor, fuente, tamano), lineaY, fuente, tamano, color);
        }

        private String compatible(String valor) {
            return Normalizer.normalize(valor, Normalizer.Form.NFC)
                    .replaceAll("[\\p{Zs}\\s]", " ")
                    .replaceAll("[‐‑‒–—]", "-")
                    .replaceAll("[‘’]", "'")
                    .replaceAll("[“”]", "\"")
                    .replace("…", "...")
                    .replaceAll("[^\\x20-\\x7E\\u00A1-\\u00FF]", "?");
        }

        private void texto(String texto, float x, float posicion, PDType1Font fuente, float tamano, Color color) throws IOException {
            contenido.setNonStrokingColor(color);
            escribir(contenido, texto, x, posicion, fuente, tamano);
        }

        private void rectangulo(float x, float posicion, float ancho, float alto, Color color) throws IOException {
            contenido.setNonStrokingColor(color);
            contenido.addRect(x, posicion, ancho, alto);
            contenido.fill();
        }

        @Override
        public void close() throws IOException {
            if (contenido != null) {
                PDPageContentStream anterior = contenido;
                contenido = null;
                anterior.close();
            }
        }
    }
}
