package com.dextre.primerpaso.curriculos;

import java.util.List;
import java.time.Instant;

public final class DatosCurriculos {

    public static final int MAXIMO_BYTES = 2 * 1024 * 1024;
    public static final int MAXIMO_PAGINAS = 5;

    private DatosCurriculos() {
    }

    public record Resumen(long id, int paginas, long bytes, String texto) {
        @Override
        public String toString() {
            return "Resumen[CV privado]";
        }
    }

    public record Disponible(long id, int paginas, long bytes, Instant fechaCarga, boolean enUso) {
    }

    public record Documento(byte[] pdf, List<byte[]> imagenes, String texto) {
        public Documento {
            imagenes = List.copyOf(imagenes);
        }

        public long tamanioTotal() {
            return pdf.length + imagenes.stream().mapToLong(imagen -> imagen.length).sum();
        }

        @Override
        public String toString() {
            return "Documento[CV privado]";
        }
    }
}
