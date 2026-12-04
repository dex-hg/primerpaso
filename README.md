# PrimerPaso

Read this in English: [README.EN.md](README.EN.md)

Plataforma web que conecta a estudiantes, egresados y jóvenes profesionales con oportunidades laborales. Incluye espacios para postulantes y empresas.

> **Integridad académica.** PrimerPaso es un proyecto académico y de portafolio. Si eres estudiante, ten en cuenta que presentar este proyecto, total o parcialmente, como trabajo propio puede infringir el código de conducta de tu institución. El autor no se hace responsable de posibles penalizaciones.

## Funciones

- Registro e inicio de sesión por contraseña o Google, con permisos y edición de cuenta según el perfil.
- Búsqueda de vacantes, envío de cartas de presentación y seguimiento de postulaciones.
- Creación, publicación y cierre de vacantes, con revisión de postulaciones por empresa.
- Chat iniciado por la empresa, con historial y bandeja de conversaciones.
- Ofertas, contratación por plazas y cierre de la convocatoria.
- [Bandeja privada de notificaciones e historial personal](server/README.md#notificaciones-e-historial).
- CVs en PDF con subida protegida, reutilización y vista previa privada por páginas.
- Vistas adaptables a móviles con temas oscuro, claro y del sistema. El tema oscuro es el inicial y la elección se recuerda en el navegador.

## Tecnologías

Java 21, Spring Boot, Thymeleaf, PostgreSQL, Bootstrap y JavaScript. El servidor entrega las vistas y la API desde una misma aplicación.

## Ejecución local

Necesitas JDK 21 o superior y PostgreSQL 15 o superior.

1. Para una base nueva, crea `PrimerPaso` y ejecuta [db/primerpaso.sql](db/primerpaso.sql). Si ya tienes una base, aplica solo las migraciones pendientes en orden numérico. [Instalación y actualización](db/README.md#instalación-y-actualización).
2. Copia [server/.env.example](server/.env.example) como `server/.env` y completa los datos de conexión. Git ignora este archivo.
3. Desde la raíz del repositorio, ejecuta estos comandos en PowerShell.

```powershell
cd server
.\mvnw.cmd spring-boot:run
```

Cuando Spring termine de arrancar, abre [localhost:8080](http://localhost:8080).

## Pruebas

Ejecuta las pruebas desde `server`. Las de JavaScript requieren Node.js.

```powershell
.\mvnw.cmd test
node --test src/test/js/*.test.cjs
```

## Documentación

- [Servidor, pruebas y contribuciones](server/README.md)
- [Esquema y migraciones](db/README.md)
- [Cuentas de demostración](db/README-demostracion.md)
- [PostgreSQL en Supabase](db/supabase/README.md)
- [Despliegue en Render](server/README.md#despliegue-en-render)

## Alcance de la versión

El inicio muestra cifras y oportunidades de demostración. La recuperación de contraseña, el envío de mensajes desde el formulario de contacto y las suscripciones siguen pendientes.

Puedes usar, copiar, modificar y redistribuir el software conforme a los términos de la [licencia MIT](LICENSE.txt).
