package com.dextre.primerpaso.configuracion;

import java.time.Year;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.servlet.HandlerMapping;

import com.dextre.primerpaso.registro.DisponibilidadRegistro;
import com.dextre.primerpaso.seguridad.FiltroCabecerasSeguridad;
import com.dextre.primerpaso.sesion.AutenticacionGoogle;
import com.dextre.primerpaso.sesion.DatosSesion.UsuarioSesion;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Vistas Thymeleaf a partir de la migración de Mallqui Liberato Yefrit.
 */
@Controller
public class ControladorVistas {

    private static final Map<String, String> RUTAS_ANTERIORES = Map.of(
            "/index.html", "/",
            "/html/iniciar-sesion.html", "/iniciar-sesion",
            "/html/registro.html", "/registro",
            "/html/registro-postulante.html", "/registro-postulante",
            "/html/registro-empresa.html", "/registro-empresa",
            "/html/cuenta.html", "/cuenta");
    private final DisponibilidadRegistro disponibilidad;
    private final AutenticacionGoogle google;

    public ControladorVistas(DisponibilidadRegistro disponibilidad, AutenticacionGoogle google) {
        this.disponibilidad = disponibilidad;
        this.google = google;
    }

    @GetMapping("/")
    public String inicio(Model modelo) {
        modelo.addAttribute("categorias", List.of(
                new CategoriaInicio("Tecnología", "bi-code-slash", "tecnología"),
                new CategoriaInicio("Administración", "bi-bar-chart", "administración"),
                new CategoriaInicio("Marketing", "bi-megaphone", "marketing"),
                new CategoriaInicio("Diseño", "bi-vector-pen", "diseño")));
        return "index";
    }

    @GetMapping("/iniciar-sesion")
    public String iniciarSesion(Model modelo, HttpServletRequest solicitud) {
        agregarGoogle(modelo, solicitud);
        return "iniciar-sesion";
    }

    @GetMapping("/registro")
    public String registro(Model modelo) {
        modelo.addAttribute("registroPostulantes", disponibilidad.permitePostulantes());
        modelo.addAttribute("registroEmpresas", disponibilidad.permiteEmpresas());
        return "registro";
    }

    @GetMapping("/registro-postulante")
    public String registroPostulante(Model modelo, HttpServletRequest solicitud) {
        return mostrarRegistro(modelo, solicitud, disponibilidad.permitePostulantes(), "registro-postulante");
    }

    @GetMapping("/registro-empresa")
    public String registroEmpresa(Model modelo, HttpServletRequest solicitud) {
        return mostrarRegistro(modelo, solicitud, disponibilidad.permiteEmpresas(), "registro-empresa");
    }

    private String mostrarRegistro(Model modelo, HttpServletRequest solicitud, boolean habilitado, String plantilla) {
        if (!habilitado) {
            return "redirect:/registro";
        }
        agregarGoogle(modelo, solicitud);
        return plantilla;
    }

    @GetMapping("/cuenta")
    public String cuenta(@RequestAttribute("usuarioSesion") UsuarioSesion usuario, Model modelo,
            HttpServletRequest solicitud) {
        modelo.addAttribute("usuario", usuario);
        modelo.addAttribute("anioActual", Year.now(ZoneId.of("America/Lima")).getValue());
        agregarGoogle(modelo, solicitud);
        return "cuenta";
    }

    @GetMapping("/contacto")
    public String contacto() {
        return "contacto";
    }

    @GetMapping({"/index.html", "/html/iniciar-sesion.html", "/html/registro.html",
            "/html/registro-postulante.html", "/html/registro-empresa.html", "/html/cuenta.html"})
    public String redirigirRutaAnterior(HttpServletRequest solicitud) {
        String ruta = (String) solicitud.getAttribute(HandlerMapping.PATH_WITHIN_HANDLER_MAPPING_ATTRIBUTE);
        return "redirect:" + RUTAS_ANTERIORES.get(ruta);
    }

    private void agregarGoogle(Model modelo, HttpServletRequest solicitud) {
        modelo.addAttribute("idClienteGoogle", google.idCliente());
        String nombreNonce = FiltroCabecerasSeguridad.ATRIBUTO_NONCE_ESTILOS_GOOGLE;
        modelo.addAttribute(nombreNonce, solicitud.getAttribute(nombreNonce));
    }

    public record CategoriaInicio(String nombre, String icono, String termino) {
    }
}
