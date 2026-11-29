package com.dextre.primerpaso.curriculos;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.jar.JarFile;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import com.dextre.primerpaso.curriculos.DatosCurriculos.Documento;

@Component
public class AislamientoPdf {

    private static final Logger REGISTRO = LoggerFactory.getLogger(AislamientoPdf.class);
    private final Duration plazo;

    public AislamientoPdf() {
        this(Duration.ofSeconds(20));
    }

    AislamientoPdf(Duration plazo) {
        this.plazo = plazo;
    }

    public Documento limpiar(byte[] entrada) {
        if (entrada == null || entrada.length < 8 || entrada.length > DatosCurriculos.MAXIMO_BYTES
                || !new String(entrada, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-")) {
            throw invalido();
        }
        Path directorio = null;
        Process proceso = null;
        FutureTask<Void> envio = null;
        try {
            directorio = crearDirectorio();
            ProcessBuilder constructor = new ProcessBuilder(comando(directorio));
            constructor.directory(directorio.toFile());
            Map<String, String> entorno = constructor.environment();
            String sistemaWindows = entorno.get("SystemRoot");
            entorno.clear();
            if (sistemaWindows != null) entorno.put("SystemRoot", sistemaWindows);
            entorno.put("TEMP", directorio.toString());
            entorno.put("TMP", directorio.toString());
            constructor.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            constructor.redirectError(ProcessBuilder.Redirect.DISCARD);
            long vencimiento = System.nanoTime() + plazo.toNanos();
            proceso = constructor.start();
            envio = enviarEntrada(proceso, entrada);
            if (!proceso.waitFor(Math.max(0, vencimiento - System.nanoTime()), TimeUnit.NANOSECONDS)) {
                throw new TimeoutException();
            }
            if (proceso.exitValue() != 0) throw invalido();
            envio.get(Math.max(0, vencimiento - System.nanoTime()), TimeUnit.NANOSECONDS);
            int paginas = Integer.parseInt(Files.readString(directorio.resolve("paginas.txt")));
            if (paginas < 1 || paginas > DatosCurriculos.MAXIMO_PAGINAS) throw invalido();
            List<byte[]> imagenes = new ArrayList<>();
            long total = 0;
            for (int pagina = 1; pagina <= paginas; pagina++) {
                byte[] imagen = leerLimitado(directorio.resolve("pagina-" + pagina + ".jpg"), DatosCurriculos.MAXIMO_BYTES);
                total += imagen.length;
                if (total > DatosCurriculos.MAXIMO_BYTES) throw invalido();
                imagenes.add(imagen);
            }
            String texto = new String(leerLimitado(directorio.resolve("texto.txt"), 160000), StandardCharsets.UTF_8);
            return new Documento(leerLimitado(directorio.resolve("salida.pdf"), DatosCurriculos.MAXIMO_BYTES), imagenes, texto);
        } catch (TimeoutException excepcion) {
            REGISTRO.warn("El procesador de CV superó el plazo de {} ms.", plazo.toMillis());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "El procesamiento del PDF tardó demasiado. Inténtalo de nuevo en unos segundos.");
        } catch (InterruptedException excepcion) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "El procesamiento se interrumpió. Reinténtalo.");
        } catch (IOException | NumberFormatException | ExecutionException excepcion) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "No se pudo procesar el CV. Reinténtalo más tarde.");
        } finally {
            if (proceso != null && proceso.isAlive()) {
                proceso.destroyForcibly();
                try {
                    proceso.waitFor(3, TimeUnit.SECONDS);
                } catch (InterruptedException excepcion) {
                    Thread.currentThread().interrupt();
                }
            }
            if (envio != null) envio.cancel(true);
            borrarTemporal(directorio);
        }
    }

    private FutureTask<Void> enviarEntrada(Process proceso, byte[] entrada) {
        FutureTask<Void> envio = new FutureTask<>(() -> {
            try (var canal = proceso.getOutputStream()) {
                canal.write(entrada);
            }
            return null;
        });
        // La tubería puede bloquearse mientras arranca el hijo. Su escritura también vence con el proceso.
        Thread.startVirtualThread(envio);
        return envio;
    }

    private Path crearDirectorio() throws IOException {
        if (System.getProperty("os.name").startsWith("Windows")) return Files.createTempDirectory("primerpaso-cv-");
        return Files.createTempDirectory("primerpaso-cv-", PosixFilePermissions.asFileAttribute(
                PosixFilePermissions.fromString("rwx------")));
    }

    private List<String> comando(Path directorio) throws IOException {
        String nombreJava = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
        String rutaClases = System.getProperty("java.class.path");
        // Absolutizar antes de cambiar el directorio de trabajo del hijo.
        String[] entradas = rutaClases.split(java.util.regex.Pattern.quote(java.io.File.pathSeparator));
        for (int indice = 0; indice < entradas.length; indice++) entradas[indice] = Path.of(entradas[indice]).toAbsolutePath().toString();
        rutaClases = String.join(java.io.File.pathSeparator, entradas);
        List<String> argumentos = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", nombreJava).toString(),
                "-Xms16m", "-Xmx96m", "-Xss512k", "-XX:MaxMetaspaceSize=64m", "-XX:MaxDirectMemorySize=8m",
                "-XX:ActiveProcessorCount=1", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1",
                "-XX:+ExitOnOutOfMemoryError",
                "-XX:-CreateCoredumpOnCrash", "-XX:ErrorFile=" + (nombreJava.endsWith(".exe") ? "NUL" : "/dev/null"),
                "-Djava.awt.headless=true", "-Djava.io.tmpdir=" + directorio,
                "-Dloader.main=" + ProcesadorPdf.class.getName(), "-cp", rutaClases));
        boolean empaquetado = false;
        if (entradas.length == 1 && entradas[0].endsWith(".jar")) {
            try (JarFile archivo = new JarFile(entradas[0])) {
                empaquetado = archivo.getEntry("org/springframework/boot/loader/launch/PropertiesLauncher.class") != null;
            }
        }
        argumentos.add(empaquetado ? "org.springframework.boot.loader.launch.PropertiesLauncher" : ProcesadorPdf.class.getName());
        argumentos.add(directorio.toString());
        return argumentos;
    }

    private byte[] leerLimitado(Path ruta, int maximo) throws IOException {
        try (var entrada = Files.newInputStream(ruta)) {
            byte[] datos = entrada.readNBytes(maximo + 1);
            if (datos.length > maximo) throw invalido();
            return datos;
        }
    }

    private void borrarTemporal(Path directorio) {
        if (directorio == null) return;
        try (var archivos = Files.list(directorio)) {
            for (Path archivo : archivos.toList()) Files.deleteIfExists(archivo);
            Files.deleteIfExists(directorio);
        } catch (IOException excepcion) {
            // Un fallo de limpieza no convierte una carga fallida en válida.
            REGISTRO.warn("No se pudo limpiar un temporal de CV.");
        }
    }

    private ResponseStatusException invalido() {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT,
                "Adjunta un PDF válido, sin contraseña, de hasta 2 MiB y 5 páginas. Exporta una copia sencilla si falla.");
    }
}
