package com.dextre.primerpaso.sesion;

import java.time.Instant;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.WebUtils;

import com.dextre.primerpaso.registro.DatosRegistro.ConGoogle;
import com.dextre.primerpaso.registro.DatosRegistro.IdentidadRegistroGoogle;
import com.dextre.primerpaso.registro.DatosRegistro.SolicitudEmpresa;
import com.dextre.primerpaso.registro.DatosRegistro.SolicitudPostulante;
import com.dextre.primerpaso.registro.DisponibilidadRegistro;
import com.dextre.primerpaso.registro.ServicioRegistro;
import com.dextre.primerpaso.sesion.DatosSesion.CredencialGoogle;
import com.dextre.primerpaso.sesion.DatosSesion.UsuarioSesion;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/registro/google")
public class ControladorRegistroGoogle {

    private static final String DESAFIO = "primerpaso.desafioRegistroGoogle.";
    private static final String REGISTRO = "primerpaso.registroGoogle";
    private static final String CABECERA_CSRF = "X-CSRF-Token";
    private static final String CABECERA_REGISTRO = "X-Registro-Google";
    private static final int DURACION_REGISTRO = 900;
    private final AutenticacionGoogle google;
    private final AccesoSesion acceso;
    private final ServicioRegistro registro;
    private final DisponibilidadRegistro disponibilidad;

    public ControladorRegistroGoogle(AutenticacionGoogle google, AccesoSesion acceso,
            ServicioRegistro registro, DisponibilidadRegistro disponibilidad) {
        this.google = google;
        this.acceso = acceso;
        this.registro = registro;
        this.disponibilidad = disponibilidad;
    }

    @PostMapping("/desafio/{tipoCuenta:postulante|empresa}")
    public ResponseEntity<DesafiosGoogle.Respuesta> preparar(@PathVariable String tipoCuenta,
            @RequestHeader(value = CABECERA_CSRF, required = false) String token, HttpServletRequest solicitud) {
        HttpSession sesion = comprobarSolicitud(tipoCuenta, token, solicitud);
        String nonce = DesafiosGoogle.emitir(sesion, DESAFIO + tipoCuenta, null);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new DesafiosGoogle.Respuesta(nonce));
    }

    @PostMapping(path = "/verificar", consumes = "application/json")
    public ResponseEntity<VerificacionRegistro> verificar(@Valid @RequestBody CredencialGoogle datos,
            @RequestHeader(value = CABECERA_CSRF, required = false) String token, HttpServletRequest solicitud) {
        String tipoCuenta = datos.tipoCuenta();
        HttpSession sesion = comprobarSolicitud(tipoCuenta, token, solicitud);
        var identidad = google.verificar(datos.credencial());
        var registroPendiente = new RegistroPendiente(AccesoSesion.generarToken(), tipoCuenta,
                new IdentidadRegistroGoogle(identidad.identificador(), identidad.correo()),
                Instant.now().plusSeconds(DURACION_REGISTRO));
        synchronized (WebUtils.getSessionMutex(sesion)) {
            DesafiosGoogle.consumir(sesion, DESAFIO + tipoCuenta, null, identidad.nonce());
            sesion.setAttribute(REGISTRO, registroPendiente);
            sesion.setMaxInactiveInterval(Math.max(sesion.getMaxInactiveInterval(), DURACION_REGISTRO));
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new VerificacionRegistro(registroPendiente.pase(), identidad.correo()));
    }

    @PostMapping(path = "/postulantes", consumes = "application/json")
    public ResponseEntity<UsuarioSesion> registrarPostulante(
            @Validated(ConGoogle.class) @RequestBody SolicitudPostulante datos,
            @RequestHeader(value = CABECERA_CSRF, required = false) String token,
            @RequestHeader(value = CABECERA_REGISTRO, required = false) String pase,
            HttpServletRequest solicitud) {
        HttpSession sesion = comprobarSolicitud("postulante", token, solicitud);
        var identidad = comprobarPase(sesion, "postulante", pase);
        return iniciarSesion(solicitud, registro.registrarPostulanteGoogle(datos, identidad));
    }

    @PostMapping(path = "/empresas", consumes = "application/json")
    public ResponseEntity<UsuarioSesion> registrarEmpresa(
            @Validated(ConGoogle.class) @RequestBody SolicitudEmpresa datos,
            @RequestHeader(value = CABECERA_CSRF, required = false) String token,
            @RequestHeader(value = CABECERA_REGISTRO, required = false) String pase,
            HttpServletRequest solicitud) {
        HttpSession sesion = comprobarSolicitud("empresa", token, solicitud);
        var identidad = comprobarPase(sesion, "empresa", pase);
        return iniciarSesion(solicitud, registro.registrarEmpresaGoogle(datos, identidad));
    }

    private HttpSession comprobarSolicitud(String tipoCuenta, String token, HttpServletRequest solicitud) {
        google.comprobarHabilitacion();
        boolean habilitado = "postulante".equals(tipoCuenta) ? disponibilidad.permitePostulantes()
                : disponibilidad.permiteEmpresas();
        if (!habilitado) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "El registro de este tipo de cuenta está cerrado.");
        }
        HttpSession sesion = solicitud.getSession(false);
        acceso.comprobarToken(sesion, token);
        return sesion;
    }

    private IdentidadRegistroGoogle comprobarPase(HttpSession sesion, String tipoCuenta, String pase) {
        if (!(sesion.getAttribute(REGISTRO) instanceof RegistroPendiente pendiente)
                || !pendiente.venceEn().isAfter(Instant.now()) || !tipoCuenta.equals(pendiente.tipoCuenta())
                || !AccesoSesion.coincidenTokens(pendiente.pase(), pase)) {
            throw new ResponseStatusException(HttpStatus.GONE, "Vuelve a confirmar tu cuenta de Google para completar el registro.");
        }
        return pendiente.identidad();
    }

    private ResponseEntity<UsuarioSesion> iniciarSesion(HttpServletRequest solicitud, UsuarioSesion usuario) {
        acceso.iniciarSesion(solicitud, usuario);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(usuario);
    }

    private record RegistroPendiente(String pase, String tipoCuenta, IdentidadRegistroGoogle identidad,
            Instant venceEn) {
    }

    public record VerificacionRegistro(String pase, String correo) {

        @Override
        public String toString() {
            return "VerificacionRegistro[datos privados]";
        }
    }
}
