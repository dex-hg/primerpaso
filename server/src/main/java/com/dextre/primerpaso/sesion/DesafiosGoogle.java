package com.dextre.primerpaso.sesion;

import java.time.Instant;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.WebUtils;

import jakarta.servlet.http.HttpSession;

final class DesafiosGoogle {

    private DesafiosGoogle() {
    }

    static String emitir(HttpSession sesion, String atributo, Long idUsuario) {
        synchronized (WebUtils.getSessionMutex(sesion)) {
            Instant ahora = Instant.now();
            if (sesion.getAttribute(atributo) instanceof Desafio pendiente
                    && pendiente.venceEn().isAfter(ahora) && Objects.equals(pendiente.idUsuario(), idUsuario)) {
                return pendiente.nonce();
            }
            String nonce = AccesoSesion.generarToken();
            sesion.setAttribute(atributo, new Desafio(nonce, ahora.plusSeconds(300), idUsuario));
            return nonce;
        }
    }

    static void consumir(HttpSession sesion, String atributo, Long idUsuario, String nonce) {
        synchronized (WebUtils.getSessionMutex(sesion)) {
            if (!(sesion.getAttribute(atributo) instanceof Desafio pendiente)
                    || !pendiente.venceEn().isAfter(Instant.now()) || !Objects.equals(pendiente.idUsuario(), idUsuario)
                    || !AccesoSesion.coincidenTokens(pendiente.nonce(), nonce)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "La solicitud de Google venció o ya se usó. Vuelve a confirmar tu cuenta de Google.");
            }
            sesion.removeAttribute(atributo);
        }
    }

    private record Desafio(String nonce, Instant venceEn, Long idUsuario) {
    }

    public record Respuesta(String nonce) {
    }
}
