package com.dextre.primerpaso.sesion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashSet;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.resource.ResourceUrlEncodingFilter;

import com.dextre.primerpaso.registro.DatosRegistro.IdentidadRegistroGoogle;
import com.dextre.primerpaso.registro.ServicioRegistro;
import com.dextre.primerpaso.seguridad.LimiteInicioSesion;
import com.dextre.primerpaso.sesion.AutenticacionGoogle.IdentidadGoogle;
import com.dextre.primerpaso.sesion.DatosSesion.SolicitudInicioSesion;
import com.dextre.primerpaso.sesion.DatosSesion.UsuarioSesion;
import com.jayway.jsonpath.JsonPath;

import jakarta.servlet.Filter;

@SpringBootTest(properties = {
        "spring.config.import=",
        "spring.datasource.url=jdbc:postgresql://localhost:1/prueba",
        "spring.datasource.username=prueba",
        "spring.datasource.password=prueba",
        "primerpaso.bd.comprobar-al-iniciar=false",
        "primerpaso.google.id-cliente=prueba.apps.googleusercontent.com"
})
class ControladorSesionGoogleTests {

    private static final String BASE = "/api/sesion/google";
    private static final String REGISTRO = "/api/registro/google";
    private static final String CORREO = "ana@example.test";
    private static final String CONTRASENA = "Solo para esta prueba";
    private static final String CREDENCIAL = "credencial-simulada";
    private static final String IDENTIFICADOR = "123456789";
    private static final UsuarioSesion POSTULANTE =
            new UsuarioSesion(10L, "Ana", "López", CORREO, "postulante", null, null, null);
    private static final UsuarioSesion EMPRESA =
            new UsuarioSesion(10L, "Ana", "López", CORREO, "empresa", 8L, "Empresa", "reclutador");

    @Autowired private WebApplicationContext contexto;
    @Autowired private AccesoSesion acceso;
    @Autowired private Filter filtroCabecerasSeguridad;
    @Autowired private Filter filtroProteccionApi;
    @Autowired private Filter filtroAccesoPanel;
    @MockitoBean private ServicioSesion servicio;
    @MockitoBean private ServicioRegistro registro;
    @MockitoBean private LimiteInicioSesion limite;
    @MockitoSpyBean private AutenticacionGoogle google;
    private MockMvc cliente;

    @BeforeEach
    void prepararCliente() {
        cliente = MockMvcBuilders.webAppContextSetup(contexto)
                .addFilters(new ResourceUrlEncodingFilter(), filtroCabecerasSeguridad, filtroProteccionApi, filtroAccesoPanel)
                .build();
        when(servicio.consultarUsuario(10L, "postulante", null)).thenReturn(POSTULANTE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"postulante", "empresa"})
    void iniciaAmbosTiposDeCuentaYRotaLaSesion(String tipoCuenta) throws Exception {
        Seguridad seguridad = crearSesion(null);
        String nonce = obtenerNonce(enviar("/desafio", seguridad, "{}"));
        when(servicio.iniciarSesionGoogle(IDENTIFICADOR, tipoCuenta))
                .thenReturn("empresa".equals(tipoCuenta) ? EMPRESA : POSTULANTE);
        doReturn(new IdentidadGoogle(IDENTIFICADOR, CORREO, nonce)).when(google).verificar(CREDENCIAL);

        var inicio = enviar("/acceso", seguridad, cuerpoAcceso(CREDENCIAL, tipoCuenta))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.tipoCuenta").value(tipoCuenta)).andReturn();

        var nueva = inicio.getRequest().getSession(false);
        assertThat(seguridad.sesion().isInvalid()).isTrue();
        assertThat(nueva.getId()).isNotEqualTo(seguridad.sesion().getId());
        assertThat(acceso.tokenActual(nueva)).isNotEqualTo(seguridad.csrf());
    }

    @Test
    void exigeCsrfYQueElNonceProcedaDeLaMismaSesion() throws Exception {
        Seguridad origen = crearSesion(null);
        Seguridad otra = crearSesion(null);
        String nonce = obtenerNonce(enviar("/desafio", origen, "{}"));
        obtenerNonce(enviar("/desafio", otra, "{}"));
        String datos = cuerpoAcceso(CREDENCIAL, "postulante");

        enviar("/acceso", new Seguridad(origen.sesion(), AccesoSesion.generarToken()), datos)
                .andExpect(status().isForbidden());
        verify(google, never()).verificar(any());

        doReturn(new IdentidadGoogle(IDENTIFICADOR, CORREO, nonce)).when(google).verificar(CREDENCIAL);
        enviar("/acceso", otra, datos).andExpect(status().isForbidden());
        verify(servicio, never()).iniciarSesionGoogle(any(), any());
    }

    @Test
    void rechazaUnTokenSinVencimientoAntesDeAutenticar() throws Exception {
        Seguridad seguridad = crearSesion(null);
        obtenerNonce(enviar("/desafio", seguridad, "{}"));
        var codificador = Base64.getUrlEncoder().withoutPadding();
        String cabecera = codificador.encodeToString("{\"alg\":\"RS256\"}".getBytes(StandardCharsets.UTF_8));
        String datos = codificador.encodeToString("""
                {"iss":"https://accounts.google.com","aud":"prueba.apps.googleusercontent.com","iat":1}
                """.getBytes(StandardCharsets.UTF_8));

        enviar("/acceso", seguridad, cuerpoAcceso(cabecera + "." + datos + ".AA", "postulante"))
                .andExpect(status().isUnauthorized());
        verify(servicio, never()).iniciarSesionGoogle(any(), any());
    }

    @Test
    void vinculaSoloTrasConfirmarContrasenaYRechazaReutilizarElNonce() throws Exception {
        Seguridad seguridad = crearSesion(POSTULANTE);
        when(servicio.iniciarSesion(new SolicitudInicioSesion(CORREO, CONTRASENA, "postulante")))
                .thenReturn(POSTULANTE);
        String nonce = obtenerNonce(enviar("/vinculo/desafio", seguridad,
                "{\"contrasena\":\"" + CONTRASENA + "\"}"));
        var identidad = new IdentidadGoogle(IDENTIFICADOR, CORREO, nonce);
        doReturn(identidad).when(google).verificar(CREDENCIAL);
        String datos = "{\"credencial\":\"" + CREDENCIAL + "\"}";

        enviar("/vinculo", seguridad, datos).andExpect(status().isNoContent());
        enviar("/vinculo", seguridad, datos).andExpect(status().isForbidden());
        verify(servicio).vincularGoogle(POSTULANTE, identidad);
        verify(limite).reservar(CORREO);
    }

    @Test
    void unDesafioDeAccesoNoSirveParaVincularUnaCuenta() throws Exception {
        Seguridad seguridad = crearSesion(POSTULANTE);
        String nonce = obtenerNonce(enviar("/desafio", seguridad, "{}"));
        doReturn(new IdentidadGoogle(IDENTIFICADOR, CORREO, nonce)).when(google).verificar(CREDENCIAL);

        enviar("/vinculo", seguridad, "{\"credencial\":\"" + CREDENCIAL + "\"}")
                .andExpect(status().isForbidden());
        verify(servicio, never()).vincularGoogle(any(), any());
    }

    @Test
    void compruebaLaContrasenaAntesDePrepararElVinculo() throws Exception {
        Seguridad seguridad = crearSesion(POSTULANTE);
        when(servicio.iniciarSesion(any())).thenThrow(new AccesoNoAutorizadoException("Contraseña incorrecta."));

        enviar("/vinculo/desafio", seguridad, "{\"contrasena\":\"" + CONTRASENA + "\"}")
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.nonce").doesNotExist());
        verify(limite, never()).liberar(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"postulante", "empresa"})
    void registraAmbosPerfilesSinContrasenaYRotaLaSesion(String tipoCuenta) throws Exception {
        Seguridad seguridad = crearSesion(null);
        String pase = verificarRegistro(seguridad, tipoCuenta);
        var identidad = new IdentidadRegistroGoogle(IDENTIFICADOR, CORREO);
        when(registro.registrarPostulanteGoogle(any(), eq(identidad))).thenReturn(POSTULANTE);
        when(registro.registrarEmpresaGoogle(any(), eq(identidad)))
                .thenReturn(new UsuarioSesion(10L, "Ana", "López", CORREO, "empresa", 8L, "Empresa", "administrador"));
        String datos = datosRegistro(tipoCuenta);

        enviarAlta(seguridad, tipoCuenta, pase, datos.replace("\"aceptaTerminos\":true", "\"aceptaTerminos\":false"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errores.aceptaTerminos").exists());
        enviarAlta(seguridad, tipoCuenta, pase, datos).andExpect(status().isCreated())
                .andExpect(jsonPath("$.tipoCuenta").value(tipoCuenta)).andExpect(jsonPath("$.correo").value(CORREO));

        assertThat(seguridad.sesion().isInvalid()).isTrue();
    }

    @Test
    void elRegistroExigeElPaseDeLaSesionYElPerfilVerificados() throws Exception {
        Seguridad origen = crearSesion(null);
        Seguridad otra = crearSesion(null);
        String pase = verificarRegistro(origen, "postulante");

        enviarAlta(otra, "postulante", pase, datosRegistro("postulante")).andExpect(status().isGone());
        enviarAlta(origen, "empresa", pase, datosRegistro("empresa")).andExpect(status().isGone());
        verify(registro, never()).registrarPostulanteGoogle(any(), any());
        verify(registro, never()).registrarEmpresaGoogle(any(), any());
    }

    @Test
    void renderizaGoogleYSusPermisosDelNavegadorEnLasVistasDeAutenticacion() throws Exception {
        Seguridad seguridad = crearSesion(POSTULANTE);
        var noncesUsados = new HashSet<String>();
        Pattern patronNonce = Pattern.compile("style-src [^;]*'nonce-([A-Za-z0-9+/]{24})'");
        for (String ruta : new String[] {"/iniciar-sesion", "/cuenta", "/registro-postulante", "/registro-empresa"}) {
            var respuesta = cliente.perform(get(ruta).session(seguridad.sesion())).andExpect(status().isOk())
                    .andExpect(header().string("Cross-Origin-Opener-Policy", "same-origin-allow-popups"))
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andReturn().getResponse();
            String html = respuesta.getContentAsString();
            assertThat(html).contains("data-google-id-cliente=\"prueba.apps.googleusercontent.com\"");
            comprobarScriptVersionado(html, "sesion");
            comprobarScriptVersionado(html, "sesion-google");
            if (ruta.startsWith("/registro-")) {
                comprobarScriptVersionado(html, "registro");
            }
            String politica = respuesta.getHeader("Content-Security-Policy");
            assertThat(politica).contains("https://accounts.google.com/gsi/client", "frame-src https://accounts.google.com/gsi/")
                    .doesNotContain("'unsafe-inline'");
            var nonce = patronNonce.matcher(politica);
            assertThat(nonce.find()).isTrue();
            assertThat(html).contains("nonce=\"" + nonce.group(1) + "\"");
            assertThat(noncesUsados.add(nonce.group(1))).isTrue();
            if ("/iniciar-sesion".equals(ruta)) {
                assertThat(html).contains("value=\"postulante\" form=\"login-form\"",
                        "value=\"empresa\" form=\"login-form\"");
                assertThat(html.indexOf("data-google-boton")).isLessThan(html.indexOf("id=\"login-form\""));
            }
        }
        assertThat(cliente.perform(get("/")).andReturn().getResponse().getHeader("Content-Security-Policy"))
                .doesNotContain("accounts.google.com", "'nonce-");
    }

    private void comprobarScriptVersionado(String html, String nombre) throws Exception {
        var ruta = Pattern.compile("src=\"(/js/" + nombre + "-[a-f0-9]{32}\\.js)\"").matcher(html);
        assertThat(ruta.find()).as("URL versionada de %s", nombre).isTrue();
        cliente.perform(get(ruta.group(1))).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/javascript"));
    }

    private String verificarRegistro(Seguridad seguridad, String tipoCuenta) throws Exception {
        String nonce = obtenerNonce(cliente.perform(post(REGISTRO + "/desafio/" + tipoCuenta)
                .session(seguridad.sesion()).header("X-CSRF-Token", seguridad.csrf())));
        doReturn(new IdentidadGoogle(IDENTIFICADOR, CORREO, nonce)).when(google).verificar(CREDENCIAL);
        var verificacion = cliente.perform(post(REGISTRO + "/verificar").session(seguridad.sesion())
                .header("X-CSRF-Token", seguridad.csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoAcceso(CREDENCIAL, tipoCuenta))).andExpect(status().isOk())
                .andExpect(jsonPath("$.correo").value(CORREO)).andReturn();
        return JsonPath.read(verificacion.getResponse().getContentAsString(), "$.pase");
    }

    private ResultActions enviarAlta(Seguridad seguridad, String tipoCuenta, String pase, String datos) throws Exception {
        return cliente.perform(post(REGISTRO + ("postulante".equals(tipoCuenta) ? "/postulantes" : "/empresas"))
                .session(seguridad.sesion()).header("X-CSRF-Token", seguridad.csrf())
                .header("X-Registro-Google", pase).contentType(MediaType.APPLICATION_JSON).content(datos));
    }

    private String datosRegistro(String tipoCuenta) {
        String datos = """
                {"nombres":"Ana","apellidos":"López","correo":"ana@example.test","aceptaTerminos":true,
                """;
        return datos + ("postulante".equals(tipoCuenta) ? """
                "institucion":"Universidad","carrera":"Sistemas","condicionAcademica":"estudiante",
                "cicloActual":4,"aceptaComunicaciones":false}
                """ : """
                "nombreComercial":"Empresa","codigoPais":"PE","identificacionFiscal":"20123456789",
                "sector":"technology","ciudad":"Lima","telefono":"+51 999 123 456"}
                """);
    }

    private Seguridad crearSesion(UsuarioSesion usuario) throws Exception {
        if (usuario != null) {
            var solicitud = new MockHttpServletRequest();
            acceso.iniciarSesion(solicitud, usuario);
            var sesion = (MockHttpSession) solicitud.getSession(false);
            return new Seguridad(sesion, acceso.tokenActual(sesion));
        }
        var resultado = cliente.perform(get("/api/sesion/seguridad")).andExpect(status().isOk()).andReturn();
        return new Seguridad((MockHttpSession) resultado.getRequest().getSession(false),
                JsonPath.read(resultado.getResponse().getContentAsString(), "$.tokenCsrf"));
    }

    private ResultActions enviar(String ruta, Seguridad seguridad, String datos) throws Exception {
        return cliente.perform(post(BASE + ruta).session(seguridad.sesion()).header("X-CSRF-Token", seguridad.csrf())
                .contentType(MediaType.APPLICATION_JSON).content(datos));
    }

    private String obtenerNonce(ResultActions respuesta) throws Exception {
        return JsonPath.read(respuesta.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),
                "$.nonce");
    }

    private String cuerpoAcceso(String credencial, String tipoCuenta) {
        return "{\"credencial\":\"" + credencial + "\",\"tipoCuenta\":\"" + tipoCuenta + "\"}";
    }

    private record Seguridad(MockHttpSession sesion, String csrf) {
    }
}
