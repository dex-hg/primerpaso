package com.dextre.primerpaso.configuracion;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.dextre.primerpaso.sesion.AutenticacionGoogle;

@Component
@ConditionalOnProperty(name = "primerpaso.bd.comprobar-al-iniciar", havingValue = "true", matchIfMissing = true)
public class ComprobacionBaseDatos implements ApplicationRunner {

    private static final Logger REGISTRO = LoggerFactory.getLogger(ComprobacionBaseDatos.class);
    private final DataSource fuenteDatos;
    private final JdbcTemplate jdbc;
    private final String clave;
    private final AutenticacionGoogle google;

    public ComprobacionBaseDatos(DataSource fuenteDatos, JdbcTemplate jdbc, AutenticacionGoogle google,
            @Value("${spring.datasource.password}") String clave) {
        this.fuenteDatos = fuenteDatos;
        this.jdbc = jdbc;
        this.google = google;
        this.clave = clave;
    }

    @Override
    public void run(ApplicationArguments argumentos) {
        if (clave == null || clave.isBlank()) {
            throw new IllegalStateException("Configura la contraseña de PostgreSQL para el perfil activo.");
        }
        try (Connection conexion = fuenteDatos.getConnection()) {
            if (!conexion.isValid(5)) {
                throw new IllegalStateException("PostgreSQL no responde a la comprobación de conexión.");
            }
        } catch (SQLException excepcion) {
            throw new IllegalStateException("No se pudo conectar a PostgreSQL. Revisa la conexión del perfil activo.");
        }
        for (String tabla : List.of("users", "candidates", "careers", "skills", "work_areas",
                "companies", "company_members", "candidate_skills", "candidate_work_areas", "company_work_areas",
                "jobs", "job_skills", "applications")) {
            Boolean existe = jdbc.queryForObject("SELECT to_regclass(?) IS NOT NULL", Boolean.class, tabla);
            if (!Boolean.TRUE.equals(existe)) {
                throw new IllegalStateException("Faltan tablas del esquema. Revisa db/primerpaso.sql.");
            }
        }
        Integer columnas = jdbc.queryForObject("""
                SELECT count(*) FROM information_schema.columns
                WHERE table_schema = current_schema() AND table_name = 'company_members'
                AND column_name IN ('first_name_company_member', 'last_name_company_member', 'phone_company_member')
                """, Integer.class);
        if (columnas == null || columnas != 3) {
            throw new IllegalStateException("Faltan las columnas de contacto de company_members. Revisa db/primerpaso.sql.");
        }
        Integer columnasChat = jdbc.queryForObject("""
                SELECT count(*) FROM information_schema.columns
                WHERE table_schema = current_schema() AND table_name = 'mensajes_chat'
                AND column_name IN ('id_mensaje', 'id_postulacion', 'id_emisor', 'id_envio',
                    'nombre_emisor', 'tipo_emisor', 'contenido', 'fecha_envio')
                """, Integer.class);
        if (columnasChat == null || columnasChat != 8) {
            throw new IllegalStateException("Aplica db/migraciones/V001__mensajes_chat.sql antes de iniciar el servidor.");
        }
        Boolean esquemaContratacion = jdbc.queryForObject("""
                SELECT to_regclass('ofertas_contratacion') IS NOT NULL AND to_regclass('avisos_contratacion') IS NOT NULL
                    AND (SELECT count(*) FROM information_schema.columns WHERE table_schema = current_schema()
                        AND table_name = 'jobs' AND column_name IN ('plazas', 'motivo_fin_proceso', 'detalle_cancelacion',
                            'fecha_fin_proceso', 'id_responsable_fin_proceso')) = 5
                """, Boolean.class);
        if (!Boolean.TRUE.equals(esquemaContratacion)) {
            throw new IllegalStateException("Aplica db/migraciones/V002__contratacion.sql antes de iniciar el servidor.");
        }
        Boolean esquemaNotificaciones = jdbc.queryForObject("""
                SELECT to_regclass('lecturas_notificaciones') IS NOT NULL
                """, Boolean.class);
        if (!Boolean.TRUE.equals(esquemaNotificaciones)) {
            throw new IllegalStateException("Aplica db/migraciones/V003__lecturas_notificaciones.sql antes de iniciar el servidor.");
        }
        Boolean esquemaLimites = jdbc.queryForObject("""
                SELECT to_regclass('limites_inicio_sesion') IS NOT NULL
                    AND has_table_privilege(to_regclass('limites_inicio_sesion'), 'SELECT')
                    AND has_table_privilege(to_regclass('limites_inicio_sesion'), 'INSERT')
                    AND has_table_privilege(to_regclass('limites_inicio_sesion'), 'UPDATE')
                    AND has_table_privilege(to_regclass('limites_inicio_sesion'), 'DELETE')
                """, Boolean.class);
        if (!Boolean.TRUE.equals(esquemaLimites)) {
            throw new IllegalStateException("Aplica V004 de seguridad y verifica los permisos del rol de PrimerPaso.");
        }
        Boolean esquemaCurriculos = jdbc.queryForObject("""
                SELECT to_regclass('archivos_curriculo') IS NOT NULL AND to_regclass('paginas_curriculo') IS NOT NULL
                    AND has_table_privilege(to_regclass('archivos_curriculo'), 'SELECT')
                    AND has_table_privilege(to_regclass('archivos_curriculo'), 'INSERT')
                    AND has_table_privilege(to_regclass('paginas_curriculo'), 'SELECT')
                    AND has_table_privilege(to_regclass('paginas_curriculo'), 'INSERT')
                    AND has_table_privilege(to_regclass('resumes'), 'INSERT')
                    AND has_table_privilege(to_regclass('resumes'), 'DELETE')
                    AND has_sequence_privilege(to_regclass('resumes_id_resume_seq'), 'USAGE')
                    AND has_column_privilege(to_regclass('applications'), 'resume_id_application', 'UPDATE')
                """, Boolean.class);
        if (!Boolean.TRUE.equals(esquemaCurriculos)) {
            throw new IllegalStateException("Aplica V005 de CVs y verifica los permisos del rol de PrimerPaso.");
        }
        if (google.habilitada()) {
            Boolean esquemaGoogle = jdbc.queryForObject("""
                    SELECT to_regclass('identidades_google') IS NOT NULL
                        AND has_table_privilege(to_regclass('identidades_google'), 'SELECT')
                        AND has_table_privilege(to_regclass('identidades_google'), 'INSERT')
                        AND EXISTS (SELECT FROM information_schema.columns
                            WHERE table_schema = current_schema() AND table_name = 'users'
                                AND column_name = 'password_hash_user' AND is_nullable = 'YES')
                    """, Boolean.class);
            if (!Boolean.TRUE.equals(esquemaGoogle)) {
                throw new IllegalStateException("Aplica V006 y V007 de Google y verifica los permisos del rol de PrimerPaso.");
            }
        }
        REGISTRO.info("Conexión con PostgreSQL y tablas del proyecto comprobadas.");
    }
}
