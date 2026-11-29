import { enfocarErrorFormulario, limpiarErrorCampo, mostrarErrorCampo } from "../componentes/validacion-formularios.js";

document.querySelectorAll("[data-diagnostico]").forEach((formulario) => {
  const resultado = formulario.elements.resultado;
  const accion = formulario.elements.accion;
  const fallaHistorica = formulario.elements.fallaId;
  const tipoFalla = formulario.elements.tipoFallaId;
  const grupoHistorico = formulario.querySelector("[data-grupo-falla-historica]");
  const grupoTipo = formulario.querySelector("[data-grupo-tipo-falla]");

  const actualizarCampo = (grupo, campo, visible, requerido, conservarError) => {
    const mostrar = visible || (conservarError && campo.classList.contains("is-invalid"));
    grupo.hidden = !mostrar;
    campo.disabled = !mostrar;
    campo.required = requerido;
    if (!mostrar) {
      limpiarErrorCampo(campo);
    }
  };

  const actualizar = (conservarError = false) => {
    const confirmaFalla = resultado.value === "FALLA_CONFIRMADA";
    const registraFallaNueva = confirmaFalla && !fallaHistorica?.value;
    accion.required = resultado.value === "SIN_FALLA_COMPROBADA";
    if (fallaHistorica) {
      actualizarCampo(grupoHistorico, fallaHistorica, confirmaFalla, false, conservarError);
    }
    actualizarCampo(grupoTipo, tipoFalla, registraFallaNueva, registraFallaNueva, conservarError);
  };

  resultado.addEventListener("change", () => actualizar());
  fallaHistorica?.addEventListener("change", () => actualizar());
  actualizar(true);
});

// El servidor conserva el formulario rechazado y señala qué ventana debe reabrirse.
document.querySelectorAll(".modal[data-abrir-modal='true']").forEach((modal) => {
  modal.addEventListener("shown.bs.modal", () => {
    enfocarErrorFormulario(modal.querySelector("form"));
  }, { once: true });
  bootstrap.Modal.getOrCreateInstance(modal).show();
});

document.querySelectorAll(".modal [data-validacion-formulario]").forEach((formulario) => {
  formulario.querySelectorAll("input, select, textarea").forEach((campo) => {
    campo.addEventListener("blur", () => {
      if (campo.willValidate && campo.required && !campo.value.trim()) {
        mostrarErrorCampo(campo, campo.dataset.mensajeRequerido || "Completa este campo.");
      }
    });
  });
});
