package com.dextre.primerpaso.panel;

import java.io.IOException;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

import com.dextre.primerpaso.sesion.AccesoNoAutorizadoException;
import com.dextre.primerpaso.sesion.AccesoSesion;
import com.dextre.primerpaso.sesion.DatosSesion.UsuarioSesion;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Protege las páginas privadas antes de ejecutar sus controladores. */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 10)
public class FiltroAccesoPanel extends OncePerRequestFilter {

    private static final Set<String> RUTAS_COMUNES = Set.of("/panel", "/cuenta", "/cuenta/historial",
            "/html/cuenta.html", "/panel/notificaciones", "/panel/notificaciones/leer-todas",
            "/api/notificaciones/pendientes");
    private static final Pattern LEER_NOTIFICACION = Pattern.compile("/panel/notificaciones/[1-9][0-9]*/leer");
    private static final Pattern RUTAS_VACANTES = Pattern.compile(
            "/panel/empresa/vacantes(?:/nueva|/[1-9][0-9]*/editar)?");
    private static final Pattern API_VACANTES = Pattern.compile(
            "/api/vacantes(?:/publicar|/[1-9][0-9]*(?:/(?:publicar|cerrar|cancelar-proceso))?)?");
    private static final Pattern RUTAS_OPORTUNIDADES = Pattern.compile(
            "/panel/postulante/vacantes(?:/[1-9][0-9]*(?:/postular)?)?");
    private static final Pattern RUTAS_POSTULACIONES = Pattern.compile(
            "/panel/(postulante|empresa)/postulaciones(?:/[1-9][0-9]*)?");
    private static final Pattern API_POSTULACIONES = Pattern.compile(
            "/api/postulaciones(?:/[1-9][0-9]*(?:/estado|/retirar|/curriculo(?:/pdf|/paginas/[1-5])?|/ofertas(?:/[1-9][0-9]*/(?:respuesta|retirar|confirmar))?)?)?");
    private static final Pattern API_CURRICULOS = Pattern.compile(
            "/api/curriculos(?:/[1-9][0-9]*(?:/pdf|/paginas/[1-5])?)?");
    private static final Pattern RUTAS_CHAT = Pattern.compile(
            "/panel/(postulante|empresa)/(?:mensajes|postulaciones/[1-9][0-9]*/chat)");
    private static final Pattern API_CHAT = Pattern.compile(
            "/api/chat(?:/postulaciones/[1-9][0-9]*(?:/mensajes)?)?");
    private final AccesoSesion acceso;
    private final SpringTemplateEngine plantillas;

    public FiltroAccesoPanel(AccesoSesion acceso, SpringTemplateEngine plantillas) {
        this.acceso = acceso;
        this.plantillas = plantillas;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest solicitud) {
        String ruta = obtenerRuta(solicitud);
        return !RUTAS_COMUNES.contains(ruta) && !ruta.startsWith("/panel/") && !esApiPrivada(ruta);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest solicitud, HttpServletResponse respuesta,
            FilterChain cadena) throws ServletException, IOException {
        respuesta.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        UsuarioSesion usuario;
        try {
            usuario = solicitud.getAttribute("usuarioSesion") instanceof UsuarioSesion comprobado
                    ? comprobado : acceso.consultarUsuario(solicitud, respuesta);
        } catch (AccesoNoAutorizadoException excepcion) {
            if (esApiPrivada(obtenerRuta(solicitud))) {
                mostrarErrorApi(respuesta, 401);
            } else {
                respuesta.sendRedirect(solicitud.getContextPath() + "/iniciar-sesion");
            }
            return;
        } catch (DataAccessException | IllegalStateException excepcion) {
            mostrarError(solicitud, respuesta, 503);
            return;
        }
        String ruta = obtenerRuta(solicitud);
        boolean permisoEmpresa = "empresa".equals(usuario.tipoCuenta())
                && (RUTAS_VACANTES.matcher(ruta).matches() || API_VACANTES.matcher(ruta).matches());
        boolean permisoPostulante = "postulante".equals(usuario.tipoCuenta())
                && RUTAS_OPORTUNIDADES.matcher(ruta).matches();
        boolean permisoPostulaciones = API_POSTULACIONES.matcher(ruta).matches()
                || (RUTAS_POSTULACIONES.matcher(ruta).matches()
                    && ruta.startsWith("/panel/" + usuario.tipoCuenta() + "/"));
        boolean permisoChat = API_CHAT.matcher(ruta).matches() || (RUTAS_CHAT.matcher(ruta).matches()
                && ruta.startsWith("/panel/" + usuario.tipoCuenta() + "/"));
        boolean permisoCurriculos = "postulante".equals(usuario.tipoCuenta()) && API_CURRICULOS.matcher(ruta).matches();
        if (!RUTAS_COMUNES.contains(ruta) && !ruta.equals("/api/cuenta")
                && !ruta.equals("/panel/" + usuario.tipoCuenta()) && !permisoEmpresa && !permisoPostulante
                && !permisoPostulaciones && !permisoChat && !permisoCurriculos && !LEER_NOTIFICACION.matcher(ruta).matches()) {
            mostrarError(solicitud, respuesta, 403);
            return;
        }
        solicitud.setAttribute("usuarioSesion", usuario);
        cadena.doFilter(solicitud, respuesta);
    }

    private boolean esApiPrivada(String ruta) {
        return ruta.equals("/api/vacantes") || ruta.startsWith("/api/vacantes/")
                || ruta.equals("/api/cuenta") || ruta.startsWith("/api/cuenta/")
                || ruta.equals("/api/postulaciones") || ruta.startsWith("/api/postulaciones/")
                || ruta.equals("/api/chat") || ruta.startsWith("/api/chat/")
                || ruta.equals("/api/curriculos") || ruta.startsWith("/api/curriculos/")
                || ruta.equals("/api/notificaciones") || ruta.startsWith("/api/notificaciones/");
    }

    private String obtenerRuta(HttpServletRequest solicitud) {
        return UrlPathHelper.defaultInstance.getPathWithinApplication(solicitud).replaceAll("/{2,}", "/");
    }

    private void mostrarError(HttpServletRequest solicitud, HttpServletResponse respuesta, int estado)
            throws IOException {
        if (esApiPrivada(obtenerRuta(solicitud))) {
            mostrarErrorApi(respuesta, estado);
            return;
        }
        respuesta.setStatus(estado);
        respuesta.setContentType("text/html;charset=UTF-8");
        var intercambio = JakartaServletWebApplication.buildApplication(solicitud.getServletContext())
                .buildExchange(solicitud, respuesta);
        var contexto = new WebContext(intercambio, solicitud.getLocale());
        plantillas.process("error/" + estado, contexto, respuesta.getWriter());
    }

    private void mostrarErrorApi(HttpServletResponse respuesta, int estado) throws IOException {
        respuesta.setStatus(estado);
        respuesta.setContentType("application/json;charset=UTF-8");
        String mensaje = switch (estado) {
            case 401 -> "Inicia sesión para continuar.";
            case 403 -> "Tu tipo de cuenta no tiene acceso a esta operación.";
            default -> "No se pudo acceder al servicio. Inténtalo nuevamente más tarde.";
        };
        respuesta.getWriter().write("{\"mensaje\":\"" + mensaje + "\",\"errores\":{}}");
    }
}
