# PrimerPaso

Read this in Spanish: [README.md](README.md)

PrimerPaso is a web platform that connects students, graduates, and early-career professionals with job opportunities. It provides separate areas for applicants and employers.

> **Academic integrity.** PrimerPaso is an academic project and part of my portfolio. If you are a student, please note that submitting this project, in whole or in part, as your own work may violate your institution's code of conduct. The author is not responsible for any resulting penalties.

## Features

- Sign up and sign in with a password or Google, with account settings and permissions based on account type.
- Job search, cover letter submissions, and application tracking.
- Tools for employers to create, publish, and close job postings and review applications.
- Employer-initiated chats, with a conversation inbox and message history.
- Job offers and hiring, with support for multiple openings per posting and closing the recruitment process.
- [Private notification inbox and personal activity history](server/README.md#notificaciones-e-historial).
- Protected PDF résumé uploads, reuse, and private page-by-page previews.
- Mobile-friendly views with dark, light, and system themes. Dark is the default, and the browser remembers your choice.

## Tech stack

Java 21, Spring Boot, Thymeleaf, PostgreSQL, Bootstrap, and JavaScript. The server delivers the views and the API from a single application.

## Run locally

You need JDK 21 or later and PostgreSQL 15 or later.

1. For a fresh install, create an empty `PrimerPaso` database and run [db/primerpaso.sql](db/primerpaso.sql). To upgrade an existing database, apply only the pending migrations in version order. [Installation and upgrade guide (Spanish)](db/README.md#instalación-y-actualización).
2. Copy [server/.env.example](server/.env.example) to `server/.env` and fill in the connection settings. Git ignores this file.
3. Run these commands in PowerShell from the repository root.

```powershell
cd server
.\mvnw.cmd spring-boot:run
```

Once Spring starts, open [localhost:8080](http://localhost:8080).

## Tests

Run the tests from `server`. The JavaScript tests require Node.js.

```powershell
.\mvnw.cmd test
node --test src/test/js/*.test.cjs
```

## Documentation

The guides below are in Spanish.

- [Server, tests, and contributions](server/README.md)
- [Database schema and migrations](db/README.md)
- [Demo accounts](db/README-demostracion.md)
- [PostgreSQL on Supabase](db/supabase/README.md)
- [Deployment on Render](server/README.md#despliegue-en-render)

## Current scope

The home page shows sample figures and job openings. Password recovery, message delivery from the contact form, and subscriptions are still pending.

You may use, copy, modify, and redistribute the software under the terms of the [MIT License](LICENSE.txt).
