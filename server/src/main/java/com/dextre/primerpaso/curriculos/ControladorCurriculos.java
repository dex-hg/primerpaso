package com.dextre.primerpaso.curriculos;

import java.io.IOException;
import java.util.List;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.dextre.primerpaso.curriculos.DatosCurriculos.Resumen;
import com.dextre.primerpaso.curriculos.DatosCurriculos.Disponible;
import com.dextre.primerpaso.sesion.DatosSesion.UsuarioSesion;
import com.dextre.primerpaso.sesion.AccesoSesion;

import jakarta.servlet.http.HttpServletRequest;

@RestController
public class ControladorCurriculos {

    private final ServicioCurriculos servicio;
    private final AccesoSesion acceso;

    public ControladorCurriculos(ServicioCurriculos servicio, AccesoSesion acceso) {
        this.servicio = servicio;
        this.acceso = acceso;
    }

    @GetMapping("/api/curriculos")
    public ResponseEntity<List<Disponible>> listar(@RequestAttribute("usuarioSesion") UsuarioSesion usuario) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(servicio.listar(usuario));
    }

    @PostMapping(value = "/api/curriculos", consumes = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<Resumen> subir(@RequestAttribute("usuarioSesion") UsuarioSesion usuario,
            HttpServletRequest solicitud) throws IOException {
        acceso.comprobarToken(solicitud.getSession(false), solicitud.getHeader("X-CSRF-Token"));
        byte[] contenido = solicitud.getInputStream().readNBytes(DatosCurriculos.MAXIMO_BYTES + 1);
        if (contenido.length > DatosCurriculos.MAXIMO_BYTES) {
            throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, "El PDF debe pesar como máximo 2 MiB.");
        }
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(servicio.subir(usuario, contenido));
    }

    @GetMapping("/api/curriculos/{id}")
    public ResponseEntity<Resumen> consultarPropio(@RequestAttribute("usuarioSesion") UsuarioSesion usuario,
            @PathVariable long id) {
        return metadatos(servicio.consultar(usuario, id, false));
    }

    @GetMapping("/api/postulaciones/{id}/curriculo")
    public ResponseEntity<Resumen> consultarPostulacion(@RequestAttribute("usuarioSesion") UsuarioSesion usuario,
            @PathVariable long id) {
        return metadatos(servicio.consultar(usuario, id, true));
    }

    @GetMapping("/api/curriculos/{id}/paginas/{pagina}")
    public ResponseEntity<byte[]> paginaPropia(@RequestAttribute("usuarioSesion") UsuarioSesion usuario,
            @PathVariable long id, @PathVariable int pagina) {
        return imagen(servicio.leerPagina(usuario, id, false, pagina));
    }

    @GetMapping("/api/postulaciones/{id}/curriculo/paginas/{pagina}")
    public ResponseEntity<byte[]> paginaPostulacion(@RequestAttribute("usuarioSesion") UsuarioSesion usuario,
            @PathVariable long id, @PathVariable int pagina) {
        return imagen(servicio.leerPagina(usuario, id, true, pagina));
    }

    @GetMapping("/api/curriculos/{id}/pdf")
    public ResponseEntity<byte[]> pdfPropio(@RequestAttribute("usuarioSesion") UsuarioSesion usuario, @PathVariable long id) {
        return pdf(servicio.leerPdf(usuario, id, false));
    }

    @GetMapping("/api/postulaciones/{id}/curriculo/pdf")
    public ResponseEntity<byte[]> pdfPostulacion(@RequestAttribute("usuarioSesion") UsuarioSesion usuario, @PathVariable long id) {
        return pdf(servicio.leerPdf(usuario, id, true));
    }

    @DeleteMapping("/api/curriculos/{id}")
    public ResponseEntity<Void> borrar(@RequestAttribute("usuarioSesion") UsuarioSesion usuario, @PathVariable long id,
            HttpServletRequest solicitud) {
        acceso.comprobarToken(solicitud.getSession(false), solicitud.getHeader("X-CSRF-Token"));
        servicio.borrar(usuario, id);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private ResponseEntity<Resumen> metadatos(Resumen resumen) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(resumen);
    }

    private ResponseEntity<byte[]> imagen(byte[] contenido) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_JPEG)
                .header("Cross-Origin-Resource-Policy", "same-origin").contentLength(contenido.length).body(contenido);
    }

    private ResponseEntity<byte[]> pdf(byte[] contenido) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"CV.pdf\"")
                .header("Cross-Origin-Resource-Policy", "same-origin").contentLength(contenido.length).body(contenido);
    }
}
