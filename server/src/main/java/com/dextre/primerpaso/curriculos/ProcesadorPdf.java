package com.dextre.primerpaso.curriculos;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.imageio.ImageIO;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;

/** Entrada exclusiva del subproceso: nunca se invoca dentro de la JVM de Spring. */
public final class ProcesadorPdf {

    private ProcesadorPdf() {
    }

    public static void main(String[] argumentos) {
        if (argumentos.length != 1) System.exit(2);
        try {
            byte[] entrada = System.in.readNBytes(DatosCurriculos.MAXIMO_BYTES + 1);
            if (entrada.length > DatosCurriculos.MAXIMO_BYTES) throw new IOException("PDF demasiado grande.");
            reconstruir(Path.of(argumentos[0]), entrada);
        } catch (Exception | LinkageError excepcion) {
            // No registrar texto, rutas del usuario ni detalles del PDF.
            System.exit(2);
        }
    }

    static void reconstruir(Path directorio, byte[] entrada) throws IOException {
        ImageIO.setUseCache(false);
        try (PDDocument original = Loader.loadPDF(entrada);
                PDDocument limpio = new PDDocument()) {
            int paginas = original.getNumberOfPages();
            if (original.isEncrypted() || paginas < 1 || paginas > DatosCurriculos.MAXIMO_PAGINAS) {
                throw new IOException("PDF no admitido.");
            }
            PDFRenderer renderizador = new PDFRenderer(original);
            renderizador.setSubsamplingAllowed(true);
            long totalImagenes = 0;
            for (int indice = 0; indice < paginas; indice++) {
                PDPage paginaOriginal = original.getPage(indice);
                PDRectangle caja = paginaOriginal.getCropBox();
                float ancho = caja.getWidth();
                float alto = caja.getHeight();
                float unidad = paginaOriginal.getUserUnit();
                if (!Float.isFinite(ancho) || !Float.isFinite(alto) || ancho < 10 || alto < 10
                        || ancho > 2000 || alto > 2000 || !Float.isFinite(unidad) || unidad != 1) {
                    throw new IOException("Dimensiones no admitidas.");
                }
                float escala = Math.min(1.5f, 1600f / Math.max(ancho, alto));
                BufferedImage imagen = renderizador.renderImage(indice, escala, ImageType.RGB);
                byte[] jpeg;
                try (ByteArrayOutputStream salida = new ByteArrayOutputStream()) {
                    if (!ImageIO.write(imagen, "JPEG", salida)) throw new IOException("Imagen no disponible.");
                    jpeg = salida.toByteArray();
                } finally {
                    imagen.flush();
                }
                totalImagenes += jpeg.length;
                if (totalImagenes > DatosCurriculos.MAXIMO_BYTES) throw new IOException("CV demasiado complejo.");
                Files.write(directorio.resolve("pagina-" + (indice + 1) + ".jpg"), jpeg);
                // Se crean objetos nuevos. No se copian acciones, fuentes, formularios,
                // adjuntos, enlaces, metadatos ni objetos del documento de entrada.
                var imagenPdf = JPEGFactory.createFromByteArray(limpio, jpeg);
                float anchoSalida = imagenPdf.getWidth() / escala;
                float altoSalida = imagenPdf.getHeight() / escala;
                PDPage pagina = new PDPage(new PDRectangle(anchoSalida, altoSalida));
                limpio.addPage(pagina);
                try (PDPageContentStream contenido = new PDPageContentStream(limpio, pagina)) {
                    contenido.drawImage(imagenPdf, 0, 0, anchoSalida, altoSalida);
                }
            }
            Path salidaPdf = directorio.resolve("salida.pdf");
            limpio.save(salidaPdf.toFile());
            if (Files.size(salidaPdf) > DatosCurriculos.MAXIMO_BYTES) throw new IOException("CV demasiado grande.");
            try (Writer salidaTexto = Files.newBufferedWriter(directorio.resolve("texto.txt"), StandardCharsets.UTF_8)) {
                new PDFTextStripper().writeText(original, new TextoLimitado(salidaTexto));
            }
            // El marcador se escribe al final: los resultados parciales nunca se aceptan.
            Files.writeString(directorio.resolve("paginas.txt"), Integer.toString(paginas), StandardCharsets.US_ASCII);
        }
    }

    private static final class TextoLimitado extends Writer {
        private final Writer destino;
        private int escritos;

        private TextoLimitado(Writer destino) {
            this.destino = destino;
        }

        @Override
        public void write(char[] caracteres, int inicio, int longitud) throws IOException {
            for (int indice = inicio; indice < inicio + longitud && escritos < 40000; indice++) {
                char caracter = caracteres[indice];
                if (!Character.isISOControl(caracter) || caracter == '\n' || caracter == '\t') {
                    destino.write(caracter);
                    escritos++;
                }
            }
        }

        @Override
        public void flush() throws IOException {
            destino.flush();
        }

        @Override
        public void close() throws IOException {
            destino.close();
        }
    }
}
