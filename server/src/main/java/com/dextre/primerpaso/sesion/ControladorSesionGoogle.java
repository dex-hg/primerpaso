package com.dextre.primerpaso.sesion;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.dextre.primerpaso.seguridad.LimiteInicioSesion;
import com.dextre.primerpaso.sesion.DatosSesion.CredencialGoogle;
import com.dextre.primerpaso.sesion.DatosSesion.SolicitudInicioSesion;
import com.dextre.primerpaso.sesion.DatosSesion.UsuarioSesion;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/sesion/google")
public class ControladorSesionGoogle {

    private static final String DESAFIO_ACCESO = "primerpaso.desafioGoogleAcceso";
    private static final String DESAFIO_VINCULO = "primerpaso.desafioGoogleVinculo";
    private static final String CABECERA_CSRF = "X-CSRF-Token";
    private final AutenticacionGoogle google;
    private final AccesoSesion acceso;
    private final ServicioSesion servicio;
    private final LimiteInicioSesion limite;

    public ControladorSesionGoogle(AutenticacionGoogle google, AccesoSesion acceso,
            ServicioSesion servicio, LimiteInicioSesion limite) {
        this.google = google;
        this.acceso = acceso;
        this.servicio = servicio;
        this.limite = limite;
    }

    @PostMapping("/desafio")
    public ResponseEntity<DesafiosGoogle.Respuesta> prepararAcceso(
            @RequestHeader(value = CABECERA_CSRF, required = false) String token, HttpServletRequest solicitud) {
        return emitirDesafio(comprobarSolicitud(solicitud, token), DESAFIO_ACCESO, null);
    }

    @PostMapping(path = "/acceso", consumes = "application/json")
    public ResponseEntity<UsuarioSesion> iniciarSesion(@Valid @RequestBody CredencialGoogle datos,
            @RequestHeader(value = CABECERA_CSRF, required = false) String token, HttpServletRequest solicitud) {
        HttpSession sesion = comprobarSolicitud(solicitud, token);
        var identidad = google.verificar(datos.credencial());
        DesafiosGoogle.consumir(sesion, DESAFIO_ACCESO, null, identidad.nonce());
        UsuarioSesion usuario = servicio.iniciarSesionGoogle(identidad.identificador(), datos.tipoCuenta());
        acceso.iniciarSesion(solicitud, usuario);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(usuario);
    }

    @GetMapping("/vinculo")
    public ResponseEntity<EstadoVinculoGoogle> consultarVinculo(HttpServletRequest solicitud,
            HttpServletResponse respuesta) {
        google.comprobarHabilitacion();
        UsuarioSesion usuario = acceso.consultarUsuario(solicitud, respuesta);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new EstadoVinculoGoogle(servicio.tieneGoogleVinculado(usuario.idUsuario())));
    }

    @PostMapping(path = "/vinculo/desafio", consumes = "application/json")
    public ResponseEntity<DesafiosGoogle.Respuesta> prepararVinculo(@Valid @RequestBody SolicitudDesafioVinculo datos,
            @RequestHeader(value = CABECERA_CSRF, required = false) String token, HttpServletRequest solicitud,
            HttpServletResponse respuesta) {
        HttpSession sesion = comprobarSolicitud(solicitud, token);
        UsuarioSesion usuario = acceso.consultarUsuario(solicitud, respuesta);
        var reserva = limite.reservar(usuario.correo());
        UsuarioSesion autenticado = servicio.iniciarSesion(
                new SolicitudInicioSesion(usuario.correo(), datos.contrasena(), usuario.tipoCuenta()));
        if (autenticado.idUsuario() != usuario.idUsuario()) {
            throw new AccesoNoAutorizadoException("No se pudo comprobar tu contraseña.");
        }
        limite.liberar(reserva);
        return emitirDesafio(sesion, DESAFIO_VINCULO, usuario.idUsuario());
    }

    @PostMapping(path = "/vinculo", consumes = "application/json")
    public ResponseEntity<Void> vincular(@Valid @RequestBody SolicitudVinculo datos,
            @RequestHeader(value = CABECERA_CSRF, required = false) String token, HttpServletRequest solicitud,
            HttpServletResponse respuesta) {
        HttpSession sesion = comprobarSolicitud(solicitud, token);
        UsuarioSesion usuario = acceso.consultarUsuario(solicitud, respuesta);
        var identidad = google.verificar(datos.credencial());
        DesafiosGoogle.consumir(sesion, DESAFIO_VINCULO, usuario.idUsuario(), identidad.nonce());
        servicio.vincularGoogle(usuario, identidad);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private HttpSession comprobarSolicitud(HttpServletRequest solicitud, String token) {
        google.comprobarHabilitacion();
        HttpSession sesion = solicitud.getSession(false);
        acceso.comprobarToken(sesion, token);
        return sesion;
    }

    private ResponseEntity<DesafiosGoogle.Respuesta> emitirDesafio(HttpSession sesion, String atributo, Long idUsuario) {
        String nonce = DesafiosGoogle.emitir(sesion, atributo, idUsuario);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new DesafiosGoogle.Respuesta(nonce));
    }

    public record EstadoVinculoGoogle(boolean vinculado) {
    }

    public record SolicitudDesafioVinculo(@NotBlank @Size(min = 8, max = 128) String contrasena) {

        @Override
        public String toString() {
            return "SolicitudDesafioVinculo[datos privados]";
        }
    }

    public record SolicitudVinculo(@NotBlank @Size(max = 4096) String credencial) {

        @Override
        public String toString() {
            return "SolicitudVinculo[datos privados]";
        }
    }

}
