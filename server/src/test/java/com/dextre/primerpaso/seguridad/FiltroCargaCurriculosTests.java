package com.dextre.primerpaso.seguridad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;

import com.dextre.primerpaso.curriculos.DatosCurriculos;
import com.dextre.primerpaso.sesion.AccesoNoAutorizadoException;
import com.dextre.primerpaso.sesion.AccesoSesion;
import com.dextre.primerpaso.sesion.DatosSesion.UsuarioSesion;

import jakarta.servlet.ServletInputStream;

class FiltroCargaCurriculosTests {

    private static final UsuarioSesion POSTULANTE = new UsuarioSesion(7, "Ana", "Prueba", "ana@example.test",
            "postulante", null, null, null);
    private static final UsuarioSesion EMPRESA = new UsuarioSesion(8, "Luis", "Prueba", "luis@example.test",
            "empresa", 9L, "Empresa", "reclutador");
    private AccesoSesion acceso;
    private FiltroCargaCurriculos filtro;

    @BeforeEach
    void preparar() {
        acceso = mock(AccesoSesion.class);
        filtro = new FiltroCargaCurriculos(acceso, new LimiteSolicitudes(), new OrigenSolicitud(false));
        when(acceso.consultarUsuario(any(), any())).thenReturn(POSTULANTE);
    }

    @Test
    void rechazaAnonimosEmpresasYCsrfInvalidoAntesDeLeerElCuerpo() throws Exception {
        var solicitud = solicitudSinLectura();
        when(acceso.consultarUsuario(any(), any())).thenThrow(new AccesoNoAutorizadoException("Inicia sesión."));
        comprobarRechazo(solicitud, 401);
        org.mockito.Mockito.doReturn(EMPRESA).when(acceso).consultarUsuario(any(), any());
        comprobarRechazo(solicitudSinLectura(), 403);
        org.mockito.Mockito.doReturn(POSTULANTE).when(acceso).consultarUsuario(any(), any());
        org.mockito.Mockito.doThrow(new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN)).when(acceso).comprobarToken(any(), any());
        comprobarRechazo(solicitudSinLectura(), 403);
    }

    @Test
    void rechazaTamanoDeclaradoExcesivoYTiposDistintosAntesDeLeer() throws Exception {
        var solicitud = solicitudSinLectura();
        solicitud.setContent(new byte[DatosCurriculos.MAXIMO_BYTES + 1]);
        comprobarRechazo(solicitud, 413);
        solicitud = solicitudSinLectura();
        solicitud.setContentType("multipart/form-data; boundary=prueba");
        comprobarRechazo(solicitud, 415);
    }

    @Test
    void limitaTambienSolicitudesSinSesionYDevuelveRetryAfter() throws Exception {
        when(acceso.consultarUsuario(any(), any())).thenThrow(new AccesoNoAutorizadoException("Inicia sesión."));
        for (int indice = 0; indice < 5; indice++) comprobarRechazo(solicitudSinLectura(), 401);
        var respuesta = comprobarRechazo(solicitudSinLectura(), 429);
        assertThat(Integer.parseInt(respuesta.getHeader("Retry-After"))).isBetween(1, 900);
    }

    @Test
    void admiteUnaCargaYRechazaLaSegundaMientrasElProcesadorEstaOcupado() throws Exception {
        var dentro = new CountDownLatch(1);
        var liberar = new CountDownLatch(1);
        try (var ejecutor = Executors.newSingleThreadExecutor()) {
            var primera = ejecutor.submit(() -> {
                try {
                    filtro.doFilter(solicitudSinLectura(), new MockHttpServletResponse(), (solicitud, respuesta) -> {
                        dentro.countDown();
                        try {
                            if (!liberar.await(5, TimeUnit.SECONDS)) throw new IOException("Prueba agotada.");
                        } catch (InterruptedException excepcion) {
                            Thread.currentThread().interrupt();
                            throw new IOException(excepcion);
                        }
                    });
                } catch (Exception excepcion) {
                    throw new IllegalStateException(excepcion);
                }
            });
            try {
                assertThat(dentro.await(5, TimeUnit.SECONDS)).isTrue();
                comprobarRechazo(solicitudSinLectura(), 429);
            } finally {
                liberar.countDown();
            }
            primera.get(5, TimeUnit.SECONDS);
        }
        var cadena = new MockFilterChain();
        filtro.doFilter(solicitudSinLectura(), new MockHttpServletResponse(), cadena);
        assertThat(cadena.getRequest()).isNotNull();
    }

    @Test
    void noAmpliaElLimiteDeLasApisJsonExistentes() throws Exception {
        var solicitud = new MockHttpServletRequest("POST", "/api/postulaciones");
        solicitud.setContent(new byte[65537]);
        var respuesta = new MockHttpServletResponse();
        var proteccion = new FiltroProteccionApi(new LimiteSolicitudes(), new OrigenSolicitud(false));
        proteccion.doFilter(solicitud, respuesta, new MockFilterChain());
        assertThat(respuesta.getStatus()).isEqualTo(413);
        verify(acceso, never()).consultarUsuario(any(), any());
    }

    private MockHttpServletRequest solicitudSinLectura() {
        var solicitud = new MockHttpServletRequest("POST", "/api/curriculos") {
            @Override
            public ServletInputStream getInputStream() {
                throw new AssertionError("No se debe leer el cuerpo antes de autorizar y reservar recursos.");
            }
        };
        solicitud.setContentType("application/pdf");
        solicitud.setSession(new MockHttpSession());
        solicitud.addHeader("X-CSRF-Token", "a".repeat(43));
        solicitud.setRemoteAddr("127.0.0.1");
        return solicitud;
    }

    private MockHttpServletResponse comprobarRechazo(MockHttpServletRequest solicitud, int estado) throws Exception {
        var respuesta = new MockHttpServletResponse();
        var cadena = new MockFilterChain();
        filtro.doFilter(solicitud, respuesta, cadena);
        assertThat(respuesta.getStatus()).isEqualTo(estado);
        assertThat(respuesta.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(cadena.getRequest()).isNull();
        return respuesta;
    }
}
