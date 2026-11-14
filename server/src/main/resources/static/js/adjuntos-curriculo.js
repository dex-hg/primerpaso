"use strict";

document.addEventListener("DOMContentLoaded", () => {
    const selector = document.getElementById("curriculo-guardado");
    if (!selector) return;
    const archivo = document.getElementById("archivo-curriculo");
    const gestion = document.getElementById("curriculo-gestion");
    const descargar = document.getElementById("curriculo-descargar");
    const eliminar = document.getElementById("curriculo-eliminar");
    const estado = document.getElementById("curriculo-biblioteca-estado");
    const panel = document.getElementById("panel");
    const formulario = document.getElementById("formulario-postulacion");
    const sesion = window.sesionPrimerPaso;
    if (!sesion) return;
    let documentos = [];
    let ocupada = false;

    const informar = (mensaje) => { estado.textContent = mensaje; };
    const opciones = () => ({ credentials: "same-origin", cache: "no-store", headers: { Accept: "application/json" },
        signal: AbortSignal.timeout(15000) });
    const comprobarIdentidad = async () => {
        const respuesta = await fetch(sesion.obtenerRuta("api/sesion"), opciones());
        if (respuesta.status !== 200) throw new Error("Inicia sesión para consultar tus CVs.");
        const usuario = await respuesta.json();
        if (!sesion.validarUsuario(usuario) || usuario.tipoCuenta !== "postulante" ||
            String(usuario.idUsuario) !== panel.dataset.idUsuario) throw new Error("La cuenta cambió. Recarga la página.");
    };
    const actualizar = () => {
        const documento = documentos.find((elemento) => String(elemento.id) === selector.value);
        gestion.hidden = !documento;
        if (documento) {
            descargar.href = sesion.obtenerRuta(`api/curriculos/${documento.id}/pdf`);
            eliminar.hidden = documento.enUso;
        } else {
            descargar.removeAttribute("href");
        }
    };
    const cargar = async () => {
        if (ocupada) return;
        ocupada = true;
        selector.disabled = true;
        informar("Consultando tus CVs anteriores…");
        try {
            await comprobarIdentidad();
            const respuesta = await fetch(sesion.obtenerRuta("api/curriculos"), opciones());
            if (respuesta.status !== 200) throw new Error("No se pudieron cargar los CVs anteriores. Puedes subir uno nuevo.");
            const datos = await respuesta.json();
            if (!Array.isArray(datos) || datos.length > 10 || datos.some((dato) =>
                !Number.isSafeInteger(dato.id) || dato.id <= 0 || !Number.isInteger(dato.paginas) ||
                dato.paginas < 1 || dato.paginas > 5 || !Number.isFinite(dato.bytes) || dato.bytes <= 0 ||
                typeof dato.enUso !== "boolean" || !Number.isFinite(Date.parse(dato.fechaCarga)))) {
                throw new Error("No se pudo comprobar la lista de CVs. Puedes subir un PDF nuevo.");
            }
            documentos = datos;
            selector.replaceChildren(new Option("Sin CV anterior", ""));
            datos.forEach((dato) => {
                const fecha = new Date(dato.fechaCarga).toLocaleString("es-PE", { timeZone: "America/Lima" });
                selector.add(new Option(`CV del ${fecha} · ${dato.paginas} pág. · ${Math.ceil(dato.bytes / 1024)} KiB`, String(dato.id)));
            });
            informar(datos.length ? "Elige el CV que deseas adjuntar o selecciona un PDF nuevo." : "Aún no has subido un CV.");
        } catch (error) {
            informar(error.name === "TimeoutError" ? "La consulta tardó demasiado. Puedes subir un PDF nuevo." : error.message);
        } finally {
            ocupada = false;
            selector.disabled = formulario.getAttribute("aria-busy") === "true";
            actualizar();
        }
    };
    selector.addEventListener("change", () => {
        if (selector.value) archivo.value = "";
        actualizar();
    });
    archivo.addEventListener("change", () => {
        if (archivo.files.length) selector.value = "";
        actualizar();
    });
    eliminar.addEventListener("click", async () => {
        const documento = documentos.find((elemento) => String(elemento.id) === selector.value);
        if (!documento || documento.enUso || ocupada || formulario.getAttribute("aria-busy") === "true") return;
        ocupada = true;
        formulario.setAttribute("aria-busy", "true");
        const controles = [...formulario.querySelectorAll("input, textarea, select, button")];
        const deshabilitados = controles.map((control) => control.disabled);
        controles.forEach((control) => { control.disabled = true; });
        try {
            await comprobarIdentidad();
            const seguridad = await fetch(sesion.obtenerRuta("api/sesion/seguridad"), opciones());
            if (seguridad.status !== 200) throw new Error("Recarga la página para comprobar la sesión.");
            const token = (await seguridad.json()).tokenCsrf;
            if (typeof token !== "string" || token.length !== 43) throw new Error("Recarga la página para comprobar la sesión.");
            const respuesta = await fetch(sesion.obtenerRuta(`api/curriculos/${documento.id}`), {
                ...opciones(), method: "DELETE", headers: { Accept: "application/json", "X-CSRF-Token": token } });
            if (respuesta.status !== 204) {
                let mensaje;
                try { mensaje = (await respuesta.json()).mensaje; } catch { /* Mensaje de respaldo. */ }
                throw new Error(mensaje || "No se pudo eliminar el CV. Recarga la página para comprobarlo.");
            }
            documentos = documentos.filter((elemento) => elemento.id !== documento.id);
            selector.querySelector(`option[value="${documento.id}"]`)?.remove();
            selector.value = "";
            actualizar();
            informar("CV sin enviar eliminado.");
        } catch (error) {
            informar(error.name === "TimeoutError" ? "La operación tardó demasiado. Recarga para comprobar el resultado." : error.message);
        } finally {
            ocupada = false;
            formulario.setAttribute("aria-busy", "false");
            controles.forEach((control, indice) => { control.disabled = deshabilitados[indice]; });
        }
    });
    cargar();
});
