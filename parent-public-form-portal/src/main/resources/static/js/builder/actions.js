import { $, api, portal, t } from './i18n.js';
import {
  TYPE_META, WIDTHS, IMAGE_MAX_BYTES, appendBlock, collectFields, fieldBlock, fieldBlocks,
  isImageUrl, locate, optInt, parseOptions, toApiLayout
} from './model.js';
import { kindLabel, typeLabel } from './labels.js';
import { store } from './store.js';
import {
  hideAlert, populateEditor, refresh, renderPreview, setStatusUI, showAlert, updateLayoutList
} from './views.js';

function markDirty() {
  if (!store.dirty) {
    store.dirty = true;
    $('dirty-flag').hidden = false;
  }
}

function clearDirty() {
  store.dirty = false;
  $('dirty-flag').hidden = true;
}

export function setBusy(value) {
  store.busy = value;
  ['btn-save', 'btn-publish', 'btn-close', 'btn-reopen'].forEach(function (id) {
    $(id).disabled = value;
  });
}

export function syncEditorToState() {
  if (store.syncing || !store.selected) {
    return;
  }
  const block = store.selected;
  if (block.kind === 'FIELD') {
    const meta = TYPE_META[block.type];
    block.label = $('f-label').value;
    block.key = $('f-key').value.trim();
    block.required = block.type === 'CONSENT' ? true : $('f-required').checked;
    block.placeholder = $('f-placeholder').value;
    block.helpText = $('f-help').value;
    block.width = WIDTHS.indexOf($('f-width').value) >= 0 ? $('f-width').value : 'FULL';
    block.options = meta.options ? parseOptions($('f-options').value) : [];

    const c = {};
    if (meta.length) {
      const minL = optInt($('f-minlength').value);
      const maxL = optInt($('f-maxlength').value);
      if (minL != null) {
        c.minLength = minL;
      }
      if (maxL != null) {
        c.maxLength = maxL;
      }
    }
    if (meta.pattern) {
      const pattern = $('f-pattern').value.trim();
      if (pattern) {
        c.pattern = pattern;
      }
    }
    if (meta.range) {
      const minV = $('f-minvalue').value.trim();
      const maxV = $('f-maxvalue').value.trim();
      if (minV) {
        c.minValue = minV;
      }
      if (maxV) {
        c.maxValue = maxV;
      }
    }
    if (meta.selected) {
      const minS = optInt($('f-minselected').value);
      const maxS = optInt($('f-maxselected').value);
      if (minS != null) {
        c.minSelected = minS;
      }
      if (maxS != null) {
        c.maxSelected = maxS;
      }
    }
    block.constraints = c;
  } else if (block.kind === 'SUBHEADING') {
    block.title = $('sh-title').value;
  } else if (block.kind === 'SECTION') {
    block.title = $('sec-title').value;
    block.description = $('sec-desc').value;
  } else if (block.kind === 'STEP') {
    block.title = $('step-title').value;
    block.description = $('step-desc').value;
  } else if (block.kind === 'IMAGE') {
    block.title = $('img-title').value;
    block.alt = $('img-alt').value;
    block.width = WIDTHS.indexOf($('img-width').value) >= 0 ? $('img-width').value : 'FULL';
  } else {
    return;
  }
  markDirty();
  updateLayoutList();
  renderPreview();
}

export function onTypeChange() {
  if (store.syncing || !store.selected || store.selected.kind !== 'FIELD') {
    return;
  }
  const block = store.selected;
  const newType = $('f-type').value;
  if (!TYPE_META[newType] || newType === block.type) {
    return;
  }
  const meta = TYPE_META[newType];
  block.type = newType;
  if (meta.options) {
    if (!block.options || block.options.length === 0) {
      block.options = [t('defaultOption1'), t('defaultOption2')];
    }
  } else {
    block.options = [];
  }
  block.constraints = {};
  if (newType === 'CONSENT') {
    block.required = true;
  }
  refresh();
  markDirty();
}

export function addField(type) {
  if (!TYPE_META[type]) {
    type = 'TEXT';
  }
  const meta = TYPE_META[type];
  const base = type.toLowerCase();
  let n = fieldBlocks(store.state.layout).length + 1;
  const existing = {};
  fieldBlocks(store.state.layout).forEach(function (f) { existing[f.key] = true; });
  let key = base + '_' + n;
  while (existing[key]) {
    n += 1;
    key = base + '_' + n;
  }
  const block = fieldBlock({
    key: key,
    type: type,
    label: typeLabel(type),
    required: type === 'CONSENT',
    placeholder: null,
    helpText: null,
    options: meta.options ? [t('defaultOption1'), t('defaultOption2')] : [],
    constraints: {}
  }, 'FULL');
  appendBlock(store.state.layout, store.selected, block);
  store.selected = block;
  refresh();
  markDirty();
  $('f-label').focus();
  $('f-label').select();
}

export function addSubheading() {
  const block = { kind: 'SUBHEADING', title: t('defaultSubheading') };
  appendBlock(store.state.layout, store.selected, block);
  store.selected = block;
  refresh();
  markDirty();
  $('sh-title').focus();
  $('sh-title').select();
}

export function addDivider() {
  const block = { kind: 'DIVIDER' };
  appendBlock(store.state.layout, store.selected, block);
  store.selected = block;
  refresh();
  markDirty();
}

export function addSection() {
  const block = { kind: 'SECTION', title: t('defaultSection'), description: '', blocks: [] };
  appendBlock(store.state.layout, store.selected, block);
  store.selected = block;
  refresh();
  markDirty();
  $('sec-title').focus();
  $('sec-title').select();
}

export function addImage() {
  const block = { kind: 'IMAGE', width: 'FULL', title: '', alt: '', image: '' };
  appendBlock(store.state.layout, store.selected, block);
  store.selected = block;
  refresh();
  markDirty();
  $('img-file').focus();
}

export function addStep() {
  const hasOther = store.state.layout.some(function (block) {
    return block.kind !== 'STEP';
  });
  if (hasOther) {
    showAlert('error', t('stepNeedsEmptyLayout'));
    return;
  }
  const block = { kind: 'STEP', title: t('defaultStep'), description: '', blocks: [] };
  appendBlock(store.state.layout, store.selected, block);
  store.selected = block;
  refresh();
  markDirty();
  $('step-title').focus();
  $('step-title').select();
}

function approxKb(bytes) {
  return Math.max(1, Math.round(bytes / 1024));
}

export function onImageFileChange() {
  const input = $('img-file');
  const file = input.files && input.files[0];
  if (!file || !store.selected || store.selected.kind !== 'IMAGE') {
    return;
  }
  if (file.type && !/^image\/(png|jpeg|webp)$/.test(file.type)) {
    showAlert('error', t('imageTypeInvalid'));
    input.value = '';
    return;
  }
  if (file.size > IMAGE_MAX_BYTES) {
    showAlert('error', t('imageTooLarge'));
    input.value = '';
    return;
  }
  const block = store.selected;
  const form = new FormData();
  form.append('file', file);
  $('img-status').textContent = t('imageUploading');
  portal.upload('/api/admin/uploads', form).then(function (data) {
    if (!isImageUrl(data && data.url) || !locate(block, store.state.layout)) {
      populateEditor(block);
      return;
    }
    block.image = data.url;
    markDirty();
    refresh();
    hideAlert();
    $('img-status').textContent = t('imageLoaded', approxKb(data.size));
    input.value = '';
  }).catch(function (err) {
    input.value = '';
    if (locate(block, store.state.layout)) {
      populateEditor(block);
    }
    showAlert('error', err.message);
  });
}

export function moveSelected(delta) {
  if (!store.selected) {
    return;
  }
  const pos = locate(store.selected, store.state.layout);
  if (!pos) {
    return;
  }
  const target = pos.index + delta;
  if (target < 0 || target >= pos.list.length) {
    return;
  }
  const tmp = pos.list[target];
  pos.list[target] = pos.list[pos.index];
  pos.list[pos.index] = tmp;
  markDirty();
  updateLayoutList();
  populateEditor(store.selected);
  renderPreview();
}

export function deleteSelected() {
  if (!store.selected) {
    return;
  }
  const block = store.selected;
  let confirmed;
  if (block.kind === 'FIELD') {
    const name = block.label || t('unnamed');
    confirmed = window.confirm(t('confirmDeleteField', name));
  } else if (block.kind === 'SECTION') {
    const name = block.title || t('unnamedSection');
    confirmed = window.confirm(t('confirmDeleteSection', name));
  } else if (block.kind === 'STEP') {
    const name = block.title || t('unnamedStep');
    confirmed = window.confirm(t('confirmDeleteStep', name));
  } else if (block.kind === 'SUBHEADING') {
    const name = block.title || t('unnamedSubheading');
    confirmed = window.confirm(t('confirmDeleteBlock', kindLabel('SUBHEADING'), name));
  } else if (block.kind === 'IMAGE') {
    const name = block.title || t('unnamedImage');
    confirmed = window.confirm(t('confirmDeleteBlock', kindLabel('IMAGE'), name));
  } else {
    confirmed = window.confirm(t('confirmDeleteBlock', kindLabel('DIVIDER'), kindLabel('DIVIDER')));
  }
  if (!confirmed) {
    return;
  }
  const pos = locate(block, store.state.layout);
  if (!pos) {
    return;
  }
  pos.list.splice(pos.index, 1);
  store.selected = pos.list[pos.index] || pos.list[pos.index - 1] || null;
  markDirty();
  refresh();
}

export function collectMeta() {
  store.state.title = $('meta-title').value;
  store.state.slug = $('meta-slug').value.trim();
  store.state.description = $('meta-description').value;
  store.state.settings.submitButtonLabel = $('meta-submit-label').value;
  store.state.settings.successMessage = $('meta-success').value;
  const theme = $('meta-theme').value;
  store.state.settings.theme = store.themeNames.indexOf(theme) >= 0 ? theme : 'DEFAULT';
  store.state.settings.opensAt = $('meta-opens-at').value.trim();
  store.state.settings.closesAt = $('meta-closes-at').value.trim();
}

export function onMetaInput() {
  collectMeta();
  markDirty();
  renderPreview();
}

function buildPayload() {
  collectMeta();
  return {
    title: store.state.title,
    slug: store.state.slug,
    description: store.state.description,
    settings: {
      submitButtonLabel: store.state.settings.submitButtonLabel,
      successMessage: store.state.settings.successMessage,
      theme: store.state.settings.theme,
      opensAt: store.state.settings.opensAt || null,
      closesAt: store.state.settings.closesAt || null
    },
    schema: {
      fields: collectFields(store.state.layout),
      layout: toApiLayout(store.state.layout)
    },
    version: store.state.id ? store.state.version : null
  };
}

function persist() {
  if (store.busy) {
    return Promise.resolve(null);
  }
  hideAlert();
  const payload = buildPayload();
  setBusy(true);
  const request = store.state.id
    ? api('PUT', '/api/admin/forms/' + encodeURIComponent(store.state.id), payload)
    : api('POST', '/api/admin/forms', payload);
  return request.then(function (res) {
    setBusy(false);
    if (res) {
      store.state.id = res.id;
      store.state.slug = res.slug;
      store.state.status = res.status;
      store.state.version = res.version;
      $('meta-slug').value = res.slug;
    }
    clearDirty();
    return res;
  }).catch(function (err) {
    setBusy(false);
    showAlert('error', err.message, err.errors);
    return null;
  });
}

export function onSave() {
  const wasNew = !store.state.id;
  persist().then(function (res) {
    if (!res) {
      return;
    }
    if (wasNew) {
      window.location.assign('/admin/forms/' + encodeURIComponent(res.id) + '/edit');
      return;
    }
    setStatusUI();
    showAlert('success', t('saved'));
  });
}

export function onPublish() {
  if (store.busy) {
    return;
  }
  const needPersist = !store.state.id || store.dirty;
  const chain = needPersist ? persist() : Promise.resolve({ id: store.state.id });
  chain.then(function (res) {
    if (!res) {
      return null;
    }
    setBusy(true);
    return api('POST', '/api/admin/forms/' + encodeURIComponent(res.id) + '/publish')
      .then(function () {
        window.location.assign('/admin/forms/' + encodeURIComponent(res.id) + '/edit');
      })
      .catch(function (err) {
        setBusy(false);
        showAlert('error', err.message, err.errors);
      });
  });
}

export function transition(action) {
  if (store.busy || !store.state.id) {
    return;
  }
  hideAlert();
  setBusy(true);
  api('POST', '/api/admin/forms/' + encodeURIComponent(store.state.id) + '/' + action)
    .then(function () {
      window.location.reload();
    })
    .catch(function (err) {
      setBusy(false);
      showAlert('error', err.message, err.errors);
    });
}
