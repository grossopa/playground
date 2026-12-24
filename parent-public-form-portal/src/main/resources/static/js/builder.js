(function () {
  'use strict';

  var TYPE_META = {
    TEXT: { length: true, pattern: true, maxLength: 200 },
    TEXTAREA: { length: true, pattern: true, maxLength: 2000 },
    EMAIL: {},
    PHONE: {},
    NUMBER: {
      range: true, minLabelKey: 'minNumberLabel', maxLabelKey: 'maxNumberLabel',
      minPlaceholderKey: 'minNumberPlaceholder', maxPlaceholderKey: 'maxNumberPlaceholder'
    },
    DATE: {
      range: true, minLabelKey: 'minDateLabel', maxLabelKey: 'maxDateLabel',
      minPlaceholder: 'YYYY-MM-DD', maxPlaceholder: 'YYYY-MM-DD'
    },
    SELECT: { options: true },
    RADIO: { options: true },
    CHECKBOX: { options: true, selected: true },
    CONSENT: {}
  };

  var portal = window.Portal;
  var t = portal.t;
  var api = portal.request;

  var state = null;
  var selected = -1;
  var dirty = false;
  var busy = false;
  var syncing = false;

  function $(id) {
    return document.getElementById(id);
  }

  function typeLabel(type) {
    return t('fieldType.' + (TYPE_META[type] ? type : 'TEXT'));
  }

  function typePlaceholder(meta, key) {
    if (!meta) {
      return '';
    }
    return meta[key + 'Key'] ? t(meta[key + 'Key']) : (meta[key] || '');
  }

  function showAlert(kind, message, errors) {
    var box = $('builder-alert');
    box.textContent = '';
    box.className = 'alert ' + (kind === 'success' ? 'success' : 'error');
    var line = document.createElement('div');
    line.textContent = message;
    box.appendChild(line);
    if (errors && errors.length) {
      var ul = document.createElement('ul');
      ul.className = 'alert-list';
      errors.forEach(function (item) {
        var li = document.createElement('li');
        li.textContent = item;
        ul.appendChild(li);
      });
      box.appendChild(ul);
    }
    box.hidden = false;
    box.scrollIntoView({ block: 'center', behavior: 'smooth' });
  }

  function hideAlert() {
    var box = $('builder-alert');
    box.hidden = true;
    box.textContent = '';
  }

  function markDirty() {
    if (!dirty) {
      dirty = true;
      $('dirty-flag').hidden = false;
    }
  }

  function clearDirty() {
    dirty = false;
    $('dirty-flag').hidden = true;
  }

  function normalizeField(f) {
    return {
      key: f.key || '',
      type: TYPE_META[f.type] ? f.type : 'TEXT',
      label: f.label || '',
      required: !!f.required,
      placeholder: f.placeholder != null ? f.placeholder : null,
      helpText: f.helpText != null ? f.helpText : null,
      options: Array.isArray(f.options) ? f.options.slice() : [],
      constraints: f.constraints ? Object.assign({}, f.constraints) : {}
    };
  }

  function normalizeState(raw) {
    var settings = raw.settings || {};
    return {
      id: raw.id || null,
      slug: raw.slug || '',
      status: raw.status || 'DRAFT',
      version: raw.version || 0,
      title: raw.title || '',
      description: raw.description || '',
      settings: {
        submitButtonLabel: settings.submitButtonLabel || t('defaultSubmitLabel'),
        successMessage: settings.successMessage || t('defaultSuccessMessage')
      },
      fields: Array.isArray(raw.fields) ? raw.fields.map(normalizeField) : []
    };
  }

  function optInt(value) {
    if (value === '' || value == null) {
      return null;
    }
    var n = Number(value);
    return Number.isInteger(n) ? n : null;
  }

  function parseOptions(text) {
    return text.split('\n')
      .map(function (line) { return line.trim(); })
      .filter(function (line) { return line.length > 0; });
  }

  function updateFieldList() {
    var list = $('field-list');
    list.textContent = '';
    state.fields.forEach(function (field, index) {
      var li = document.createElement('li');
      li.className = 'field-item' + (index === selected ? ' selected' : '');
      li.tabIndex = 0;
      li.setAttribute('role', 'button');

      var num = document.createElement('span');
      num.className = 'field-num';
      num.textContent = String(index + 1);

      var info = document.createElement('div');
      info.className = 'field-info';
      var name = document.createElement('span');
      name.className = 'field-name';
      name.textContent = field.label || t('unnamedField');
      var sub = document.createElement('span');
      sub.className = 'field-meta muted small';
      sub.textContent = typeLabel(field.type) + ' · ' + (field.key || '?') + (field.required ? ' · ' + t('required') : '');
      info.appendChild(name);
      info.appendChild(sub);

      li.appendChild(num);
      li.appendChild(info);
      li.addEventListener('click', function () { selectField(index); });
      li.addEventListener('keydown', function (ev) {
        if (ev.key === 'Enter' || ev.key === ' ') {
          ev.preventDefault();
          selectField(index);
        }
      });
      list.appendChild(li);
    });
    $('field-empty').hidden = state.fields.length > 0;
    $('field-count').textContent = t('fieldCount', state.fields.length);
  }

  function populateEditor(field) {
    if (!field) {
      $('field-form').hidden = true;
      $('editor-empty').hidden = false;
      return;
    }
    syncing = true;
    var meta = TYPE_META[field.type];
    var c = field.constraints || {};

    $('editor-empty').hidden = true;
    $('field-form').hidden = false;
    $('f-label').value = field.label || '';
    $('f-key').value = field.key || '';
    $('f-type').value = field.type;
    $('f-required').checked = !!field.required;
    $('f-placeholder').value = field.placeholder || '';
    $('f-help').value = field.helpText || '';

    $('f-required-wrap').hidden = field.type === 'CONSENT';
    $('f-required-hint').textContent = field.type === 'CONSENT'
      ? t('consentAlwaysRequired')
      : t('requiredHintOff');

    $('f-options-wrap').hidden = !meta.options;
    $('f-options').value = meta.options ? (field.options || []).join('\n') : '';

    $('f-minlen-wrap').hidden = !meta.length;
    $('f-maxlen-wrap').hidden = !meta.length;
    $('f-minlength').value = meta.length && c.minLength != null ? c.minLength : '';
    $('f-maxlength').value = meta.length ? (c.maxLength != null ? c.maxLength : meta.maxLength) : '';

    $('f-pattern-wrap').hidden = !meta.pattern;
    $('f-pattern').value = meta.pattern && c.pattern ? c.pattern : '';

    var showRange = !!meta.range;
    $('f-minvalue-wrap').hidden = !showRange;
    $('f-maxvalue-wrap').hidden = !showRange;
    if (showRange) {
      $('f-minvalue-label').textContent = t(meta.minLabelKey);
      $('f-maxvalue-label').textContent = t(meta.maxLabelKey);
      $('f-minvalue').placeholder = typePlaceholder(meta, 'minPlaceholder');
      $('f-maxvalue').placeholder = typePlaceholder(meta, 'maxPlaceholder');
      $('f-minvalue').value = c.minValue != null ? c.minValue : '';
      $('f-maxvalue').value = c.maxValue != null ? c.maxValue : '';
    }

    var showSelected = !!meta.selected;
    $('f-minselected-wrap').hidden = !showSelected;
    $('f-maxselected-wrap').hidden = !showSelected;
    if (showSelected) {
      $('f-minselected').value = c.minSelected != null ? c.minSelected : '';
      $('f-maxselected').value = c.maxSelected != null ? c.maxSelected : '';
    }
    syncing = false;
  }

  function selectField(index) {
    selected = index;
    updateFieldList();
    populateEditor(state.fields[index]);
  }

  function syncEditorToState() {
    if (syncing) {
      return;
    }
    var field = selected >= 0 ? state.fields[selected] : null;
    if (!field) {
      return;
    }
    var meta = TYPE_META[field.type];
    field.label = $('f-label').value;
    field.key = $('f-key').value.trim();
    field.required = field.type === 'CONSENT' ? true : $('f-required').checked;
    field.placeholder = $('f-placeholder').value;
    field.helpText = $('f-help').value;
    field.options = meta.options ? parseOptions($('f-options').value) : [];

    var c = {};
    if (meta.length) {
      var minL = optInt($('f-minlength').value);
      var maxL = optInt($('f-maxlength').value);
      if (minL != null) {
        c.minLength = minL;
      }
      if (maxL != null) {
        c.maxLength = maxL;
      }
    }
    if (meta.pattern) {
      var pattern = $('f-pattern').value.trim();
      if (pattern) {
        c.pattern = pattern;
      }
    }
    if (meta.range) {
      var minV = $('f-minvalue').value.trim();
      var maxV = $('f-maxvalue').value.trim();
      if (minV) {
        c.minValue = minV;
      }
      if (maxV) {
        c.maxValue = maxV;
      }
    }
    if (meta.selected) {
      var minS = optInt($('f-minselected').value);
      var maxS = optInt($('f-maxselected').value);
      if (minS != null) {
        c.minSelected = minS;
      }
      if (maxS != null) {
        c.maxSelected = maxS;
      }
    }
    field.constraints = c;
    markDirty();
    updateFieldList();
  }

  function onTypeChange() {
    if (syncing) {
      return;
    }
    var field = selected >= 0 ? state.fields[selected] : null;
    if (!field) {
      return;
    }
    var newType = $('f-type').value;
    if (!TYPE_META[newType] || newType === field.type) {
      return;
    }
    var meta = TYPE_META[newType];
    field.type = newType;
    if (meta.options) {
      if (!field.options || field.options.length === 0) {
        field.options = [t('defaultOption1'), t('defaultOption2')];
      }
    } else {
      field.options = [];
    }
    field.constraints = {};
    if (newType === 'CONSENT') {
      field.required = true;
    }
    populateEditor(field);
    updateFieldList();
    markDirty();
  }

  function addField(type) {
    if (!TYPE_META[type]) {
      type = 'TEXT';
    }
    var meta = TYPE_META[type];
    var base = type.toLowerCase();
    var n = state.fields.length + 1;
    var existing = {};
    state.fields.forEach(function (f) { existing[f.key] = true; });
    var key = base + '_' + n;
    while (existing[key]) {
      n += 1;
      key = base + '_' + n;
    }
    var field = {
      key: key,
      type: type,
      label: typeLabel(type),
      required: type === 'CONSENT',
      placeholder: null,
      helpText: null,
      options: meta.options ? [t('defaultOption1'), t('defaultOption2')] : [],
      constraints: {}
    };
    state.fields.push(field);
    selected = state.fields.length - 1;
    updateFieldList();
    populateEditor(field);
    markDirty();
    $('f-label').focus();
    $('f-label').select();
  }

  function moveSelected(delta) {
    var target = selected + delta;
    if (selected < 0 || target < 0 || target >= state.fields.length) {
      return;
    }
    var tmp = state.fields[selected];
    state.fields[selected] = state.fields[target];
    state.fields[target] = tmp;
    selected = target;
    updateFieldList();
    markDirty();
  }

  function deleteSelected() {
    var field = selected >= 0 ? state.fields[selected] : null;
    if (!field) {
      return;
    }
    if (!window.confirm(t('confirmDeleteField', field.label || t('unnamed')))) {
      return;
    }
    state.fields.splice(selected, 1);
    if (state.fields.length === 0) {
      selected = -1;
      populateEditor(null);
    } else {
      selected = Math.min(selected, state.fields.length - 1);
      populateEditor(state.fields[selected]);
    }
    updateFieldList();
    markDirty();
  }

  function setStatusUI() {
    var statusEl = $('builder-status');
    if (!state.id) {
      statusEl.hidden = true;
    } else {
      statusEl.hidden = false;
      statusEl.className = 'badge ' + (state.status === 'PUBLISHED' ? 'status-published'
        : (state.status === 'DRAFT' ? 'status-draft' : 'status-closed'));
      statusEl.textContent = state.status === 'PUBLISHED' ? t('status.published')
        : (state.status === 'DRAFT' ? t('status.draft') : t('status.closed'));
    }
    $('builder-heading').textContent = state.id ? t('headingEdit') : t('headingNew');
    $('builder-sub').textContent = state.id
      ? t('subCurrentVersion', state.version) + (state.status === 'DRAFT' ? ' · ' + t('subDraftSuffix') : '')
      : t('subNew');

    var locked = !!state.id && state.status !== 'DRAFT';
    $('meta-slug').disabled = locked;
    $('slug-hint').textContent = locked
      ? t('slugLocked')
      : t('slugHint');

    $('btn-submissions').hidden = !state.id;
    if (state.id) {
      $('btn-submissions').href = '/admin/forms/' + encodeURIComponent(state.id) + '/submissions';
    }
    var publicVisible = !!state.id && state.status !== 'DRAFT';
    $('btn-public').hidden = !publicVisible;
    if (publicVisible) {
      $('btn-public').href = '/f/' + encodeURIComponent(state.slug);
    }
    $('btn-publish').hidden = !!state.id && state.status !== 'DRAFT';
    $('btn-close').hidden = state.status !== 'PUBLISHED';
    $('btn-reopen').hidden = state.status !== 'CLOSED';
  }

  function setBusy(value) {
    busy = value;
    ['btn-save', 'btn-publish', 'btn-close', 'btn-reopen'].forEach(function (id) {
      $(id).disabled = value;
    });
  }

  function collectMeta() {
    state.title = $('meta-title').value;
    state.slug = $('meta-slug').value.trim();
    state.description = $('meta-description').value;
    state.settings.submitButtonLabel = $('meta-submit-label').value;
    state.settings.successMessage = $('meta-success').value;
  }

  function buildPayload() {
    collectMeta();
    syncEditorToState();
    return {
      title: state.title,
      slug: state.slug,
      description: state.description,
      settings: {
        submitButtonLabel: state.settings.submitButtonLabel,
        successMessage: state.settings.successMessage
      },
      schema: { fields: state.fields }
    };
  }

  function persist() {
    if (busy) {
      return Promise.resolve(null);
    }
    hideAlert();
    var payload = buildPayload();
    setBusy(true);
    var request = state.id
      ? api('PUT', '/api/admin/forms/' + encodeURIComponent(state.id), payload)
      : api('POST', '/api/admin/forms', payload);
    return request.then(function (res) {
      setBusy(false);
      if (res) {
        state.id = res.id;
        state.slug = res.slug;
        state.status = res.status;
        state.version = res.version;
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

  function onSave() {
    var wasNew = !state.id;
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

  function onPublish() {
    if (busy) {
      return;
    }
    var needPersist = !state.id || dirty;
    var chain = needPersist ? persist() : Promise.resolve({ id: state.id });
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

  function transition(action) {
    if (busy || !state.id) {
      return;
    }
    hideAlert();
    setBusy(true);
    api('POST', '/api/admin/forms/' + encodeURIComponent(state.id) + '/' + action)
      .then(function () {
        window.location.reload();
      })
      .catch(function (err) {
        setBusy(false);
        showAlert('error', err.message, err.errors);
      });
  }

  function bindEvents() {
    ['meta-title', 'meta-slug', 'meta-description', 'meta-submit-label', 'meta-success'].forEach(function (id) {
      $(id).addEventListener('input', function () {
        collectMeta();
        markDirty();
      });
    });

    $('field-form').addEventListener('input', syncEditorToState);
    $('f-type').addEventListener('change', onTypeChange);
    $('f-required').addEventListener('change', syncEditorToState);

    $('btn-add-field').addEventListener('click', function () {
      addField($('new-field-type').value);
    });
    $('btn-move-up').addEventListener('click', function () { moveSelected(-1); });
    $('btn-move-down').addEventListener('click', function () { moveSelected(1); });
    $('btn-delete-field').addEventListener('click', deleteSelected);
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
    var root = $('builder');
    if (!root) {
      return;
    }
    state = normalizeState(JSON.parse(root.dataset.form || '{}'));
    bindEvents();
    $('meta-title').value = state.title;
    $('meta-slug').value = state.slug;
    $('meta-slug').placeholder = state.id ? '' : t('slugPlaceholderNew');
    $('meta-description').value = state.description;
    $('meta-submit-label').value = state.settings.submitButtonLabel;
    $('meta-success').value = state.settings.successMessage;
    setStatusUI();
    updateFieldList();
    if (state.fields.length > 0) {
      selected = 0;
      updateFieldList();
      populateEditor(state.fields[0]);
    } else {
      selected = -1;
      populateEditor(null);
    }
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', init);
  } else {
    init();
  }
})();
