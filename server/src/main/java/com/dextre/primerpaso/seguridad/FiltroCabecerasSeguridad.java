package com.dextre.primerpaso.seguridad;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

import com.dextre.primerpaso.sesion.AutenticacionGoogle;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class FiltroCabecerasSeguridad extends OncePerRequestFilter {

    public static final String ATRIBUTO_NONCE_ESTILOS_GOOGLE = "nonceEstilosGoogle";
    private static final String CDN = "https://cdn.jsdelivr.net/npm/";
    private static final String BOOTSTRAP = CDN + "bootstrap@5.3.8/dist/";
    private static final String ICONOS = CDN + "bootstrap-icons@1.13.1/font/";
    private static final String GOOGLE = "https://accounts.google.com/gsi/";
    private static final Set<String> VISTAS_GOOGLE =
            Set.of("/iniciar-sesion", "/cuenta", "/registro-postulante", "/registro-empresa");
    private static final String POLITICA = crearPolitica(null);
    private static final SecureRandom ALEATORIO = new SecureRandom();
    private final boolean hsts;
    private final AutenticacionGoogle google;

    FiltroCabecerasSeguridad(@Value("${primerpaso.seguridad.hsts:false}") boolean hsts, AutenticacionGoogle google) {
        this.hsts = hsts;
        this.google = google;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest solicitud, HttpServletResponse respuesta,
            FilterChain cadena) throws ServletException, IOException {
        String ruta = UrlPathHelper.defaultInstance.getPathWithinApplication(solicitud);
        boolean usaGoogle = google.habilitada() && VISTAS_GOOGLE.contains(ruta);
        respuesta.setHeader("X-Content-Type-Options", "nosniff");
        respuesta.setHeader("X-Frame-Options", "DENY");
        if (usaGoogle) {
            byte[] bytesNonce = new byte[18];
            ALEATORIO.nextBytes(bytesNonce);
            String nonce = Base64.getEncoder().encodeToString(bytesNonce);
            solicitud.setAttribute(ATRIBUTO_NONCE_ESTILOS_GOOGLE, nonce);
            respuesta.setHeader("Content-Security-Policy", crearPolitica(nonce));
            respuesta.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            respuesta.setHeader("Cross-Origin-Opener-Policy", "same-origin-allow-popups");
            boolean local = "localhost".equalsIgnoreCase(solicitud.getServerName());
            respuesta.setHeader("Referrer-Policy", local ? "no-referrer-when-downgrade" : "strict-origin-when-cross-origin");
        } else {
            respuesta.setHeader("Content-Security-Policy", POLITICA);
            respuesta.setHeader("Referrer-Policy", "no-referrer");
        }
        respuesta.setHeader("Permissions-Policy", "camera=(), microphone=(), geolocation=()");
        if (hsts) {
            respuesta.setHeader("Strict-Transport-Security", "max-age=31536000");
        }
        cadena.doFilter(solicitud, respuesta);
    }

    private static String crearPolitica(String nonce) {
        boolean usaGoogle = nonce != null;
        return "default-src 'self'; script-src 'self' " + BOOTSTRAP + "js/bootstrap.bundle.min.js"
                + (usaGoogle ? " " + GOOGLE + "client" : "") + "; "
                + "style-src 'self' " + BOOTSTRAP + "css/bootstrap.min.css " + ICONOS + "bootstrap-icons.min.css"
                + (usaGoogle ? " " + GOOGLE + "style 'nonce-" + nonce + "'" : "") + "; "
                + "font-src 'self' " + ICONOS + "fonts/; img-src 'self' data: blob:; connect-src 'self'"
                + (usaGoogle ? " " + GOOGLE + "; frame-src " + GOOGLE : "") + "; "
                + "object-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'";
    }
}
