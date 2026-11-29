# PrimerPaso

El registro, el inicio de sesión, la edición de cuenta, la búsqueda de oportunidades, las postulaciones y la gestión empresarial de vacantes están conectados a PostgreSQL. Las páginas se renderizan con Thymeleaf desde `src/main/resources/templates`; CSS, JavaScript e imágenes están en `src/main/resources/static`. Spring sirve la aplicación desde `http://localhost:8080`. Estos recursos también se incluyen en el JAR.

## Ejecución local

Requisitos: Java 21 o superior, PostgreSQL y la base de datos `PrimerPaso` con las tablas del proyecto.

1. Copiar `server/.env.example` como `server/.env` y completar usuario y contraseña. El archivo usa formato Java properties: los valores no llevan comillas; si una contraseña contiene una barra invertida, escribirla como `\\`.
2. Para una base nueva, ejecutar `db/primerpaso.sql` desde la raíz del proyecto una sola vez. La migración a Thymeleaf no modifica el esquema. Para una base existente, comprobar las tres columnas de datos del reclutador en `company_members`: `first_name_company_member`, `last_name_company_member` y `phone_company_member`. El SQL actual las incluye; el servidor comprueba su presencia al arrancar.
3. Abrir una terminal **dentro de `server`** y ejecutar:

```powershell
.\mvnw.cmd spring-boot:run
```

Abrir `http://localhost:8080`. No es necesario iniciar un segundo servidor para el frontend.

Para una demostración local con cuentas listas para usar, consultar [Cuentas de demostración](../db/README-demostracion.md). El script opcional `db/datos_demostracion.sql` agrega tres empresas con seis vacantes cada una, tres postulantes y quince solicitudes de ejemplo; conserva los datos existentes.

`.env` está excluido de Git. `.env.example` contiene únicamente valores de ejemplo. La aplicación comprueba la conexión y las tablas al arrancar; no crea ni modifica el esquema automáticamente.

En una base existente, aplica las migraciones pendientes en orden hasta [V007 de registro con Google](../db/migraciones/V007__registro_google.sql). Para Supabase, sigue los [pasos de actualización del esquema privado](../db/supabase/README.md#actualizar-una-instalación-existente).

Para publicar el JAR y sus vistas en un Web Service, sigue la [guía de Render](DESPLIEGUE-RENDER.md).

Las plantillas requieren Spring y no se pueden abrir directamente con Live Server. La configuración CORS de la API conserva los orígenes locales de los puertos 5500, 4173 y 8000 para clientes externos; se pueden cambiar mediante `PRIMERPASO_CORS_ORIGENES`.

## Páginas y contribución

Las rutas públicas son `/`, `/iniciar-sesion`, `/registro`, `/registro-postulante`, `/registro-empresa` y `/contacto`. Las rutas `/panel`, `/panel/postulante`, `/panel/empresa` y `/cuenta` requieren una sesión válida. Los enlaces anteriores a `/index.html` y `/html/*.html` redirigen a sus rutas equivalentes; el alias de cuenta también exige autenticación. Una página pública inexistente muestra la plantilla de error 404.

Mallqui Liberato Yefrit realizó la migración de las vistas a Thymeleaf, su organización en `templates` y `static`, los fragmentos compartidos de cabecera y pie, las categorías del inicio renderizadas desde el modelo y las páginas de contacto y error 404. La integración conserva su aporte y lo combina con el registro y las sesiones existentes.

Las categorías, cifras y oportunidades del inicio siguen siendo datos de demostración. El formulario de contacto valida los campos, pero no envía ni guarda mensajes; su información de contacto está por confirmar. La suscripción del pie también sigue pendiente.

## Registro disponible

`POST /api/registro/postulantes` recibe nombres, apellidos, correo, contraseña, aceptación de términos, institución, carrera, condición académica, ciclo o año de egreso, habilidades, intereses y consentimiento de comunicaciones. Un estudiante debe indicar un ciclo entre 1 y 30; un egresado o titulado, un año entre 1950 y el año actual.

`POST /api/registro/empresas` recibe los datos de la empresa y del reclutador, país, identificación fiscal, sector, ciudad, sitio web opcional e intereses. Para Perú se exige un RUC de 11 dígitos. La cuenta del reclutador recibe la membresía de administrador de la empresa registrada.

La cuenta y su perfil, membresía y preferencias se guardan en una transacción. Los correos se normalizan a minúsculas. Las contraseñas nuevas deben tener entre 15 y 128 caracteres; se almacenan con PBKDF2-HMAC-SHA-256, sal aleatoria de 16 bytes y 600 000 iteraciones. Las cuentas existentes mantienen su contraseña. La API devuelve `201` al crear, `400` para datos inválidos, `403` si ese tipo de registro está cerrado, `409` para duplicados y `503` cuando el servicio no puede completar la operación.

Las carreras escritas en el formulario y las opciones seleccionadas se resuelven en sus catálogos sin duplicar nombres. Un catálogo inactivo impide el registro y revierte la transacción. `terms_version_user` usa `registro-v1` para identificar esta versión del formulario; el contenido legal de los enlaces de términos sigue pendiente.

Después del registro por contraseña se puede acceder desde `/iniciar-sesion`, eligiendo el tipo de cuenta registrado. El registro con Google inicia la sesión al crear la cuenta. Los CVs se adjuntan al enviar una postulación. La recuperación de contraseña y el acceso persistente con «Recordarme» siguen pendientes.

## Inicio y cierre de sesión

El inicio comprueba el hash de la contraseña y el estado activo de la cuenta. Un postulante debe tener su perfil; una empresa requiere una membresía activa en una empresa activa. Las credenciales incorrectas, el tipo equivocado y las cuentas no habilitadas devuelven el mismo mensaje con estado `401`.

El acceso se limita a cinco fallos por correo en una ventana de 15 minutos y 25 solicitudes por origen en 15 minutos. El registro comparte un cupo de seis solicitudes por origen entre ambos tipos de cuenta. El endpoint del token CSRF limita la creación de sesiones anónimas. Al superar un cupo, la API devuelve `429` con `Retry-After` en segundos. Los límites por correo quedan en PostgreSQL; define una clave estable para conservarlos entre reinicios.

1. `GET /api/sesion/seguridad` obtiene `tokenCsrf` y una cookie de sesión previa al acceso.
2. `POST /api/sesion` recibe `correo`, `contrasena` y `tipoCuenta` (`postulante` o `empresa`) en JSON. Requiere esa cookie y la cabecera `X-CSRF-Token`. Al autenticar devuelve `200`, cambia el identificador de sesión y renueva el token.
3. `GET /api/sesion` devuelve los datos públicos de la cuenta y, cuando corresponde, la empresa y el rol. Revalida los permisos contra PostgreSQL en cada consulta. Una sesión ausente, vencida o revocada devuelve `401`.
4. `DELETE /api/sesion` requiere la cookie y el token actual, obtenido nuevamente de `/seguridad`. Invalida la sesión, borra la cookie y devuelve `204`.

Después de iniciar sesión, el navegador abre `/panel`. El servidor consulta el tipo de cuenta validado y redirige a `/panel/postulante` o `/panel/empresa`. En `/cuenta` se puede editar el perfil, abrir el historial y cerrar sesión. El menú privado incluye Mi panel, Vacantes, Postulaciones, Mensajes, Notificaciones y Mi cuenta. La marca lleva al panel y no se ofrece un enlace al landing en esa cabecera. Los avisos de sesión solo aparecen durante comprobaciones o errores. El navegador envía la cookie mediante `credentials: include`; no guarda contraseñas ni sesiones en `localStorage` o `sessionStorage`.

### Acceso y registro con Google

Spring verifica el token de Google, su destinatario y un valor de un solo uso que caduca a los cinco minutos. En el registro, el correo verificado y el tipo de cuenta quedan ligados a la misma sesión durante quince minutos. La cuenta, el perfil y el identificador estable de Google `sub` se guardan en una sola transacción. El panel y sus permisos se resuelven con los perfiles y membresías de PrimerPaso. [Validación de tokens de Google](https://developers.google.com/identity/gsi/web/guides/verify-google-id-token).

## Paneles y permisos

Los paneles muestran nombres, correo y tipo de cuenta obtenidos de PostgreSQL. El empresarial también muestra la empresa y el rol actual de la membresía (`administrador` o `reclutador`) y permite gestionar sus vacantes. Los postulantes pueden explorar vacantes y actualizar su formación. Los postulantes pueden enviar cartas de presentación y consultar su historial; las empresas pueden revisar las solicitudes y actualizar su estado. El envío permite adjuntar un PDF o reutilizar un CV anterior. El detalle incorpora un visor por páginas y descarga de la copia reconstruida.

| Ruta | Postulante | Empresa con membresía activa |
| --- | --- | --- |
| `/panel` | Redirige al panel de postulante | Redirige al panel empresarial |
| `/panel/postulante` | Permitida | HTTP 403 |
| `/panel/empresa` | HTTP 403 | Permitida |
| `/panel/postulante/vacantes` y su detalle | Vacantes publicadas vigentes | HTTP 403 |
| `/panel/empresa/vacantes` y sus formularios | HTTP 403 | Solo vacantes de su empresa |
| `/api/vacantes` y sus operaciones | HTTP 403 | Solo vacantes de su empresa |
| `/cuenta` y su alias | Solo datos de su sesión | Solo datos de su sesión |
| `/cuenta/historial` | Acciones propias | Acciones del miembro en la empresa activa |
| `/panel/notificaciones` y su contador | Avisos de postulaciones propias | Avisos de su empresa con lectura por miembro |
| `GET/PUT /api/cuenta` | Datos personales y formación propia | Contacto propio; datos empresariales solo para administradores |
| `/panel/postulante/postulaciones` y su detalle | Solo solicitudes propias | HTTP 403 |
| `/panel/empresa/postulaciones` y su detalle | HTTP 403 | Solo solicitudes recibidas por su empresa |
| `GET /api/postulaciones` y su detalle | Solo solicitudes propias | Solo solicitudes recibidas por su empresa |
| `POST /api/postulaciones` | Enviar carta a una vacante vigente | HTTP 403 |
| `PUT /api/postulaciones/{id}/estado` | HTTP 403 | Evaluar solicitudes de su empresa |
| `/panel/postulante/mensajes` y `/panel/empresa/mensajes` | Solo bandeja de postulante | Solo bandeja de su empresa |
| `/panel/{tipo}/postulaciones/{id}/chat` | Historial propio; responde al primer mensaje de la empresa | Historial de su empresa; inicia en una postulación seleccionada o contratada |
| `GET /api/chat` y `/api/chat/postulaciones/{id}` | Solo conversaciones propias | Solo conversaciones de su empresa |
| `POST /api/chat/postulaciones/{id}/mensajes` | Responder en una postulación seleccionada o contratada | Iniciar o responder en una postulación seleccionada o contratada |
| Otra ruta bajo `/panel/` | HTTP 403 | HTTP 403 |

El filtro `FiltroAccesoPanel` protege las páginas y API privadas antes de ejecutar el controlador. `AccesoSesion` revalida el usuario y la empresa exacta guardados en la sesión. El tipo de cuenta y el identificador de empresa no se toman de parámetros de la URL. Sin sesión, las páginas redirigen a `/iniciar-sesion` y la API devuelve `401` en JSON. Si la cuenta se suspende o la membresía o empresa se desactiva, invalida la sesión y borra la cookie. Una falla temporal de PostgreSQL devuelve HTTP 503 con un mensaje genérico y permite reintentar sin revocar la sesión. Las respuestas privadas, incluidas las redirecciones y errores, usan `Cache-Control: no-store`.

La comprobación del backend se realiza en cada solicitud privada, de acuerdo con la [guía de autorización de OWASP](https://cheatsheetseries.owasp.org/cheatsheets/Authorization_Cheat_Sheet.html). Ambos roles empresariales pueden consultar, crear, editar, publicar y cerrar vacantes de su empresa. El navegador vuelve a comprobar la sesión al restaurar el panel o regresar a su pestaña y oculta los datos ante errores, expiración o cambio de cuenta, empresa o rol.

La cookie `PRIMERPASO_SESION` usa `HttpOnly`, `SameSite=Strict` y ruta `/`. La sesión anónima del token CSRF vence tras cinco minutos de inactividad y la autenticada tras 30 minutos. Las sesiones se guardan en memoria, de modo que reiniciar Spring las cierra. Las respuestas de sesión usan `Cache-Control: no-store`. Los fallos del servicio devuelven `503` sin detalles internos.

En localhost se usa `PRIMERPASO_COOKIE_SEGURA=false`. Al servir mediante HTTPS, configurar `PRIMERPASO_COOKIE_SEGURA=true`. Para probar con un servidor estático, usar el mismo nombre de host en cliente y API: `localhost` en ambos o `127.0.0.1` en ambos.

## Edición de cuenta

`GET /api/cuenta` devuelve la identidad revalidada, datos personales, formación o empresa, una `version` y las carreras disponibles. `PUT /api/cuenta` recibe nombres, apellidos, correo y teléfono opcional, junto con los datos del tipo de cuenta y esa versión. Requiere la cookie y `X-CSRF-Token`; la identidad y la empresa proceden exclusivamente de la sesión.

El postulante puede cambiar ciudad, institución, carrera, condición académica y ciclo o año de egreso. Los estudiantes indican un ciclo entre 1 y 30; los egresados y titulados, un año entre 1950 y el año actual de Lima. Una carrera inactiva puede conservarse si ya pertenece al perfil, pero no seleccionarse como una carrera nueva. El administrador puede actualizar nombre comercial, sector, ciudad y sitio web de su empresa. Un reclutador consulta esos datos y edita únicamente su contacto. La identificación fiscal, el país, el tipo de cuenta y el rol no son editables desde este formulario.

El servidor bloquea y revalida las filas antes de guardar y compara la versión de los datos actuales. Un cambio concurrente devuelve `409`; un correo duplicado revierte toda la operación. Las respuestas y errores no se almacenan en caché. El formulario conserva lo escrito ante errores, permite descartar cambios y ofrece reintentar la carga. El cambio de correo se aplica al siguiente inicio de sesión. El cambio de contraseña sigue pendiente.

## Vacantes para postulantes

`/panel/postulante/vacantes` muestra las oportunidades publicadas, con fecha de publicación alcanzada, sin vencer y de empresas activas. Permite buscar por puesto, descripción, empresa, carrera o nombre de habilidad y combinar filtros de carrera, modalidad, ciudad y habilidad. Cada página muestra hasta nueve resultados, ordenados por publicación más reciente; la paginación conserva los filtros. No se agregan datos de demostración a este listado.

`/panel/postulante/vacantes/{id}` muestra descripción, empresa, modalidad, ubicación, carrera, habilidades y vencimiento. Si la oportunidad se cierra, vence o su empresa se desactiva, deja de aparecer en la búsqueda y el detalle devuelve `404`. No expone correos, miembros de empresa ni versiones de edición. Los filtros inválidos devuelven `400`, y un fallo de PostgreSQL devuelve `503`. El detalle permite enviar una carta de presentación y muestra el enlace a la solicitud si el postulante ya participó.

## Publicación y gestión de vacantes

Desde el panel empresarial, `/panel/empresa/vacantes` lista las oportunidades propias; `/panel/empresa/vacantes/nueva` ofrece **Publicar vacante** como acción principal y **Guardar borrador** como alternativa. `/panel/empresa/vacantes/{id}/editar` muestra la edición o consulta. Ambas formas de creación exigen título, descripción, una carrera activa, entre 1 y 30 habilidades activas sin duplicados, modalidad (`presencial`, `remota` o `hibrida`), ciudad, código de país de dos letras y vencimiento futuro. Los límites son 180 caracteres para el título, 12 000 para la descripción y 120 para la ciudad.

Se puede editar un borrador o una vacante publicada vigente. Los borradores guardados pueden publicarse cuando están completos y vigentes; la publicación directa aplica las mismas validaciones. La empresa puede cerrar la recepción de una vacante publicada, incluso si ya venció. Puede seguir evaluando las solicitudes recibidas hasta que el proceso termine por cobertura de plazas o cancelación. El vencimiento se calcula a partir de `expires_at_job`: no se añade un estado ni se modifica automáticamente la tabla. La interfaz muestra y recibe la fecha en hora de Lima (UTC−5); la API intercambia instantes ISO 8601 con zona horaria.

El módulo reutiliza `jobs` y `job_skills`, sus claves, restricciones y marcas de tiempo existentes. Consulta `careers`, `skills`, `users`, `companies` y `company_members` para validar catálogos y permisos. La migración V002 añade las plazas y el resultado del proceso. La vacante y sus habilidades se guardan en una transacción. La capacidad se puede editar en borradores y queda fijada al publicar. El servidor determina la empresa y el creador desde la sesión y comprueba la pertenencia de cada vacante, además de revalidar la membresía dentro de la operación.

| Método y ruta | Resultado |
| --- | --- |
| `GET /api/vacantes?pagina=0&estado=todos` | `200`, objeto con `vacantes`, `pagina`, `totalPaginas` y `total` |
| `GET /api/vacantes/{id}` | `200`, datos y versión de una vacante propia |
| `POST /api/vacantes` | `201`, nuevo borrador y cabecera `Location` |
| `POST /api/vacantes/publicar` | `201`, nueva vacante publicada y cabecera `Location`; creación, habilidades y publicación en una transacción |
| `PUT /api/vacantes/{id}` | `200`, vacante actualizada |
| `POST /api/vacantes/{id}/publicar` | `200`, vacante publicada |
| `POST /api/vacantes/{id}/cerrar` | `200`, recepción cerrada |
| `POST /api/vacantes/{id}/cancelar-proceso` | `204`, proceso finalizado con motivo de cancelación |

El listado usa páginas de 12 vacantes, numeradas desde cero, y filtros `todos`, `borrador`, `publicada`, `cerrada` y `vencida`. `publicada` incluye únicamente las vigentes y `vencida`, las publicadas cuyo vencimiento ya pasó. Las vacantes se ordenan por creación más reciente.

Las operaciones de escritura reciben `application/json` y requieren la cookie de sesión y `X-CSRF-Token`; obtener el token actual desde `GET /api/sesion/seguridad`. Ejemplo de creación: sustituir los identificadores por opciones activas del formulario y elegir una fecha futura al probar.

```json
{
  "titulo": "Practicante de desarrollo web",
  "descripcion": "Desarrollo y mantenimiento de sistemas web.",
  "idCarrera": 4,
  "habilidades": [8, 9],
  "modalidad": "hibrida",
  "ciudad": "Lima",
  "codigoPais": "PE",
  "plazas": 2,
  "fechaVencimiento": "2027-03-31T04:59:00Z"
}
```

Para editar, enviar los mismos campos y `version` con el valor exacto devuelto por la última consulta. Publicar y cerrar reciben únicamente `{"version":"2026-10-05T14:00:00Z"}`; la fecha es ilustrativa y debe reemplazarse por la versión real. `version` corresponde a `updated_at_job`, cambia con cada modificación y evita sobrescribir una edición concurrente: una versión anterior devuelve `409` y exige recargar. La creación no recibe una versión anterior. Campos ajenos al contrato, como empresa o creador, se rechazan.

La API devuelve `400` para datos, catálogos o parámetros inválidos, `401` sin sesión, `403` por tipo de cuenta o token inválido, `404` si la vacante no está disponible para la empresa, `409` por versión anterior, transición inválida o conflicto de integridad y `503` durante fallos temporales. Los errores no exponen consultas ni credenciales.

La publicación guarda el estado en PostgreSQL y permite encontrar la vacante desde el panel de postulante. El listado para visitantes sin sesión sigue pendiente; las oportunidades y cifras del landing continúan siendo de demostración.

## Postulaciones y revisión empresarial

Desde el detalle de una vacante vigente, el postulante puede enviar una carta de presentación obligatoria de hasta 12 000 caracteres. El texto conserva los párrafos y puede incluir su presentación, motivación, estudios, proyectos y disponibilidad. Solo puede postular una vez por vacante; la carta enviada no es editable. El servidor obtiene al postulante de la sesión y comprueba nuevamente la vigencia de la vacante y la empresa durante la transacción.

`/panel/postulante/postulaciones` muestra las solicitudes propias y `/panel/empresa/postulaciones` las recibidas por la empresa de la sesión. Ambas listas tienen filtros de estado y páginas de 12 resultados, ordenados por fecha de envío. El enlace **Ver postulaciones** de cada vacante empresarial conserva el filtro `idVacante`. Una empresa no puede usar ese filtro para consultar una vacante ajena.

El detalle muestra la carta, fecha y hora de Lima, estado, nombre, correo, teléfono opcional, institución, carrera, condición académica y habilidades actuales del perfil. La carta y su fecha de envío se conservan; los datos del perfil se consultan en su versión actual, identificada así en pantalla. Las solicitudes siguen disponibles para sus participantes después de cerrar o vencer la vacante. Abrir un detalle no cambia su estado.

Los administradores y reclutadores activos de la empresa pueden guardar **En revisión**, **Seleccionada** o **Descartada**. El postulante ve ese estado en su historial. Se permite corregir una evaluación, con control de versión para impedir sobrescrituras concurrentes. El postulante puede retirar una solicitud activa. Las ofertas reservadas requieren resolución antes de cambiar la evaluación. Los resultados de contratación y cierre son consultables en el historial.

| Método y ruta | Resultado |
| --- | --- |
| `POST /api/postulaciones` | `201`, solicitud enviada; JSON con `idVacante` y `cartaPresentacion` |
| `GET /api/postulaciones?pagina=0&estado=todos&idVacante=12` | `200`, historial propio o solicitudes de la empresa; `idVacante` es opcional |
| `GET /api/postulaciones/{id}` | `200`, detalle autorizado de la solicitud |
| `PUT /api/postulaciones/{id}/estado` | `200`, cambio empresarial; JSON con `estado` y la `version` exacta del detalle |

La API requiere sesión y responde con `Cache-Control: no-store`. Las escrituras exigen `X-CSRF-Token`; los campos ajenos al contrato se rechazan. Los errores usan `400` por datos inválidos, `401` por sesión ausente o revocada, `403` por permisos o CSRF, `404` por recursos ajenos o vacantes no vigentes, `409` por duplicados o versiones anteriores y `503` por fallos temporales. La restricción única de PostgreSQL impide duplicados incluso entre envíos simultáneos. La migración V002 incorpora los estados `contratada` y `finalizada`.

## Notificaciones e historial

**Notificaciones** abre la bandeja privada en `/panel/notificaciones`. Las ofertas, respuestas, retiros y resultados de contratación registrados aparecen del más reciente al más antiguo. El filtro **Sin leer** muestra los pendientes. Abrir una notificación lleva a la postulación y la marca como leída. También se puede marcar una por separado o todas las pendientes.

`GET /api/notificaciones/pendientes` devuelve `cantidad`, `idUsuario` e `idEmpresa` de la sesión. El navegador actualiza el contador al abrir una página privada y al volver a la pestaña. Las lecturas se guardan por cuenta, incluso entre reclutadores de una misma empresa. Las acciones de lectura usan formularios POST con el token CSRF y se pueden repetir de forma segura.

**Mi cuenta → Historial** abre `/cuenta/historial`. Muestra vacante, empresa y hora de Lima para postulaciones, respuestas de oferta y retiros del postulante. Para cuentas empresariales muestra sus propias vacantes creadas, ofertas enviadas, contrataciones confirmadas y procesos cancelados. Consulta las fechas y los responsables ya guardados. Los nombres de vacantes y empresas se muestran tal como figuran en el sistema al consultar.

V003 añade `lecturas_notificaciones` y aprovecha los avisos ya registrados en `avisos_contratacion`. Esos avisos aparecen como pendientes hasta que el titular los marque. El alcance actual es la entrega dentro de PrimerPaso.

Para verificar el recorrido con PostgreSQL y cuentas sintéticas, ejecuta desde `server` después de empaquetar el JAR.

```powershell
python src/test/python/verificar_actividad.py
```

El script también acepta `--esquema-anterior` con un archivo SQL previo a V003 que incluya V002. Comprueba privacidad entre empresas y postulantes, token CSRF, conservación de avisos antiguos, paginación, lectura independiente y atribución del historial.

## Verificación

Dentro de `server`:

```powershell
.\mvnw.cmd verify
```

Las pruebas automatizadas cubren validación, contrato HTTP, respuestas de error sin datos internos, normalización, contraseñas, catálogos, rollback, autenticación por tipo de cuenta, revocación de permisos, rotación de sesión y protección CSRF. También renderizan las páginas Thymeleaf, verifican los fragmentos, los recursos y las redirecciones de enlaces anteriores. El contexto de prueba no depende de las credenciales ni de una instancia PostgreSQL disponible.

Las pruebas de paneles comprueban acceso anónimo, tipos cruzados, sesiones corruptas, cambios de rol, revocación, errores temporales, escape de HTML, prefijo de contexto y variantes de URL con codificación o parámetros. Las de vacantes cubren pertenencia empresarial, catálogos, estados, vencimiento, versiones concurrentes, CSRF, contrato JSON y renderizado de formularios y listas. Para verificar el comportamiento de los scripts, ejecutar también desde `server`:

```powershell
node --test src/test/js/*.test.cjs
```

Estas pruebas usan los scripts reales y comprueban reintentos, cambios de identidad, restauración del navegador, cierre de sesión con CSRF, envío y validación de vacantes, cambios de estado y conversión de la fecha de Lima. No sustituyen la verificación de integración con PostgreSQL.

Las pruebas de cuenta cubren permisos, CSRF, validación académica, correos duplicados y versiones concurrentes. Las de oportunidades verifican filtros, paginación, escape de HTML, estados vacíos y detalle no disponible.

La configuración externa sigue la [documentación de Spring Boot](https://docs.spring.io/spring-boot/reference/features/external-config.html). La transacción de registro aplica el rollback de excepciones de ejecución definido por [Spring Framework](https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/transaction/annotation/Transactional.html).
La protección CSRF emplea un token asociado a la sesión, siguiendo el [patrón documentado por Spring Security](https://docs.spring.io/spring-security/reference/features/exploits/csrf.html#csrf-explained-protection).
Las vistas comparten cabecera y pie mediante los [fragmentos de plantilla documentados por Thymeleaf](https://www.thymeleaf.org/doc/tutorials/3.1/usingthymeleaf.html#template-layout).
