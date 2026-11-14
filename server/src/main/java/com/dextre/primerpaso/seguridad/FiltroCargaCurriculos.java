package com.dextre.primerpaso.seguridad;

import java.io.IOException;
import java.util.concurrent.Semaphore;
import java.util.regex.Pattern;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UrlPathHelper;

import com.dextre.primerpaso.curriculos.DatosCurriculos;
import com.dextre.primerpaso.seguridad.LimiteSolicitudes.Operacion;
import com.dextre.primerpaso.sesion.AccesoNoAutorizadoException;
import com.dextre.primerpaso.sesion.AccesoSesion;
import com.dextre.primerpaso.sesion.DatosSesion.UsuarioSesion;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Autentica, valida CSRF y reserva recursos ANTES de leer un solo byte del CV. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 25)
class FiltroCargaCurriculos extends OncePerRequestFilter {

    private static final Pattern PROPIAS = Pattern.compile("/api/curriculos(?:/[1-9][0-9]*(?:/pdf|/paginas/[1-5])?)?");
    private static final Pattern POSTULACION = Pattern.compile("/api/postulaciones/[1-9][0-9]*/curriculo(?:/pdf|/paginas/[1-5])?");
    private final AccesoSesion acceso;
    private final LimiteSolicitudes limites;
    private final OrigenSolicitud origen;
    private final Semaphore cupoCarga = new Semaphore(1);
    private final Semaphore cuposLectura = new Semaphore(4);

    FiltroCargaCurriculos(AccesoSesion acceso, LimiteSolicitudes limites, OrigenSolicitud origen) {
        this.acceso = acceso;
        this.limites = limites;
        this.origen = origen;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest solicitud) {
        String ruta = ruta(solicitud);
        return !(ruta.equals("/api/curriculos") || ruta.startsWith("/api/curriculos/")
                || POSTULACION.matcher(ruta).matches());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest solicitud, HttpServletResponse respuesta,
            FilterChain cadena) throws ServletException, IOException {
        respuesta.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        String ruta = ruta(solicitud);
        boolean carga = ruta.equals("/api/curriculos") && "POST".equals(solicitud.getMethod());
        boolean borrado = PROPIAS.matcher(ruta).matches() && "DELETE".equals(solicitud.getMethod());
        boolean lectura = "GET".equals(solicitud.getMethod()) || "HEAD".equals(solicitud.getMethod());
        if ((!PROPIAS.matcher(ruta).matches() && !POSTULACION.matcher(ruta).matches())
                || (!carga && !borrado && !lectura)) {
            rechazar(respuesta, 404, 0, "Esta operación no está disponible.");
            return;
        }
        // La IP se limita incluso antes de acceder a la BD para revalidar la sesión.
        Operacion operacion = carga ? Operacion.SUBIDA_CV : Operacion.LECTURA_CV;
        int espera = limites.consumir(operacion, "ip:" + origen.identificar(solicitud));
        if (espera > 0) {
            rechazar(respuesta, 429, espera, "Demasiadas solicitudes de CV. Espera antes de reintentar.");
            return;
        }
        try {
            UsuarioSesion usuario = acceso.consultarUsuario(solicitud, respuesta);
            if ((carga || borrado) && !"postulante".equals(usuario.tipoCuenta())) {
                rechazar(respuesta, 403, 0, "Solo los postulantes pueden subir o eliminar su CV.");
                return;
            }
            if (carga || borrado) acceso.comprobarToken(solicitud.getSession(false), solicitud.getHeader("X-CSRF-Token"));
            espera = limites.consumirPorCuenta(operacion, usuario.idUsuario());
            if (espera > 0) {
                rechazar(respuesta, 429, espera, "Demasiadas solicitudes de CV. Espera antes de reintentar.");
                return;
            }
            if (carga && !"application/pdf".equalsIgnoreCase(solicitud.getContentType())) {
                rechazar(respuesta, 415, 0, "Adjunta únicamente un PDF.");
                return;
            }
            if (carga && solicitud.getContentLengthLong() > DatosCurriculos.MAXIMO_BYTES) {
                rechazar(respuesta, 413, 0, "El PDF debe pesar como máximo 2 MiB.");
                return;
            }
            solicitud.setAttribute("usuarioSesion", usuario);
        } catch (AccesoNoAutorizadoException excepcion) {
            rechazar(respuesta, 401, 0, "Inicia sesión para continuar.");
            return;
        } catch (ResponseStatusException excepcion) {
            rechazar(respuesta, excepcion.getStatusCode().value(), 0, "La solicitud no es válida. Recarga la página.");
            return;
        } catch (DataAccessException | IllegalStateException excepcion) {
            rechazar(respuesta, 503, 0, "No se pudo comprobar la sesión. Reinténtalo más tarde.");
            return;
        }
        Semaphore cupos = carga ? cupoCarga : cuposLectura;
        if (!cupos.tryAcquire()) {
            rechazar(respuesta, 429, 3, "Hay demasiadas operaciones de CV en curso. Reinténtalo en unos segundos.");
            return;
        }
        try {
            cadena.doFilter(solicitud, respuesta);
        } finally {
            cupos.release();
        }
    }

    private String ruta(HttpServletRequest solicitud) {
        return UrlPathHelper.defaultInstance.getPathWithinApplication(solicitud).replaceAll("/{2,}", "/");
    }

    private void rechazar(HttpServletResponse respuesta, int estado, int espera, String mensaje) throws IOException {
        respuesta.setStatus(estado);
        if (espera > 0) respuesta.setHeader(HttpHeaders.RETRY_AFTER, Integer.toString(espera));
        respuesta.setContentType("application/json;charset=UTF-8");
        respuesta.getWriter().write("{\"mensaje\":\"" + mensaje + "\",\"errores\":{}}");
    }
}
