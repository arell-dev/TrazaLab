const buscarMensaje = (campo) => campo.form?.querySelector(`[data-error-campo="${campo.id}"]`);

export const mostrarErrorCampo = (campo, mensaje) => {
  const feedback = buscarMensaje(campo);
  if (!feedback) {
    return;
  }
  feedback.textContent = mensaje;
  feedback.hidden = false;
  feedback.classList.add("d-block");
  campo.setAttribute("aria-invalid", "true");
  campo.classList.add("is-invalid");
};

export const limpiarErrorCampo = (campo) => {
  const feedback = buscarMensaje(campo);
  if (!feedback) {
    return;
  }
  feedback.textContent = "";
  feedback.hidden = true;
  feedback.classList.remove("d-block");
  campo.removeAttribute("aria-invalid");
  campo.classList.remove("is-invalid");
};

const mensajeValidacion = (campo) => {
  if (campo.required && campo.value.trim() === "") {
    return campo.dataset.mensajeRequerido || "Completa este campo.";
  }
  return campo.validity.valid ? "" : campo.validationMessage;
};

export const enfocarErrorFormulario = (formulario) => {
  const campo = Array.from(formulario.querySelectorAll("[aria-invalid='true']"))
    .find((elemento) => elemento.getClientRects().length > 0);
  (campo || formulario.querySelector("[data-error-general]"))?.focus();
};

export const validarCampos = (contenedor) => {
  let primerError;
  contenedor.querySelectorAll("input, select, textarea").forEach((campo) => {
    if (!campo.willValidate || !campo.getClientRects().length || !buscarMensaje(campo)) {
      return;
    }
    const mensaje = mensajeValidacion(campo);
    if (mensaje) {
      mostrarErrorCampo(campo, mensaje);
      primerError ||= campo;
    }
  });
  primerError?.focus();
  return !primerError;
};

export const inicializarValidacion = () => {
  document.querySelectorAll("[data-validacion-formulario]").forEach((formulario) => {
    formulario.querySelectorAll("[data-error-campo]").forEach((feedback) => {
      const campo = document.getElementById(feedback.dataset.errorCampo);
      if (!campo) {
        return;
      }
      feedback.id ||= `${campo.id}-error`;
      const descripciones = (campo.getAttribute("aria-describedby") || "").split(/\s+/).filter(Boolean);
      campo.setAttribute("aria-describedby", [...new Set([...descripciones, feedback.id])].join(" "));
      const mensajeServidor = feedback.textContent.trim();
      if (mensajeServidor) {
        mostrarErrorCampo(campo, mensajeServidor);
      } else {
        feedback.hidden = true;
      }

      ["input", "change"].forEach((evento) => campo.addEventListener(evento, () => {
        if (campo.hasAttribute("aria-invalid")) {
          limpiarErrorCampo(campo);
        }
      }));
    });

    formulario.noValidate = true;
    formulario.addEventListener("submit", (evento) => {
      if (!validarCampos(formulario)) {
        evento.preventDefault();
      }
    });
    if (!formulario.querySelector("[data-step-panel]")) {
      enfocarErrorFormulario(formulario);
    }
  });
};
