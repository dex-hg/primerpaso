"use strict";

document.addEventListener("DOMContentLoaded", () => {
    const visor = document.querySelector("[data-ruta-curriculo]");
    const abrir = visor?.querySelector("[data-abrir-curriculo]");
    if (!abrir) return;
    const contenido = visor.querySelector("[data-contenido-curriculo]");
    const estado = visor.querySelector("[data-estado-curriculo]");
    const imagen = visor.querySelector("[data-imagen-curriculo]");
    const anterior = visor.querySelector("[data-pagina-anterior]");
    const siguiente = visor.querySelector("[data-pagina-siguiente]");
    const contador = visor.querySelector("[data-contador-paginas]");
    const texto = visor.querySelector("[data-texto-curriculo]");
    const cerrar = visor.querySelector("[data-cerrar-curriculo]");
    const zoom = visor.querySelector("[data-zoom-curriculo]");
    const sesion = window.sesionPrimerPaso;
    const ruta = new URL(visor.dataset.rutaCurriculo, window.location.origin);
    if (!sesion || ruta.origin !== window.location.origin || !/\/api\/postulaciones\/[1-9][0-9]*\/curriculo$/.test(ruta.pathname)) {
        abrir.disabled = true;
        return;
    }
    let total = 0;
    let pagina = 1;
    let enProceso = false;
    let controlador;
    let imagenActual;
    let generacion = 0;

    const informar = (mensaje, error = false) => sesion.mostrarEstado(estado, mensaje, error);
    const actualizarBotones = () => {
        anterior.disabled = enProceso || pagina <= 1;
        siguiente.disabled = enProceso || pagina >= total;
        abrir.disabled = enProceso;
        contenido.setAttribute("aria-busy", String(enProceso));
    };
    const liberarImagen = () => {
        imagen.hidden = true;
        imagen.removeAttribute("src");
        if (imagenActual) URL.revokeObjectURL(imagenActual);
        imagenActual = undefined;
    };
    const cargar = async (destino, solicitudInicial = false) => {
        if (enProceso || !Number.isInteger(destino) || destino < 1 || (!solicitudInicial && destino > total)) return;
        const turno = ++generacion;
        controlador = new AbortController();
        const temporizador = window.setTimeout(() => controlador.abort(), 15000);
        enProceso = true;
        actualizarBotones();
        informar("Cargando CV…");
        try {
            const opciones = { credentials: "same-origin", cache: "no-store", signal: controlador.signal };
            if (solicitudInicial) {
                const respuesta = await fetch(ruta.href, { ...opciones, headers: { Accept: "application/json" } });
                if (respuesta.status !== 200) throw new Error(await explicarError(respuesta));
                const datos = await respuesta.json();
                if (!Number.isInteger(datos.paginas) || datos.paginas < 1 || datos.paginas > 5) throw new Error("El CV no está disponible.");
                total = datos.paginas;
                texto.textContent = typeof datos.texto === "string" && datos.texto.trim() ? datos.texto :
                    "Este PDF no tiene texto extraíble. Consulta las páginas o descarga la copia PDF.";
            }
            const respuesta = await fetch(`${ruta.href}/paginas/${destino}`, { ...opciones, headers: { Accept: "image/jpeg" } });
            if (respuesta.status !== 200) throw new Error(await explicarError(respuesta));
            if (respuesta.headers.get("Content-Type")?.split(";")[0] !== "image/jpeg") throw new Error("No se pudo cargar la página del CV.");
            const archivo = await respuesta.blob();
            if (archivo.size > 2 * 1024 * 1024) throw new Error("La página del CV es demasiado grande.");
            if (turno !== generacion) return;
            liberarImagen();
            imagenActual = URL.createObjectURL(archivo);
            pagina = destino;
            imagen.alt = `CV adjunto, página ${pagina} de ${total}`;
            imagen.src = imagenActual;
            imagen.hidden = false;
            contenido.hidden = false;
            abrir.hidden = true;
            abrir.setAttribute("aria-expanded", "true");
            contador.textContent = `Página ${pagina} de ${total}`;
            informar(`Página ${pagina} de ${total}.`);
            if (solicitudInicial) cerrar.focus();
        } catch (error) {
            if (turno === generacion) {
                informar(error.name === "AbortError" ? "La carga tardó demasiado. Vuelve a intentarlo." : error.message, true);
                // Ocultar datos anteriores si la sesión o el permiso cambiaron.
                liberarImagen();
                texto.textContent = "";
                contenido.hidden = true;
                abrir.hidden = false;
                abrir.textContent = "Reintentar vista previa";
                abrir.setAttribute("aria-expanded", "false");
            }
        } finally {
            window.clearTimeout(temporizador);
            if (turno === generacion) {
                enProceso = false;
                actualizarBotones();
            }
        }
    };

    async function explicarError(respuesta) {
        if (respuesta.status === 401) return "Tu sesión terminó. Inicia sesión para ver el CV.";
        if ([403, 404].includes(respuesta.status)) return "El CV ya no está disponible para tu cuenta.";
        if (respuesta.status === 429) return "Hay demasiadas consultas de CV. Espera antes de reintentar.";
        return "No se pudo cargar el CV. Vuelve a intentarlo.";
    }

    const ocultar = () => {
        generacion++;
        controlador?.abort();
        enProceso = false;
        liberarImagen();
        texto.textContent = "";
        contenido.hidden = true;
        estado.hidden = true;
        abrir.hidden = false;
        abrir.setAttribute("aria-expanded", "false");
        actualizarBotones();
    };
    abrir.addEventListener("click", () => cargar(1, true));
    anterior.addEventListener("click", () => cargar(pagina - 1));
    siguiente.addEventListener("click", () => cargar(pagina + 1));
    cerrar.addEventListener("click", () => { ocultar(); abrir.focus(); });
    zoom.addEventListener("change", () => imagen.parentElement.classList.toggle("curriculo-ampliado", zoom.value === "ampliar"));
    imagen.addEventListener("error", () => informar("No se pudo mostrar la imagen. Vuelve a abrir el CV o descarga la copia PDF.", true));
    window.addEventListener("pagehide", ocultar);
});
