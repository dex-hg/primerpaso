# Base de datos de PrimerPaso

PrimerPaso usa PostgreSQL 15 o superior. El esquema completo ya incluye los cambios de V001 a V007. [primerpaso.sql](primerpaso.sql).

## Esquema

| Área | Tablas principales y relaciones |
| --- | --- |
| Cuentas y empresas | `users` contiene las cuentas. `candidates` guarda los perfiles de postulante y `company_members` vincula las cuentas empresariales con `companies`. `identidades_google` asocia una cuenta con su identidad de Google. |
| Catálogos | `careers`, `skills` y `work_areas` organizan carreras, habilidades y áreas de trabajo, que se vinculan con los perfiles o las vacantes según corresponda. |
| Vacantes y postulaciones | `jobs` contiene las vacantes de cada empresa. `applications` vincula a un postulante con una vacante y exige que el par sea único. |
| CVs | `resumes` registra los CV de cada postulante y permite asociarlos a sus postulaciones. `archivos_curriculo` guarda el PDF reconstruido y `paginas_curriculo` contiene sus páginas para la vista previa. |
| Chat, contratación y notificaciones | `mensajes_chat`, `ofertas_contratacion` y `avisos_contratacion` se vinculan a la postulación. `lecturas_notificaciones` registra qué avisos ha leído cada cuenta. |

## Instalación y actualización

El servidor verifica el esquema al arrancar. La instalación y las migraciones se ejecutan manualmente.

### Base nueva

Crea una base vacía llamada `PrimerPaso` y aplica el esquema completo una vez. Ejecuta estos comandos desde la raíz del repositorio. Ajusta el usuario de PostgreSQL con la opción `-U` según tu instalación.

```powershell
createdb -h localhost -U postgres PrimerPaso
psql -X -h localhost -U postgres -d PrimerPaso -v ON_ERROR_STOP=1 -f db/primerpaso.sql
```

Para añadir datos ficticios después de crear el esquema, consulta la [guía de demostración](README-demostracion.md).

### Base existente

Respalda la base y aplica solo las migraciones pendientes, en orden numérico y antes de iniciar el servidor actualizado. Usa la conexión del ejemplo anterior y pasa cada archivo de migración a `psql` con `-f`.

En copias antiguas, comprueba que `company_members` incluya `first_name_company_member`, `last_name_company_member` y `phone_company_member`. El servidor también valida esas columnas al arrancar.

## Migraciones

| Archivo | Cambio |
| --- | --- |
| [V001](migraciones/V001__mensajes_chat.sql) | Añade los mensajes por postulación y sus índices. |
| [V002](migraciones/V002__contratacion.sql) | Añade plazas, ofertas y avisos de contratación. Amplía los estados de las postulaciones y registra el resultado de la convocatoria. |
| [V003](migraciones/V003__lecturas_notificaciones.sql) | Registra la lectura de cada aviso por cuenta. |
| [V004](migraciones/V004__limites_inicio_sesion.sql) | Guarda contadores temporales de intentos de inicio de sesión. |
| [V005](migraciones/V005__curriculos_pdf.sql) | Añade el almacenamiento de PDF reconstruidos y de páginas para la vista previa de los CV. |
| [V006](migraciones/V006__identidades_google.sql) | Vincula una cuenta de PrimerPaso con su identificador de Google. |
| [V007](migraciones/V007__registro_google.sql) | Permite registrar cuentas con Google sin exigir una contraseña local. |

## Supabase

Para instalar o actualizar el esquema privado `primerpaso` y los permisos del rol de la aplicación, consulta la [guía de Supabase](supabase/README.md).
