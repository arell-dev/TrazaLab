import { inicializarClasificacionSintoma } from "./clasificacion-sintoma.js";

const formulario = document.querySelector("#formulario-edicion-incidencia");

if (formulario) {
  inicializarClasificacionSintoma(formulario);
}
