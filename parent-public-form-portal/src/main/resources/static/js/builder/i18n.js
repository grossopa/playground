// Shared i18n lookup, Portal API client (window.Portal, loaded by portal.js first)
// and tiny DOM helpers for the form builder modules.
const portal = window.Portal;

export const t = portal.t;
export const api = portal.request;
export { portal };

export function $(id) {
  return document.getElementById(id);
}

export function el(tag, className) {
  const node = document.createElement(tag);
  if (className) {
    node.className = className;
  }
  return node;
}
