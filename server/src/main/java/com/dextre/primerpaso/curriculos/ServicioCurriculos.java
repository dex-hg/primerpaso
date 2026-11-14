package com.dextre.primerpaso.curriculos;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.dextre.primerpaso.curriculos.DatosCurriculos.Resumen;
import com.dextre.primerpaso.curriculos.DatosCurriculos.Disponible;
import com.dextre.primerpaso.sesion.DatosSesion.UsuarioSesion;

@Service
@EnableScheduling
public class ServicioCurriculos {

    private final RepositorioCurriculos repositorio;
    private final AislamientoPdf aislamiento;
    private final TransactionTemplate transacciones;

    public ServicioCurriculos(RepositorioCurriculos repositorio, AislamientoPdf aislamiento,
            PlatformTransactionManager gestor) {
        this.repositorio = repositorio;
        this.aislamiento = aislamiento;
        this.transacciones = new TransactionTemplate(gestor);
        this.transacciones.setTimeout(5);
    }

    public Resumen subir(UsuarioSesion usuario, byte[] contenido) {
        exigirPostulante(usuario);
        // El parser trabaja fuera de la transacción, con su propia JVM y sin secretos.
        var documento = aislamiento.limpiar(contenido);
        String huella = huella(contenido);
        return transacciones.execute(estado -> {
            if (!repositorio.bloquearPostulante(usuario.idUsuario())) throw regla(HttpStatus.FORBIDDEN, "Tu cuenta no está activa.");
            bloquear();
            repositorio.limpiarAbandonados();
            var existente = repositorio.buscarHuella(usuario.idUsuario(), huella);
            if (existente.isPresent()) return repositorio.consultar(existente.get());
            if (repositorio.excedeCuotaPersonal(usuario.idUsuario(), documento.tamanioTotal())) {
                throw regla(HttpStatus.CONFLICT, "Alcanzaste el límite de CVs. Reutiliza un CV ya adjuntado o elimina cargas sin enviar.");
            }
            if (repositorio.bytesGlobales() + documento.tamanioTotal() > 100L * 1024 * 1024) {
                throw regla(HttpStatus.SERVICE_UNAVAILABLE, "El almacenamiento de CVs está lleno. Inténtalo más tarde.");
            }
            return repositorio.guardar(usuario.idUsuario(), huella, documento);
        });
    }

    @Transactional
    public void enlazar(UsuarioSesion usuario, long idPostulacion, long idCurriculo) {
        exigirPostulante(usuario);
        validarId(idCurriculo);
        bloquear();
        if (!repositorio.pertenece(usuario.idUsuario(), idCurriculo)) throw noDisponible();
        if (repositorio.enlazar(usuario.idUsuario(), idPostulacion, idCurriculo) != 1) {
            throw regla(HttpStatus.CONFLICT, "No se pudo adjuntar el CV a la postulación.");
        }
    }

    @Transactional(readOnly = true)
    public List<Disponible> listar(UsuarioSesion usuario) {
        exigirPostulante(usuario);
        return repositorio.listar(usuario.idUsuario());
    }

    @Transactional(readOnly = true)
    public Resumen consultar(UsuarioSesion usuario, long id, boolean esPostulacion) {
        return repositorio.consultar(autorizar(usuario, id, esPostulacion));
    }

    @Transactional(readOnly = true)
    public byte[] leerPdf(UsuarioSesion usuario, long id, boolean esPostulacion) {
        return repositorio.leerPdf(autorizar(usuario, id, esPostulacion)).orElseThrow(this::noDisponible);
    }

    @Transactional(readOnly = true)
    public byte[] leerPagina(UsuarioSesion usuario, long id, boolean esPostulacion, int pagina) {
        if (pagina < 1 || pagina > DatosCurriculos.MAXIMO_PAGINAS) throw noDisponible();
        return repositorio.leerPagina(autorizar(usuario, id, esPostulacion), pagina).orElseThrow(this::noDisponible);
    }

    @Transactional
    public void borrar(UsuarioSesion usuario, long idCurriculo) {
        exigirPostulante(usuario);
        validarId(idCurriculo);
        bloquear();
        if (!repositorio.pertenece(usuario.idUsuario(), idCurriculo)) throw noDisponible();
        if (!repositorio.borrarSinPostulacion(usuario.idUsuario(), idCurriculo)) {
            throw regla(HttpStatus.CONFLICT, "El CV ya pertenece a una postulación enviada y se conserva con ella.");
        }
    }

    @Scheduled(initialDelay = 3600000, fixedDelay = 3600000)
    public void limpiarCargasAbandonadas() {
        try {
            transacciones.executeWithoutResult(estado -> {
                if (repositorio.bloquearAlmacenamiento()) repositorio.limpiarAbandonados();
            });
        } catch (RuntimeException excepcion) {
            org.slf4j.LoggerFactory.getLogger(ServicioCurriculos.class).warn("No se pudo limpiar las cargas de CV pendientes.");
        }
    }

    private long autorizar(UsuarioSesion usuario, long id, boolean esPostulacion) {
        validarId(id);
        if (usuario == null || usuario.idUsuario() <= 0) throw noDisponible();
        if (esPostulacion) return repositorio.identificarAutorizado(usuario, id).orElseThrow(this::noDisponible);
        exigirPostulante(usuario);
        if (!repositorio.pertenece(usuario.idUsuario(), id)) throw noDisponible();
        return id;
    }

    private void exigirPostulante(UsuarioSesion usuario) {
        if (usuario == null || !"postulante".equals(usuario.tipoCuenta()) || usuario.idUsuario() <= 0
                || usuario.idEmpresa() != null) {
            throw regla(HttpStatus.FORBIDDEN, "Necesitas una cuenta de postulante activa para subir un CV.");
        }
    }

    private void validarId(long id) {
        if (id <= 0) throw noDisponible();
    }

    private void bloquear() {
        if (!repositorio.bloquearAlmacenamiento()) {
            throw regla(HttpStatus.TOO_MANY_REQUESTS, "Hay otra carga de CV en curso. Reinténtalo en unos segundos.");
        }
    }

    private String huella(byte[] contenido) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contenido));
        } catch (NoSuchAlgorithmException excepcion) {
            throw new IllegalStateException("SHA-256 no disponible.");
        }
    }

    private ResponseStatusException noDisponible() {
        return regla(HttpStatus.NOT_FOUND, "El CV no está disponible para tu cuenta.");
    }

    private ResponseStatusException regla(HttpStatus estado, String mensaje) {
        return new ResponseStatusException(estado, mensaje);
    }
}
