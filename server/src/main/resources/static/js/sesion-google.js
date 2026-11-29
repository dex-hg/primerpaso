"use strict";

(() => {
    const nonceEstilos = document.currentScript?.nonce;
    let detenerAjustesBoton;

    const cargarBiblioteca = async () => {
        if (!window.google?.accounts?.id) {
            await new Promise((resolver, rechazar) => {
                const recurso = document.createElement("script");
                // Google copia este nonce al bloque de estilos de su botón.
                if (nonceEstilos) recurso.nonce = nonceEstilos;
                const temporizador = window.setTimeout(() => {
                    recurso.remove();
                    rechazar();
                }, 10000);
                recurso.src = "https://accounts.google.com/gsi/client?hl=es";
                recurso.async = true;
                recurso.addEventListener("load", () => {
                    window.clearTimeout(temporizador);
                    resolver();
                }, { once: true });
                recurso.addEventListener("error", () => {
                    window.clearTimeout(temporizador);
                    rechazar();
                }, { once: true });
                document.head.append(recurso);
            });
        }
        if (!window.google?.accounts?.id) throw new Error("Biblioteca de Google no disponible.");
        return window.google.accounts.id;
    };

    const renderizarBoton = async (contenedor, boton, nonce, callback, texto) => {
        const identidad = await cargarBiblioteca();
        detenerAjustesBoton?.();
        identidad.initialize({ client_id: contenedor.dataset.googleIdCliente, nonce, ux_mode: "popup", callback });
        const raiz = document.documentElement;
        let anchoActual;
        let temaActual;

        const ajustarAspecto = () => {
            // El marco de Google añade 10 px a cada lado del botón.
            const ancho = Math.min(400, boton.clientWidth - 20);
            const tema = raiz.dataset.bsTheme === "dark" ? "outline_dark" : "outline";
            if (boton.hidden || ancho <= 0 || (ancho === anchoActual && tema === temaActual)) return;
            boton.replaceChildren();
            identidad.renderButton(boton, {
                type: "standard", size: "large", shape: "pill", logo_alignment: "center",
                theme: tema, width: String(ancho), text: texto, locale: "es"
            });
            anchoActual = ancho;
            temaActual = tema;
        };

        ajustarAspecto();
        const observarAncho = new ResizeObserver(ajustarAspecto);
        observarAncho.observe(boton);
        const observarTema = new MutationObserver(ajustarAspecto);
        observarTema.observe(raiz, { attributeFilter: ["data-bs-theme"] });
        detenerAjustesBoton = () => {
            observarAncho.disconnect();
            observarTema.disconnect();
        };
    };

    const prepararGoogle = async (contenedor, sesion) => {
        const esVinculo = contenedor.hasAttribute("data-google-vinculacion");
        const botonGoogle = contenedor.querySelector("[data-google-boton]");
        const estado = contenedor.querySelector("[data-google-estado]");
        const reintentar = contenedor.querySelector("[data-google-reintentar]");
        const formulario = contenedor.querySelector("[data-google-formulario]");
        const falloConexion = "No se pudo contactar al servicio de Google. Vuelve a cargar la página.";
        let enCurso = false;

        const informar = (mensaje, esError = false) => sesion.mostrarEstado(estado, mensaje, esError);
        const informarFallo = (mensaje, enfocar = false) => {
            informar(mensaje, true);
            reintentar.hidden = false;
            if (enfocar) reintentar.focus();
        };
        const obtenerMensaje = (resultado) => resultado.estado === 429 ?
            sesion.mensajeError(resultado.estado, resultado.espera) :
            resultado.contenido?.mensaje || "No se pudo completar la solicitud de Google.";

        reintentar.addEventListener("click", () => window.location.reload());

        const recibirCredencial = async ({ credential: credencial } = {}) => {
            if (enCurso || !credencial) return;
            enCurso = true;
            botonGoogle.hidden = true;
            informar(esVinculo ? "Vinculando tu cuenta…" : "Comprobando tu acceso…");
            try {
                const tipoCuenta = document.querySelector('input[name="login-role"]:checked')?.value;
                const datos = esVinculo ? { credencial } : { credencial, tipoCuenta };
                const respuesta = await sesion.solicitarSesion("POST", datos, esVinculo ? "/google/vinculo" : "/google/acceso");
                if (esVinculo && respuesta.estado === 204) {
                    informar("Google está vinculado a tu cuenta.");
                } else if (!esVinculo && respuesta.estado === 200 && sesion.validarUsuario(respuesta.contenido)) {
                    window.location.replace(sesion.obtenerRuta("panel"));
                } else {
                    informarFallo(obtenerMensaje(respuesta), true);
                }
            } catch {
                informarFallo(falloConexion, true);
            }
        };

        const mostrarBoton = async (nonce) => {
            await renderizarBoton(contenedor, botonGoogle, nonce, recibirCredencial, "continue_with");
            informar(esVinculo ? "Selecciona tu cuenta de Google." : "");
        };

        if (esVinculo) {
            informar("Comprobando el vínculo con Google…");
            try {
                const respuesta = await sesion.solicitarSesion("GET", null, "/google/vinculo");
                if (respuesta.estado !== 200) {
                    informarFallo(obtenerMensaje(respuesta));
                    return;
                }
                if (respuesta.contenido.vinculado) {
                    informar("Google está vinculado a tu cuenta.");
                    return;
                }
                formulario.hidden = false;
                informar("");
            } catch {
                informarFallo(falloConexion);
                return;
            }

            const contrasena = formulario.querySelector('input[type="password"]');
            const confirmar = formulario.querySelector('button[type="submit"]');
            formulario.addEventListener("submit", async (evento) => {
                evento.preventDefault();
                if (confirmar.disabled) return;
                const datos = { contrasena: contrasena.value };
                contrasena.value = "";
                contrasena.disabled = confirmar.disabled = true;
                informar("Comprobando tu contraseña…");
                try {
                    const respuesta = await sesion.solicitarSesion("POST", datos, "/google/vinculo/desafio");
                    if (respuesta.estado !== 200 || !respuesta.contenido?.nonce) {
                        informar(respuesta.estado === 401 ? "Revisa tu contraseña e inténtalo nuevamente." :
                            obtenerMensaje(respuesta), true);
                        contrasena.disabled = confirmar.disabled = false;
                        contrasena.focus();
                        return;
                    }
                    formulario.hidden = true;
                    await mostrarBoton(respuesta.contenido.nonce);
                } catch {
                    formulario.hidden = true;
                    informarFallo(falloConexion, true);
                }
            });
            return;
        }

        informar("Preparando el acceso con Google…");
        try {
            if (await sesion.esperarComprobacionInicial()) return;
            const respuesta = await sesion.solicitarSesion("POST", null, "/google/desafio");
            if (respuesta.estado !== 200 || !respuesta.contenido?.nonce) {
                informarFallo(obtenerMensaje(respuesta));
                return;
            }
            await mostrarBoton(respuesta.contenido.nonce);
        } catch {
            informarFallo(falloConexion);
        }
    };

    const prepararRegistro = (contenedor, sesion) => {
        const formulario = contenedor.closest(".registration-shell").querySelector("[data-tipo-registro]");
        const tipoCuenta = formulario.dataset.tipoRegistro;
        const botonGoogle = contenedor.querySelector("[data-google-boton]");
        const estado = contenedor.querySelector("[data-google-estado]");
        const reintentar = contenedor.querySelector("[data-google-reintentar]");
        const cancelar = contenedor.querySelector("[data-google-cancelar]");
        const base = "/api/registro/google";
        let enCurso = false;

        const informar = (mensaje, esError = false) => sesion.mostrarEstado(estado, mensaje, esError);
        const informarFallo = (mensaje, enfocar = false) => {
            botonGoogle.hidden = true;
            reintentar.hidden = false;
            informar(mensaje, true);
            if (enfocar) reintentar.focus();
        };
        const mensajeRespuesta = (respuesta) => respuesta.estado === 429 ?
            sesion.mensajeError(respuesta.estado, respuesta.espera) :
            respuesta.contenido?.mensaje || "No se pudo iniciar el registro con Google.";
        const formularioOcupado = () => formulario.dataset.enviando === "true" || formulario.dataset.registrado === "true";

        const verificar = async ({ credential: credencial } = {}) => {
            if (enCurso || formularioOcupado() || !credencial) return;
            enCurso = true;
            botonGoogle.hidden = true;
            informar("Verificando tu correo con Google…");
            try {
                const respuesta = await sesion.solicitarApi(`${base}/verificar`, "POST", { credencial, tipoCuenta });
                const verificacion = respuesta.contenido;
                if (respuesta.estado !== 200 || !verificacion?.pase || !verificacion?.correo) {
                    informarFallo(mensajeRespuesta(respuesta), true);
                    return;
                }
                if (formularioOcupado()) return;
                window.configurarRegistroGoogle(formulario, verificacion);
                cancelar.hidden = false;
                informar("Correo verificado con Google. Completa los datos para crear tu cuenta.");
            } catch (error) {
                informarFallo(sesion.mensajeConexion(error), true);
            } finally {
                enCurso = false;
            }
        };

        const prepararBoton = async () => {
            if (enCurso || formularioOcupado()) return;
            enCurso = true;
            reintentar.hidden = true;
            botonGoogle.replaceChildren();
            botonGoogle.hidden = false;
            informar("Preparando el registro con Google…");
            try {
                const respuesta = await sesion.solicitarApi(`${base}/desafio/${tipoCuenta}`, "POST");
                if (respuesta.estado !== 200 || !respuesta.contenido?.nonce) {
                    informarFallo(mensajeRespuesta(respuesta));
                    return;
                }
                await renderizarBoton(contenedor, botonGoogle, respuesta.contenido.nonce, verificar, "signup_with");
                informar("");
            } catch (error) {
                informarFallo(sesion.mensajeConexion(error));
            } finally {
                enCurso = false;
            }
        };

        reintentar.addEventListener("click", prepararBoton);
        cancelar.addEventListener("click", () => {
            if (enCurso || formularioOcupado()) return;
            window.configurarRegistroGoogle(formulario, null);
            cancelar.hidden = true;
            prepararBoton();
        });
        formulario.addEventListener("registro-google-vencido", () => {
            informarFallo("Confirma tu cuenta de Google nuevamente para completar el registro.", true);
        });
        prepararBoton();
    };

    document.addEventListener("DOMContentLoaded", () => {
        const contenedor = document.querySelector("[data-google-id-cliente]");
        if (!contenedor) return;
        const sesion = window.sesionPrimerPaso;
        if (contenedor.hasAttribute("data-google-registro")) prepararRegistro(contenedor, sesion);
        else prepararGoogle(contenedor, sesion);
    });
})();
