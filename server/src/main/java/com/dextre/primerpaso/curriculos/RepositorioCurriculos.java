package com.dextre.primerpaso.curriculos;

import java.util.Optional;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.dextre.primerpaso.curriculos.DatosCurriculos.Documento;
import com.dextre.primerpaso.curriculos.DatosCurriculos.Disponible;
import com.dextre.primerpaso.curriculos.DatosCurriculos.Resumen;
import com.dextre.primerpaso.sesion.DatosSesion.UsuarioSesion;

@Repository
public class RepositorioCurriculos {

    private final JdbcTemplate jdbc;

    public RepositorioCurriculos(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean bloquearAlmacenamiento() {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT pg_try_advisory_xact_lock(724091, 5)", Boolean.class));
    }

    public boolean bloquearPostulante(long idUsuario) {
        return !jdbc.query("""
                SELECT c.id_candidate FROM candidates c JOIN users u ON u.id_user = c.id_candidate
                WHERE c.id_candidate = ? AND u.status_user = 'activo' FOR SHARE OF c, u
                """, (resultado, fila) -> resultado.getLong(1), idUsuario).isEmpty();
    }

    public Optional<Long> buscarHuella(long idUsuario, String huella) {
        return jdbc.query("SELECT id_curriculo FROM archivos_curriculo WHERE id_postulante = ? AND huella_original = ?",
                (resultado, fila) -> resultado.getLong(1), idUsuario, huella).stream().findFirst();
    }

    public List<Disponible> listar(long idUsuario) {
        return jdbc.query("""
                SELECT c.id_curriculo, c.paginas, r.size_bytes_resume, r.uploaded_at_resume,
                    EXISTS (SELECT 1 FROM applications a WHERE a.resume_id_application = c.id_curriculo) AS en_uso
                FROM archivos_curriculo c JOIN resumes r ON r.id_resume = c.id_curriculo
                JOIN users u ON u.id_user = c.id_postulante
                WHERE c.id_postulante = ? AND u.status_user = 'activo'
                    AND (r.uploaded_at_resume >= clock_timestamp() - interval '24 hours'
                        OR EXISTS (SELECT 1 FROM applications a WHERE a.resume_id_application = c.id_curriculo))
                ORDER BY r.uploaded_at_resume DESC, c.id_curriculo DESC LIMIT 10
                """, (resultado, fila) -> new Disponible(resultado.getLong(1), resultado.getInt(2), resultado.getLong(3),
                resultado.getTimestamp(4).toInstant(), resultado.getBoolean(5)), idUsuario);
    }

    public void limpiarAbandonados() {
        jdbc.update("""
                DELETE FROM resumes r USING archivos_curriculo c
                WHERE c.id_curriculo = r.id_resume AND r.uploaded_at_resume < clock_timestamp() - interval '24 hours'
                    AND NOT EXISTS (SELECT 1 FROM applications a WHERE a.resume_id_application = r.id_resume)
                """);
    }

    public long bytesGlobales() {
        return jdbc.queryForObject("SELECT COALESCE(sum(bytes_almacenados), 0) FROM archivos_curriculo", Long.class);
    }

    public boolean excedeCuotaPersonal(long idUsuario, long nuevosBytes) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT count(*) >= 10 OR COALESCE(sum(c.bytes_almacenados), 0) + ? > 16777216
                    OR count(*) FILTER (WHERE NOT EXISTS
                        (SELECT 1 FROM applications a WHERE a.resume_id_application = c.id_curriculo)) >= 3
                FROM archivos_curriculo c WHERE c.id_postulante = ?
                """, Boolean.class, nuevosBytes, idUsuario));
    }

    public Resumen guardar(long idUsuario, String huella, Documento documento) {
        Long identificador = jdbc.queryForObject("""
                INSERT INTO resumes(candidate_id_resume, storage_key_resume, original_name_resume, mime_type_resume,
                    size_bytes_resume) VALUES (?, ?, 'CV.pdf', 'application/pdf', ?) RETURNING id_resume
                """, Long.class, idUsuario, "cv/" + UUID.randomUUID(), documento.pdf().length);
        if (identificador == null) throw new IllegalStateException("No se pudo guardar el CV.");
        jdbc.update("""
                INSERT INTO archivos_curriculo(id_curriculo, id_postulante, huella_original, pdf, paginas,
                    texto, bytes_almacenados) VALUES (?, ?, ?, ?, ?, ?, ?)
                """, identificador, idUsuario, huella, documento.pdf(), documento.imagenes().size(),
                documento.texto(), documento.tamanioTotal());
        for (int indice = 0; indice < documento.imagenes().size(); indice++) {
            jdbc.update("INSERT INTO paginas_curriculo(id_curriculo, numero, imagen) VALUES (?, ?, ?)",
                    identificador, indice + 1, documento.imagenes().get(indice));
        }
        return new Resumen(identificador, documento.imagenes().size(), documento.pdf().length, documento.texto());
    }

    public boolean pertenece(long idUsuario, long idCurriculo) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM archivos_curriculo c JOIN users u ON u.id_user = c.id_postulante
                    JOIN resumes r ON r.id_resume = c.id_curriculo
                    WHERE c.id_curriculo = ? AND c.id_postulante = ? AND u.status_user = 'activo'
                        AND (r.uploaded_at_resume >= clock_timestamp() - interval '24 hours'
                            OR EXISTS (SELECT 1 FROM applications a WHERE a.resume_id_application = c.id_curriculo)))
                """, Boolean.class, idCurriculo, idUsuario));
    }

    public int enlazar(long idUsuario, long idPostulacion, long idCurriculo) {
        return jdbc.update("""
                UPDATE applications SET resume_id_application = ? WHERE id_application = ?
                    AND candidate_id_application = ? AND resume_id_application IS NULL
                """, idCurriculo, idPostulacion, idUsuario);
    }

    public Optional<Long> identificarAutorizado(UsuarioSesion usuario, long idPostulacion) {
        return jdbc.query("""
                SELECT c.id_curriculo FROM applications a JOIN jobs j ON j.id_job = a.job_id_application
                JOIN archivos_curriculo c ON c.id_curriculo = a.resume_id_application
                WHERE a.id_application = ? AND EXISTS (SELECT 1 FROM users solicitante
                    WHERE solicitante.id_user = ? AND solicitante.status_user = 'activo') AND (
                    (? = 'postulante' AND a.candidate_id_application = ?)
                    OR (? = 'empresa' AND j.company_id_job = ? AND a.status_application <> 'retirada'
                        AND EXISTS (SELECT 1 FROM company_members m JOIN companies e
                            ON e.id_company = m.company_id_company_member JOIN users u ON u.id_user = m.user_id_company_member
                            WHERE m.company_id_company_member = j.company_id_job AND m.user_id_company_member = ?
                                AND m.active_company_member AND e.active_company AND u.status_user = 'activo'
                                AND m.role_company_member IN ('administrador', 'reclutador'))))
                """, (resultado, fila) -> resultado.getLong(1), idPostulacion, usuario.idUsuario(), usuario.tipoCuenta(), usuario.idUsuario(),
                usuario.tipoCuenta(), usuario.idEmpresa(), usuario.idUsuario()).stream().findFirst();
    }

    public Resumen consultar(long idCurriculo) {
        return jdbc.queryForObject("""
                SELECT c.id_curriculo, c.paginas, octet_length(c.pdf) AS bytes, c.texto
                FROM archivos_curriculo c WHERE c.id_curriculo = ?
                """, (resultado, fila) -> new Resumen(resultado.getLong(1), resultado.getInt(2),
                resultado.getLong(3), resultado.getString(4)), idCurriculo);
    }

    public Optional<byte[]> leerPdf(long idCurriculo) {
        return jdbc.query("SELECT pdf FROM archivos_curriculo WHERE id_curriculo = ?",
                (resultado, fila) -> resultado.getBytes(1), idCurriculo).stream().findFirst();
    }

    public Optional<byte[]> leerPagina(long idCurriculo, int pagina) {
        return jdbc.query("SELECT imagen FROM paginas_curriculo WHERE id_curriculo = ? AND numero = ?",
                (resultado, fila) -> resultado.getBytes(1), idCurriculo, pagina).stream().findFirst();
    }

    public boolean borrarSinPostulacion(long idUsuario, long idCurriculo) {
        return jdbc.update("""
                DELETE FROM resumes r USING archivos_curriculo c WHERE r.id_resume = c.id_curriculo
                    AND c.id_postulante = ? AND c.id_curriculo = ?
                    AND NOT EXISTS (SELECT 1 FROM applications a WHERE a.resume_id_application = r.id_resume)
                """, idUsuario, idCurriculo) == 1;
    }
}
