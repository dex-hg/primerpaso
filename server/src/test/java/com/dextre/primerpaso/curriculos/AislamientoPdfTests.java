package com.dextre.primerpaso.curriculos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionJavaScript;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class AislamientoPdfTests {

    private final AislamientoPdf aislamiento = new AislamientoPdf();

    @Test
    void permiteReintentarUnPdfDeUnaPaginaDespuesDeAgotarElPlazo() throws Exception {
        byte[] entrada = crearPdf(1, false, false, false);
        var aislamientoConPlazoBreve = new AislamientoPdf(Duration.ofMillis(1));

        assertThatThrownBy(() -> aislamientoConPlazoBreve.limpiar(entrada))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> {
                    assertThat(error.getStatusCode().value()).isEqualTo(503);
                    assertThat(error.getReason()).contains("Inténtalo de nuevo");
                });

        var documento = aislamiento.limpiar(entrada);
        assertThat(documento.imagenes()).hasSize(1);
        assertThat(documento.texto().replaceAll("\\R", "")).contains("Experiencia de prueba");
    }

    @Test
    void reconstruyePaginasYTextoSinAccionesNiObjetosDelPdfOriginal() throws Exception {
        byte[] entrada = crearPdf(2, true, false, false);
        var documento = aislamiento.limpiar(entrada);
        assertThat(documento.imagenes()).hasSize(2);
        assertThat(documento.texto()).contains("Experiencia de prueba");
        assertThat(documento.pdf().length).isLessThanOrEqualTo(DatosCurriculos.MAXIMO_BYTES);
        for (byte[] imagen : documento.imagenes()) {
            assertThat(imagen[0]).isEqualTo((byte) 0xff);
            assertThat(imagen[1]).isEqualTo((byte) 0xd8);
        }
        try (PDDocument limpio = Loader.loadPDF(documento.pdf())) {
            assertThat(limpio.getNumberOfPages()).isEqualTo(2);
            assertThat(limpio.getDocumentCatalog().getOpenAction()).isNull();
            assertThat(limpio.getDocumentCatalog().getNames()).isNull();
            assertThat(limpio.getDocumentCatalog().getAcroForm()).isNull();
            assertThat(limpio.getDocumentInformation().getAuthor()).isNull();
            for (PDPage pagina : limpio.getPages()) {
                assertThat(pagina.getAnnotations()).isEmpty();
                assertThat(pagina.getCOSObject().getDictionaryObject(COSName.AA)).isNull();
            }
        }
    }

    @Test
    void rechazaFirmasFalsasArchivosTruncadosYTamanoExcesivo() {
        for (byte[] entrada : List.of(new byte[0], "MZ falso.pdf".getBytes(StandardCharsets.US_ASCII),
                "%PDF-1.7\nno es un documento".getBytes(StandardCharsets.US_ASCII),
                new byte[DatosCurriculos.MAXIMO_BYTES + 1])) {
            assertThatThrownBy(() -> aislamiento.limpiar(entrada)).isInstanceOfSatisfying(ResponseStatusException.class,
                    error -> assertThat(error.getStatusCode().value()).isEqualTo(422));
        }
    }

    @Test
    void rechazaPdfCifradoDemasiadasPaginasYDimensionesDesproporcionadas() throws Exception {
        for (byte[] entrada : List.of(crearPdf(6, false, false, false), crearPdf(1, false, true, false),
                crearPdf(1, false, false, true))) {
            assertThatThrownBy(() -> aislamiento.limpiar(entrada)).isInstanceOfSatisfying(ResponseStatusException.class,
                    error -> assertThat(error.getStatusCode().value()).isEqualTo(422));
        }
    }

    @Test
    void aceptaElLimiteDeCincoPaginasYConservaLaOrientacion() throws Exception {
        var documento = aislamiento.limpiar(crearPdf(5, false, false, false));
        assertThat(documento.imagenes()).hasSize(5);
        try (PDDocument limpio = Loader.loadPDF(documento.pdf())) {
            assertThat(limpio.getPage(0).getMediaBox().getWidth()).isGreaterThan(limpio.getPage(0).getMediaBox().getHeight());
        }
    }

    @Test
    void contieneUnaBombaDeCompresionSinImpedirLaSiguienteCarga() throws Exception {
        byte[] entrada;
        try (PDDocument documento = new PDDocument(); ByteArrayOutputStream salida = new ByteArrayOutputStream()) {
            PDPage pagina = new PDPage(PDRectangle.A4);
            documento.addPage(pagina);
            PDStream flujo = new PDStream(documento);
            try (var contenido = flujo.createOutputStream(COSName.FLATE_DECODE)) {
                byte[] bloque = "q\n".repeat(8192).getBytes(StandardCharsets.US_ASCII);
                for (int indice = 0; indice < 1024; indice++) contenido.write(bloque);
            }
            pagina.setContents(flujo);
            documento.save(salida);
            entrada = salida.toByteArray();
        }
        assertThat(entrada.length).isLessThan(DatosCurriculos.MAXIMO_BYTES);
        long inicio = System.nanoTime();
        assertThatThrownBy(() -> aislamiento.limpiar(entrada)).isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode().value()).isEqualTo(422));
        assertThat(java.time.Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(java.time.Duration.ofSeconds(20));
        assertThat(aislamiento.limpiar(crearPdf(1, false, false, false)).imagenes()).hasSize(1);
    }

    static byte[] crearPdf(int paginas, boolean activo, boolean cifrado, boolean gigante) throws Exception {
        try (PDDocument documento = new PDDocument(); ByteArrayOutputStream salida = new ByteArrayOutputStream()) {
            for (int indice = 0; indice < paginas; indice++) {
                PDPage pagina = new PDPage(gigante ? new PDRectangle(10000, 10000) : PDRectangle.A4);
                if (indice == 0) pagina.setRotation(90);
                documento.addPage(pagina);
                try (PDPageContentStream contenido = new PDPageContentStream(documento, pagina)) {
                    contenido.beginText();
                    contenido.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 14);
                    contenido.newLineAtOffset(50, 700);
                    contenido.showText("Experiencia de prueba");
                    contenido.endText();
                }
            }
            if (activo) {
                documento.getDocumentCatalog().setOpenAction(new PDActionJavaScript("app.alert('prueba');"));
                documento.getDocumentInformation().setAuthor("Autor privado que debe desaparecer");
            }
            if (cifrado) documento.protect(new StandardProtectionPolicy("solo-prueba", "", new AccessPermission()));
            documento.save(salida);
            return salida.toByteArray();
        }
    }
}
