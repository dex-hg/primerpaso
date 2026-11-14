"use strict";

function normalizarTexto(texto) {
    return texto.toLocaleLowerCase("es").normalize("NFD").replace(/[\u0300-\u036f]/g, "").trim();
}

function iniciarBusqueda() {
    const formulario = document.getElementById("job-search-form");
    const campo = document.getElementById("job-search-input");
    const error = document.getElementById("job-search-error");
    const titulo = document.getElementById("titulo-oportunidades");
    const resultados = document.getElementById("search-results-count");
    const estadoVacio = document.getElementById("job-empty-state");
    const restablecer = document.getElementById("clear-search-button");
    if (!formulario || !campo || !error || !titulo || !resultados || !estadoVacio || !restablecer) {
        return;
    }

    const tarjetas = [...document.querySelectorAll("[data-job-card]")].map((tarjeta) => ({
        elemento: tarjeta,
        texto: normalizarTexto(`${tarjeta.textContent} ${tarjeta.dataset.keywords || ""}`)
    }));

    function mostrarError(invalido) {
        campo.classList.toggle("is-invalid", invalido);
        campo.setAttribute("aria-invalid", String(invalido));
        if (invalido) campo.setAttribute("aria-describedby", error.id);
        else campo.removeAttribute("aria-describedby");
        error.hidden = !invalido;
        error.classList.toggle("d-block", invalido);
    }

    function filtrar(consulta) {
        const texto = normalizarTexto(consulta);
        const palabras = texto ? texto.split(/\s+/) : [];
        let cantidad = 0;

        for (const { elemento, texto: contenido } of tarjetas) {
            const coincide = palabras.every((palabra) => contenido.includes(palabra));
            elemento.hidden = !coincide;
            if (coincide) cantidad += 1;
        }

        estadoVacio.hidden = cantidad > 0;
        restablecer.hidden = !texto;
        resultados.textContent = !texto ? "" : cantidad === 1 ?
            `1 ejemplo para «${consulta}».` : `${cantidad} ejemplos para «${consulta}».`;
        titulo.focus({ preventScroll: true });
        titulo.scrollIntoView({ block: "start" });
    }

    formulario.addEventListener("submit", (evento) => {
        evento.preventDefault();
        const consulta = campo.value.trim();
        const invalido = !normalizarTexto(consulta);
        mostrarError(invalido);
        if (invalido) {
            campo.focus();
            return;
        }
        filtrar(consulta);
    });

    campo.addEventListener("input", () => mostrarError(false));

    restablecer.addEventListener("click", () => {
        campo.value = "";
        mostrarError(false);
        filtrar("");
    });

    document.querySelectorAll("[data-search-term]").forEach((enlace) => {
        enlace.addEventListener("click", (evento) => {
            if (evento.ctrlKey || evento.metaKey || evento.shiftKey || evento.altKey) return;
            evento.preventDefault();
            campo.value = enlace.dataset.searchTerm || "";
            mostrarError(false);
            filtrar(campo.value);
        });
    });
}

function iniciarMenuPublico() {
    const menu = document.getElementById("main-navbar");
    menu?.querySelectorAll("a[href*='/#']").forEach((enlace) => {
        enlace.addEventListener("click", () => {
            if (menu.classList.contains("show")) {
                window.bootstrap?.Collapse.getOrCreateInstance(menu, { toggle: false }).hide();
            }
        });
    });
}

document.addEventListener("DOMContentLoaded", () => {
    iniciarBusqueda();
    iniciarMenuPublico();
    const anio = document.getElementById("current-year");
    if (anio) anio.textContent = String(new Date().getFullYear());
});
