"use strict";

document.addEventListener("DOMContentLoaded", () => {
    const formulario = document.getElementById("formulario-postulacion") ||
        document.getElementById("formulario-estado-postulacion");
    if (!formulario) return;
    const sesion = window.sesionPrimerPaso;
    const panel = document.getElementById("panel");
    const estado = document.getElementById("postulacion-estado");
    const carta = formulario.elements.namedItem("cartaPresentacion");
    const archivoCurriculo = document.getElementById("archivo-curriculo");
    const curriculoGuardado = document.getElementById("curriculo-guardado");
    const controles = [...formulario.querySelectorAll("input, textarea, select, button")];
    const boton = formulario.querySelector('button[type="submit"]');
    let enProceso = false;
    let archivoAdjunto;
    let idCurriculo;

    if (!sesion || !panel || !estado || !boton) {
        controles.forEach((control) => { control.disabled = true; });
        return;
    }

    if (carta) carta.addEventListener("input", () => carta.setCustomValidity(""));

    const coincideUsuario = (usuario) => sesion.validarUsuario(usuario) &&
        String(usuario.idUsuario) === panel.dataset.idUsuario && usuario.tipoCuenta === panel.dataset.tipoCuenta &&
        (usuario.tipoCuenta !== "empresa" || (String(usuario.idEmpresa) === panel.dataset.idEmpresa &&
            usuario.rolEmpresa === panel.dataset.rolEmpresa));

    const enviar = async (ruta, metodo, datos) => {
        const controlador = new AbortController();
        const plazo = archivoCurriculo?.files?.length ? 40000 : 15000;
        const temporizador = window.setTimeout(() => controlador.abort(), plazo);
        const opciones = { credentials: "include", cache: "no-store", signal: controlador.signal,
            headers: { Accept: "application/json" } };
        try {
            const identidad = await fetch(sesion.obtenerRuta("api/sesion"), opciones);
            if (identidad.status === 401) return { estado: 401 };
            if (identidad.status !== 200) return { estado: identidad.status };
            if (!coincideUsuario(await identidad.json())) {
                document.getElementById("panel-contenido").hidden = true;
                window.location.replace(sesion.obtenerRuta("panel"));
                return { estado: 403 };
            }
            const seguridad = await fetch(sesion.obtenerRuta("api/sesion/seguridad"), opciones);
            if (seguridad.status !== 200) return { estado: seguridad.status };
            const token = (await seguridad.json()).tokenCsrf;
            if (typeof token !== "string" || token.length !== 43) return { estado: 403 };
            const archivo = archivoCurriculo?.files?.[0];
            if (archivo && ruta === "api/postulaciones") {
                if (archivo !== archivoAdjunto || !idCurriculo) {
                    sesion.mostrarEstado(estado, "Revisando y adjuntando tu CV…");
                    const carga = await fetch(sesion.obtenerRuta("api/curriculos"), { ...opciones, method: "POST",
                        headers: { ...opciones.headers, "Content-Type": "application/pdf", "X-CSRF-Token": token }, body: archivo });
                    let contenidoCarga;
                    try { contenidoCarga = await carga.json(); } catch { /* Los errores del proxy pueden no incluir JSON. */ }
                    if (carga.status !== 201) return { estado: carga.status, contenido: contenidoCarga };
                    if (!Number.isSafeInteger(contenidoCarga?.id) || contenidoCarga.id <= 0) throw new Error("CV no confirmado.");
                    idCurriculo = contenidoCarga.id;
                    archivoAdjunto = archivo;
                }
                datos.idCurriculo = idCurriculo;
            }
            const respuesta = await fetch(sesion.obtenerRuta(ruta), { ...opciones, method: metodo,
                headers: { ...opciones.headers, "Content-Type": "application/json", "X-CSRF-Token": token },
                body: JSON.stringify(datos) });
            if (respuesta.status === 404) { archivoAdjunto = undefined; idCurriculo = undefined; }
            let contenido = null;
            try { contenido = await respuesta.json(); } catch { /* Conserva el texto del formulario ante respuestas vacías. */ }
            return { estado: respuesta.status, contenido };
        } finally {
            window.clearTimeout(temporizador);
        }
    };

    formulario.addEventListener("submit", async (evento) => {
        evento.preventDefault();
        if (enProceso) return;
        if (carta) carta.setCustomValidity(carta.value.trim() ? "" : "Escribe tu carta de presentación.");
        const archivo = archivoCurriculo?.files?.[0];
        if (archivo && (!/\.pdf$/i.test(archivo.name) || archivo.size <= 0 || archivo.size > 2 * 1024 * 1024)) {
            sesion.mostrarEstado(estado, "Adjunta un PDF no vacío de hasta 2 MiB.", true);
            archivoCurriculo.focus();
            return;
        }
        if (!formulario.reportValidity()) return;
        const esPostulacion = Boolean(carta);
        const identificador = esPostulacion ? formulario.dataset.idVacante : formulario.dataset.idPostulacion;
        if (!/^[1-9][0-9]*$/.test(identificador || "")) {
            sesion.mostrarEstado(estado, "Recarga la página para comprobar la vacante o postulación.", true);
            return;
        }
        const datos = esPostulacion ? { idVacante: identificador, cartaPresentacion: carta.value.trim() } :
            { estado: formulario.elements.namedItem("estado").value, version: formulario.dataset.version };
        if (esPostulacion && !archivo && curriculoGuardado?.value) {
            const elegido = Number(curriculoGuardado.value);
            if (!Number.isSafeInteger(elegido) || elegido <= 0) return;
            datos.idCurriculo = elegido;
        }
        const deshabilitados = controles.map((control) => control.disabled);
        const textoBoton = boton.textContent;
        enProceso = true;
        formulario.setAttribute("aria-busy", "true");
        controles.forEach((control) => { control.disabled = true; });
        boton.textContent = esPostulacion ? "Enviando…" : "Guardando…";
        sesion.mostrarEstado(estado, esPostulacion ? "Enviando tu postulación…" : "Actualizando el estado…");
        try {
            const resultado = await enviar(esPostulacion ? "api/postulaciones" :
                `api/postulaciones/${identificador}/estado`, esPostulacion ? "POST" : "PUT", datos);
            if (resultado.estado === 401) {
                document.getElementById("panel-contenido").hidden = true;
                window.location.replace(sesion.obtenerRuta("iniciar-sesion"));
                return;
            }
            const id = resultado.contenido?.postulacion?.id;
            if ([200, 201].includes(resultado.estado) && Number.isSafeInteger(id) && id > 0) {
                window.location.assign(sesion.obtenerRuta(`panel/${panel.dataset.tipoCuenta}/postulaciones/${id}`));
                return;
            }
            const mensaje = resultado.contenido?.mensaje || "No se pudo completar la operación. Conservamos lo escrito; revisa tus postulaciones o recarga para comprobar el resultado.";
            sesion.mostrarEstado(estado, mensaje, true);
        } catch (error) {
            sesion.mostrarEstado(estado, error.name === "AbortError" ?
                "La solicitud tardó demasiado. Conservamos lo escrito; comprueba el resultado en Postulaciones antes de reenviar." :
                "No se pudo contactar al servidor. Conservamos lo escrito; comprueba el resultado antes de reenviar.", true);
        } finally {
            enProceso = false;
            formulario.setAttribute("aria-busy", "false");
            controles.forEach((control, indice) => { control.disabled = deshabilitados[indice]; });
            boton.textContent = textoBoton;
        }
    });
});
