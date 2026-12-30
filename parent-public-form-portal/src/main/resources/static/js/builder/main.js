import { $, t } from './i18n.js';
import { normalizeState } from './model.js';
import { store } from './store.js';
import { refresh, setPreviewMode, setStatusUI } from './views.js';
import {
  addDivider, addField, addImage, addSection, addStep, addSubheading, deleteSelected, moveSelected,
  onImageFileChange, onMetaInput, onPublish, onSave, onTypeChange, syncEditorToState, transition
} from './actions.js';

function bindEvents() {
  ['meta-title', 'meta-slug', 'meta-description', 'meta-submit-label', 'meta-success',
    'meta-opens-at', 'meta-closes-at'].forEach(function (id) {
    $(id).addEventListener('input', onMetaInput);
  });
  $('meta-theme').addEventListener('change', onMetaInput);

  ['field-form', 'subheading-form', 'section-form', 'step-form', 'image-form'].forEach(function (id) {
    $(id).addEventListener('input', syncEditorToState);
  });
  $('f-type').addEventListener('change', onTypeChange);
  $('f-required').addEventListener('change', syncEditorToState);
  $('f-width').addEventListener('change', syncEditorToState);
  $('img-file').addEventListener('change', onImageFileChange);
  $('img-width').addEventListener('change', syncEditorToState);

  $('btn-add-field').addEventListener('click', function () {
    addField($('new-field-type').value);
  });
  $('btn-add-subheading').addEventListener('click', addSubheading);
  $('btn-add-divider').addEventListener('click', addDivider);
  $('btn-add-section').addEventListener('click', addSection);
  $('btn-add-image').addEventListener('click', addImage);
  $('btn-add-step').addEventListener('click', addStep);
  $('btn-move-up').addEventListener('click', function () { moveSelected(-1); });
  $('btn-move-down').addEventListener('click', function () { moveSelected(1); });
  $('btn-delete-block').addEventListener('click', deleteSelected);
  $('btn-preview-desktop').addEventListener('click', function () { setPreviewMode('desktop'); });
  $('btn-preview-mobile').addEventListener('click', function () { setPreviewMode('mobile'); });
  $('btn-save').addEventListener('click', onSave);
  $('btn-publish').addEventListener('click', onPublish);
  $('btn-close').addEventListener('click', function () {
    if (window.confirm(t('confirmCloseSimple'))) {
      transition('close');
    }
  });
  $('btn-reopen').addEventListener('click', function () { transition('reopen'); });
}

function init() {
  const root = $('builder');
  if (!root) {
    return;
  }
  store.themeNames = Array.prototype.map.call($('meta-theme').options, function (option) {
    return option.value;
  });
  store.state = normalizeState(JSON.parse(root.dataset.form || '{}'), store.themeNames);
  bindEvents();
  $('meta-title').value = store.state.title;
  $('meta-slug').value = store.state.slug;
  $('meta-slug').placeholder = store.state.id ? '' : t('slugPlaceholderNew');
  $('meta-description').value = store.state.description;
  $('meta-submit-label').value = store.state.settings.submitButtonLabel;
  $('meta-success').value = store.state.settings.successMessage;
  $('meta-opens-at').value = store.state.settings.opensAt;
  $('meta-closes-at').value = store.state.settings.closesAt;
  $('meta-theme').value = store.state.settings.theme;
  setStatusUI();
  store.selected = store.state.layout.length > 0 ? store.state.layout[0] : null;
  refresh();
}

if (document.readyState === 'loading') {
  document.addEventListener('DOMContentLoaded', init);
} else {
  init();
}
