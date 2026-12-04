# Servidor de PrimerPaso

Spring Boot sirve las vistas Thymeleaf y la API desde una misma aplicación. El JAR incluye las plantillas de `src/main/resources/templates` y el CSS, JavaScript e imágenes de `src/main/resources/static`. La aplicación accede a PostgreSQL mediante JDBC y comprueba la conexión y el esquema al arrancar.

## Ejecución local

Necesitas JDK 21 o superior y PostgreSQL 15 o superior.

1. Instala o actualiza la base según la [guía de base de datos](../db/README.md).
2. Copia [.env.example](.env.example) como `server/.env` y completa los datos de conexión. El archivo usa el formato Java properties. Escribe los valores sin comillas y duplica las barras invertidas (`\\`).
3. Abre una terminal en `server` y arranca la aplicación.

```powershell
.\mvnw.cmd spring-boot:run
```

Cuando Spring termine de arrancar, abre [localhost:8080](http://localhost:8080). Para ensayar el flujo con datos ficticios, consulta la [guía de demostración](../db/README-demostracion.md).

### Configuración

| Variable | Uso |
| --- | --- |
| `PRIMERPASO_BD_URL`, `PRIMERPASO_BD_USUARIO` y `PRIMERPASO_BD_CLAVE` | Conexión JDBC local. La URL predeterminada apunta a la base `PrimerPaso` en `localhost:5432`. |
| `PRIMERPASO_COOKIE_SEGURA` | Usa `false` en HTTP local y `true` al servir mediante HTTPS. |
| `PRIMERPASO_SEGURIDAD_CLAVE` | Clave con la que se calcula la huella HMAC del correo para los límites de acceso. Usa una clave estable para conservar esos límites al reiniciar. |
| `PRIMERPASO_GOOGLE_CLIENT_ID` | Identificador de cliente web de Google para habilitar el registro y el inicio de sesión con Google. |
| `PRIMERPASO_REGISTRO_POSTULANTES` y `PRIMERPASO_REGISTRO_EMPRESAS` | Habilitan por separado el registro de cada tipo de cuenta. |
| `PRIMERPASO_CORS_ORIGENES` | Lista de orígenes, separados por comas, para el acceso de clientes externos a las rutas de registro y sesión. |

## Registro y sesión

`POST /api/registro/postulantes` crea la cuenta y su perfil. `POST /api/registro/empresas` crea la cuenta, la empresa y la membresía inicial de administrador. Cada alta se guarda en una sola transacción. Las contraseñas se almacenan como hashes PBKDF2-HMAC-SHA-256 con sal aleatoria y 600 000 iteraciones.

| Solicitud | Comportamiento |
| --- | --- |
| `GET /api/sesion/seguridad` | Devuelve `tokenCsrf` y, si hace falta, crea una sesión y establece la cookie. |
| `POST /api/sesion` | Recibe `correo`, `contrasena` y `tipoCuenta` (`postulante` o `empresa`) en JSON, junto con la cookie y `X-CSRF-Token`. Si el acceso tiene éxito, renueva el identificador de sesión y el token. |
| `GET /api/sesion` | Revalida la cuenta y devuelve su tipo y, para empresas, la empresa y el rol activos. Una sesión ausente, vencida o revocada recibe `401`. |
| `DELETE /api/sesion` | Requiere la cookie y el token vigente. Invalida la sesión, elimina la cookie y devuelve `204`. |

La cookie `PRIMERPASO_SESION` usa `HttpOnly` y `SameSite=Strict`. La sesión creada para obtener el token vence inicialmente tras cinco minutos de inactividad. Para sesiones autenticadas, el plazo es de 30 minutos. Las respuestas privadas incluyen `Cache-Control: no-store`. Las escrituras protegidas requieren el token CSRF vigente en `X-CSRF-Token`.

Los límites de acceso consideran el correo y el origen de la solicitud. PostgreSQL conserva el contador por correo mediante una huella HMAC. Al superar un límite, la API devuelve `429` con `Retry-After` en segundos.

### Acceso con Google

El backend valida el token de Google, su destinatario y un desafío de un solo uso. El registro conserva el correo verificado y el tipo de cuenta en la misma sesión durante 15 minutos. La cuenta, el perfil o la membresía y el identificador estable de Google (`sub`) se guardan en una sola transacción.

## Permisos y rutas principales

`/panel` dirige la sesión al panel de postulante o de empresa. `FiltroAccesoPanel` protege las rutas privadas y `AccesoSesion` revalida la cuenta y la membresía en PostgreSQL. Las vistas privadas redirigen al inicio de sesión cuando falta una sesión válida y la API devuelve `401`. El tipo de cuenta y la empresa activa de la sesión determinan el acceso a los datos.

| Flujo | Rutas principales | Regla |
| --- | --- | --- |
| Cuenta | `GET /api/cuenta` y `PUT /api/cuenta` | Los postulantes editan su perfil. Solo el administrador puede modificar los datos de la empresa. |
| Búsqueda de vacantes | `/panel/postulante/vacantes` | Muestra vacantes publicadas y vigentes de empresas activas. Permite filtrar por carrera, modalidad, ciudad y habilidad. |
| Gestión de vacantes | `/api/vacantes` | Los administradores y reclutadores gestionan borradores, publicaciones y cierres de su empresa. |
| Postulaciones | `GET /api/postulaciones`, `POST /api/postulaciones` y `PUT /api/postulaciones/{id}/estado` | El postulante envía una carta y consulta sus propias solicitudes. La empresa evalúa las solicitudes de sus vacantes. La restricción única de PostgreSQL impide postulaciones duplicadas para el mismo par de vacante y postulante. |
| Chat | `GET /api/chat` y `POST /api/chat/postulaciones/{id}/mensajes` | La empresa abre la conversación en una postulación seleccionada o contratada. El postulante puede responder desde el primer mensaje de la empresa mientras la postulación siga en uno de esos estados. |
| Contratación | `/api/postulaciones/{id}/ofertas` | Enviar una oferta reserva una plaza. La aceptación permite a la empresa confirmar la contratación. Las operaciones bloquean la vacante en PostgreSQL para coordinar reservas y confirmaciones concurrentes. |

Las actualizaciones de cuenta, vacantes y estado de postulación usan el campo `version` devuelto por la última consulta. Si otro cambio vuelve obsoleta esa versión, la API devuelve `409`.

### CVs en PDF

El postulante envía el archivo a `POST /api/curriculos` con `Content-Type: application/pdf`. El servidor admite hasta 2 MiB y cinco páginas, procesa el archivo de forma aislada y guarda la copia reconstruida y sus páginas de vista previa. El identificador `idCurriculo` permite adjuntarlo a la postulación. La vista previa y la descarga requieren autorización sobre el CV o la postulación asociada.

## Notificaciones e historial

**Notificaciones** (`/panel/notificaciones`) abre la bandeja de avisos de contratación. Cada cuenta guarda sus propias lecturas y consulta el contador en `GET /api/notificaciones/pendientes`. **Mi cuenta → Historial** (`/cuenta/historial`) muestra las acciones de la cuenta, como postulaciones enviadas u ofertas gestionadas.

## Despliegue en Render

El contenedor empaqueta el JAR y activa los perfiles `supabase,render`. Usa `server` como contexto de compilación y `/salud` como ruta de comprobación. El perfil `render` escucha en `PORT` y habilita las cookies `Secure`. [Dockerfile](Dockerfile).

El perfil `supabase` se conecta a la base `postgres` por el puerto 5432, usa el esquema privado `primerpaso` y verifica el certificado y el nombre del servidor con `sslmode=verify-full`. Configura el servidor de PostgreSQL, las credenciales del rol de aplicación y la ruta al certificado CA según la [guía de Supabase](../db/supabase/README.md).

## Pruebas

Ejecuta estos comandos desde `server`. Para las pruebas de JavaScript necesitas Node.js.

```powershell
.\mvnw.cmd verify
node --test src/test/js/*.test.cjs
```

Para las pruebas de integración necesitas Python, el JAR empaquetado y los binarios de PostgreSQL. La variable `PRIMERPASO_PG_BIN` permite indicar el directorio de los binarios. Por ejemplo, la siguiente prueba inicia una instancia temporal y comprueba las notificaciones y el historial.

```powershell
python src/test/python/verificar_actividad.py
```

Consulta los demás [scripts de integración](src/test/python).

## Contribución

Mallqui Liberato Yefrit realizó la migración inicial de las vistas a Thymeleaf y aportó los fragmentos compartidos, las categorías del inicio y las páginas de contacto y error 404. [Agradecimientos](src/main/resources/ACKNOWLEDGMENTS.md).
