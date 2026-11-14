"use strict";

const prueba = require("node:test");
const comprobar = require("node:assert/strict");
const { readFileSync: leerArchivo } = require("node:fs");
const { resolve: resolverRuta } = require("node:path");
const { createContext: crearContexto, runInContext: ejecutarContexto } = require("node:vm");
const codigo = leerArchivo(resolverRuta(__dirname, "../../main/resources/static/js/curriculos.js"), "utf8");

const elemento = (datos = {}) => {
    const escuchas = new Map();
    return { hidden: true, disabled: false, textContent: "", atributos: {}, dataset: {},
        addEventListener(tipo, escucha) { escuchas.set(tipo, escucha); },
        emitir(tipo) { return escuchas.get(tipo)?.(); },
        setAttribute(nombre, valor) { this.atributos[nombre] = valor; },
        removeAttribute(nombre) { delete this.atributos[nombre]; if (nombre === "src") delete this.src; },
        focus() { this.enfocado = true; }, ...datos };
};
const respuesta = (estado, datos, tipo = "application/json") => ({ status: estado,
    headers: { get: (nombre) => nombre === "Content-Type" ? tipo : undefined },
    json: async () => datos, blob: async () => ({ size: 100 }) });
const imagen = () => respuesta(200, null, "image/jpeg");

function preparar(respuestas = [], ruta = "/primerpaso/api/postulaciones/15/curriculo") {
    const abrir = elemento({ hidden: false });
    const contenido = elemento();
    const estado = elemento();
    const foto = elemento({ parentElement: { classList: { toggle() {} } } });
    const anterior = elemento();
    const siguiente = elemento();
    const contador = elemento();
    const texto = elemento();
    const cerrar = elemento();
    const zoom = elemento();
    const elementos = { "[data-abrir-curriculo]": abrir, "[data-contenido-curriculo]": contenido,
        "[data-estado-curriculo]": estado, "[data-imagen-curriculo]": foto,
        "[data-pagina-anterior]": anterior, "[data-pagina-siguiente]": siguiente,
        "[data-contador-paginas]": contador, "[data-texto-curriculo]": texto,
        "[data-cerrar-curriculo]": cerrar, "[data-zoom-curriculo]": zoom };
    const visor = { dataset: { rutaCurriculo: ruta }, querySelector: (selector) => elementos[selector] };
    const solicitudes = [], pendientes = [...respuestas], revocadas = [], eventos = {};
    let creadas = 0;
    class Ruta extends URL {
        static createObjectURL() { return `blob:prueba-${++creadas}`; }
        static revokeObjectURL(valor) { revocadas.push(valor); }
    }
    const contexto = crearContexto({ URL: Ruta, AbortController, Number, Error,
        document: { querySelector: () => visor, addEventListener: (tipo, escucha) => escucha() },
        window: { location: { origin: "http://localhost:8080" }, setTimeout, clearTimeout,
            addEventListener: (nombre, escucha) => { eventos[nombre] = escucha; },
            sesionPrimerPaso: { mostrarEstado: (destino, mensaje) => { destino.textContent = mensaje; destino.hidden = false; } } },
        fetch: async (url, opciones) => {
            solicitudes.push({ url, ...opciones });
            comprobar.ok(pendientes.length, `Solicitud inesperada: ${url}`);
            const proxima = pendientes.shift();
            return typeof proxima === "function" ? proxima() : proxima;
        } });
    ejecutarContexto(codigo, contexto);
    return { abrir, contenido, estado, foto, anterior, siguiente, contador, texto, cerrar,
        solicitudes, revocadas, eventos, pendientes };
}

prueba("carga páginas bajo demanda con sesión, sin caché y sin interpretar texto como HTML", async () => {
    const entorno = preparar([respuesta(200, { paginas: 2, texto: "<script>CV de prueba</script>" }), imagen(), imagen()]);
    comprobar.equal(entorno.solicitudes.length, 0);
    await entorno.abrir.emitir("click");
    comprobar.equal(entorno.contenido.hidden, false);
    comprobar.equal(entorno.texto.textContent, "<script>CV de prueba</script>");
    comprobar.equal(entorno.foto.src, "blob:prueba-1");
    comprobar.equal(entorno.anterior.disabled, true);
    comprobar.equal(entorno.cerrar.enfocado, true);
    await entorno.siguiente.emitir("click");
    comprobar.equal(entorno.solicitudes[2].url, "http://localhost:8080/primerpaso/api/postulaciones/15/curriculo/paginas/2");
    comprobar.equal(entorno.siguiente.disabled, true);
    comprobar.equal(entorno.contador.textContent, "Página 2 de 2");
    comprobar.deepEqual(entorno.revocadas, ["blob:prueba-1"]);
    comprobar.ok(entorno.solicitudes.every((solicitud) => solicitud.cache === "no-store" && solicitud.credentials === "same-origin"));
});

prueba("descarta la página y el texto previos cuando el acceso deja de estar permitido", async () => {
    const entorno = preparar([respuesta(200, { paginas: 2, texto: "Privado" }), imagen(), respuesta(401, {})]);
    await entorno.abrir.emitir("click");
    await entorno.siguiente.emitir("click");
    comprobar.equal(entorno.contenido.hidden, true);
    comprobar.equal(entorno.texto.textContent, "");
    comprobar.equal(entorno.foto.src, undefined);
    comprobar.equal(entorno.abrir.hidden, false);
    comprobar.match(entorno.estado.textContent, /sesión terminó/);
});

prueba("ocultar el visor o salir de la página libera las imágenes y borra el texto", async () => {
    const entorno = preparar([respuesta(200, { paginas: 1, texto: "Privado" }), imagen()]);
    await entorno.abrir.emitir("click");
    entorno.cerrar.emitir("click");
    comprobar.equal(entorno.texto.textContent, "");
    comprobar.equal(entorno.contenido.hidden, true);
    comprobar.equal(entorno.abrir.enfocado, true);
    comprobar.deepEqual(entorno.revocadas, ["blob:prueba-1"]);
    entorno.eventos.pagehide();
    comprobar.equal(entorno.abrir.atributos["aria-expanded"], "false");
});

prueba("rechaza rutas externas y cantidades de páginas inesperadas", async () => {
    const externa = preparar([], "https://example.test/api/postulaciones/15/curriculo");
    comprobar.equal(externa.abrir.disabled, true);
    const exceso = preparar([respuesta(200, { paginas: 100 })]);
    await exceso.abrir.emitir("click");
    comprobar.equal(exceso.solicitudes.length, 1);
    comprobar.equal(exceso.contenido.hidden, true);
    comprobar.match(exceso.estado.textContent, /no está disponible/);
});

prueba("el doble clic comparte una sola operación y un error permite reintentar", async () => {
    let resolver;
    const entorno = preparar([() => new Promise((terminar) => { resolver = terminar; })]);
    const primera = entorno.abrir.emitir("click");
    await entorno.abrir.emitir("click");
    comprobar.equal(entorno.solicitudes.length, 1);
    resolver(respuesta(503, {}));
    await primera;
    comprobar.equal(entorno.abrir.disabled, false);
    comprobar.match(entorno.estado.textContent, /Vuelve a intentarlo/);
});
