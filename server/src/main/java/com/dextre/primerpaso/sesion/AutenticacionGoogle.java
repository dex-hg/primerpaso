package com.dextre.primerpaso.sesion;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;

@Component
public class AutenticacionGoogle {

    private final String idCliente;
    private final GoogleIdTokenVerifier verificador;

    public AutenticacionGoogle(@Value("${primerpaso.google.id-cliente:}") String idCliente) {
        this.idCliente = idCliente.strip();
        verificador = habilitada() ? new GoogleIdTokenVerifier.Builder(
                new NetHttpTransport(), GsonFactory.getDefaultInstance())
                .setAudience(List.of(this.idCliente))
                .build() : null;
    }

    public String idCliente() {
        return idCliente;
    }

    public boolean habilitada() {
        return !idCliente.isEmpty();
    }

    void comprobarHabilitacion() {
        if (!habilitada()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "El acceso con Google no está habilitado.");
        }
    }

    IdentidadGoogle verificar(String credencial) {
        comprobarHabilitacion();
        GoogleIdToken token;
        try {
            token = GoogleIdToken.parse(GsonFactory.getDefaultInstance(), credencial);
        } catch (IllegalArgumentException | IOException excepcion) {
            throw credencialInvalida();
        }
        var datos = token.getPayload();
        if (datos.getExpirationTimeSeconds() == null || datos.getIssuedAtTimeSeconds() == null) {
            throw credencialInvalida();
        }
        try {
            if (!verificador.verify(token)) {
                throw credencialInvalida();
            }
        } catch (GeneralSecurityException | IOException excepcion) {
            throw new IllegalStateException("No se pudo verificar la identidad de Google.", excepcion);
        } catch (IllegalArgumentException excepcion) {
            throw credencialInvalida();
        }

        String identificador = datos.getSubject();
        String correo = datos.getEmail();
        if (identificador == null || !identificador.matches("[!-~]{1,255}") || correo == null
                || correo.isBlank() || correo.length() > 254 || !Boolean.TRUE.equals(datos.getEmailVerified())
                || !(datos.get("nonce") instanceof String nonce)) {
            throw credencialInvalida();
        }
        return new IdentidadGoogle(identificador, correo.strip().toLowerCase(Locale.ROOT), nonce);
    }

    private AccesoNoAutorizadoException credencialInvalida() {
        return new AccesoNoAutorizadoException("No se pudo verificar tu cuenta de Google.");
    }

    record IdentidadGoogle(String identificador, String correo, String nonce) {

        @Override
        public String toString() {
            return "IdentidadGoogle[datos privados]";
        }
    }
}
