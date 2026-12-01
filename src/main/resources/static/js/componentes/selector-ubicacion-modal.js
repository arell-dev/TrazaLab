import { inicializarUbicacion } from "../equipos/ubicacion.js";

export function iniciarSelectorUbicacionModal({ activador, dialogo, campoId, etiqueta, resumen, quitar }) {
  const formulario = dialogo.querySelector("[data-ubicacion-selectores]");
  const torre = formulario.querySelector("[data-ubicacion-torre]");
  const piso = formulario.querySelector("[data-ubicacion-piso]");
  const aula = formulario.querySelector("[data-ubicacion-aula]");
  const cerrar = dialogo.querySelector("[data-cerrar-ubicacion]");
  const confirmar = dialogo.querySelector("[data-confirmar-ubicacion]");
  const ubicacion = inicializarUbicacion(() => {
    torre.setCustomValidity("");
    piso.setCustomValidity("");
    aula.setCustomValidity("");
  }, formulario, false);

  torre.required = true;
  piso.required = true;
  aula.required = true;

  function limpiar() {
    campoId.value = "";
    etiqueta.textContent = "Selecciona un aula";
    resumen.textContent = "";
    resumen.hidden = true;
    quitar.hidden = true;
    activador.classList.remove("reportes-equipo__abrir--seleccionado");
  }

  function confirmarUbicacion() {
    if (!torre.value) {
      torre.reportValidity();
      return;
    }
    if (!piso.value) {
      piso.reportValidity();
      return;
    }
    if (!aula.value) {
      aula.reportValidity();
      return;
    }

    const valores = ubicacion.valores();
    const partes = [
      torre.selectedOptions[0].textContent.trim(),
      piso.selectedOptions[0].textContent.trim()
    ];
    campoId.value = valores.ubicacionId;
    etiqueta.textContent = aula.selectedOptions[0].textContent.trim();
    resumen.textContent = partes.join(" · ");
    resumen.hidden = false;
    quitar.hidden = false;
    activador.classList.add("reportes-equipo__abrir--seleccionado");
    dialogo.close();
  }

  activador.addEventListener("click", () => {
    if (!dialogo.open) {
      dialogo.showModal();
      torre.focus();
    }
  });
  cerrar.addEventListener("click", () => dialogo.close());
  confirmar.addEventListener("click", confirmarUbicacion);
  quitar.addEventListener("click", limpiar);
  dialogo.addEventListener("close", () => activador.focus());

  return { limpiar };
}
