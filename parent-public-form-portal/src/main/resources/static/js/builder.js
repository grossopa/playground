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

  var WIDTHS = ['FULL', 'HALF', 'THIRD'];

  var KIND_LABEL_KEY = {
    FIELD: 'layoutKindField',
    SUBHEADING: 'layoutKindSubheading',
    DIVIDER: 'layoutKindDivider',
    SECTION: 'layoutKindSection',
    IMAGE: 'layoutKindImage'
  };

  var IMAGE_URL = /^\/uploads\/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.(png|jpg|webp)$/;
  var IMAGE_MAX_BYTES = 5 * 1024 * 1024;

  var portal = window.Portal;
  var t = portal.t;
  var api = portal.request;

  var state = null;
  var selected = null;
  var dirty = false;
  var busy = false;
  var syncing = false;
  var themeNames = [];

  function $(id) {
    return document.getElementById(id);
  }

  function el(tag, className) {
    var node = document.createElement(tag);
    if (className) {
      node.className = className;
    }
    return node;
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

  function widthLabel(width) {
    if (width === 'HALF') {
      return t('widthHalf');
    }
    if (width === 'THIRD') {
      return t('widthThird');
    }
    return t('widthFull');
  }

  function kindLabel(kind) {
    return t(KIND_LABEL_KEY[kind] || 'layoutKindField');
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

  function isImageUrl(value) {
    return typeof value === 'string' && IMAGE_URL.test(value);
  }

  function fieldBlock(field, width) {
    var block = { kind: 'FIELD', width: WIDTHS.indexOf(width) >= 0 ? width : 'FULL' };
    return Object.assign(block, normalizeField(field));
  }

  function normalizeBlock(raw, fieldsByKey) {
    if (!raw || typeof raw !== 'object') {
      return null;
    }
    if (raw.kind === 'FIELD') {
      var field = fieldsByKey[raw.key];
      if (!field) {
        return null;
      }
      delete fieldsByKey[raw.key];
      return fieldBlock(field, raw.width);
    }
    if (raw.kind === 'SUBHEADING') {
      return { kind: 'SUBHEADING', title: raw.title || '' };
    }
    if (raw.kind === 'DIVIDER') {
      return { kind: 'DIVIDER' };
    }
    if (raw.kind === 'IMAGE') {
      return {
        kind: 'IMAGE',
        width: WIDTHS.indexOf(raw.width) >= 0 ? raw.width : 'FULL',
        title: raw.title || '',
        alt: raw.alt || '',
        image: isImageUrl(raw.image) ? raw.image : ''
      };
    }
    if (raw.kind === 'SECTION') {
      var children = [];
      (Array.isArray(raw.blocks) ? raw.blocks : []).forEach(function (child) {
        var block = normalizeBlock(child, fieldsByKey);
        if (block && block.kind !== 'SECTION') {
          children.push(block);
        }
      });
      return {
        kind: 'SECTION',
        title: raw.title || '',
        description: raw.description || '',
        blocks: children
      };
    }
    return null;
  }

  function normalizeState(raw) {
    var settings = raw.settings || {};
    var theme = String(settings.theme || 'DEFAULT').toUpperCase();
    if (themeNames.indexOf(theme) < 0) {
      theme = 'DEFAULT';
    }
    var fieldsByKey = {};
    (Array.isArray(raw.fields) ? raw.fields : []).forEach(function (f) {
      if (f && f.key) {
        fieldsByKey[f.key] = normalizeField(f);
      }
    });
    var layout = [];
    (Array.isArray(raw.layout) ? raw.layout : []).forEach(function (item) {
      var block = normalizeBlock(item, fieldsByKey);
      if (block) {
        layout.push(block);
      }
    });
    Object.keys(fieldsByKey).forEach(function (key) {
      layout.push(fieldBlock(fieldsByKey[key], 'FULL'));
    });
    return {
      id: raw.id || null,
      slug: raw.slug || '',
      status: raw.status || 'DRAFT',
      version: raw.version || 0,
      title: raw.title || '',
      description: raw.description || '',
      settings: {
        submitButtonLabel: settings.submitButtonLabel || t('defaultSubmitLabel'),
        successMessage: settings.successMessage || t('defaultSuccessMessage'),
        theme: theme,
        opensAt: settings.opensAt || '',
        closesAt: settings.closesAt || ''
      },
      layout: layout
    };
  }

  function fieldBlocks(blocks, out) {
    out = out || [];
    blocks.forEach(function (block) {
      if (block.kind === 'FIELD') {
        out.push(block);
      } else if (block.kind === 'SECTION') {
        fieldBlocks(block.blocks, out);
      }
    });
    return out;
  }

  function collectFields() {
    return fieldBlocks(state.layout).map(function (block) {
      return {
        key: block.key,
        type: block.type,
        label: block.label,
        required: block.required,
        placeholder: block.placeholder,
        helpText: block.helpText,
        options: block.options.slice(),
        constraints: Object.assign({}, block.constraints)
      };
    });
  }

  function toApiLayout(blocks) {
    return blocks.map(function (block) {
      if (block.kind === 'FIELD') {
        return { kind: 'FIELD', key: block.key, width: block.width };
      }
      if (block.kind === 'SUBHEADING') {
        return { kind: 'SUBHEADING', title: block.title };
      }
      if (block.kind === 'DIVIDER') {
        return { kind: 'DIVIDER' };
      }
      if (block.kind === 'IMAGE') {
        return {
          kind: 'IMAGE',
          width: block.width,
          title: block.title || '',
          alt: block.alt || '',
          image: block.image || ''
        };
      }
      return {
        kind: 'SECTION',
        title: block.title,
        description: block.description || '',
        blocks: toApiLayout(block.blocks)
      };
    });
  }

  // Locates a block inside the tree: returns the sibling list it lives in, its index
  // and the nearest containing section (null at root level).
  function locate(target, blocks, section) {
    blocks = blocks || state.layout;
    section = section || null;
    for (var i = 0; i < blocks.length; i++) {
      if (blocks[i] === target) {
        return { list: blocks, index: i, section: section };
      }
      if (blocks[i].kind === 'SECTION') {
        var found = locate(target, blocks[i].blocks, blocks[i]);
        if (found) {
          return found;
        }
      }
    }
    return null;
  }

  function appendBlock(block) {
    if (!selected) {
      state.layout.push(block);
      return;
    }
    if (selected.kind === 'SECTION') {
      if (block.kind !== 'SECTION' && selected.blocks.length === 0) {
        selected.blocks.push(block);
        return;
      }
      var sectionPos = locate(selected);
      if (sectionPos) {
        sectionPos.list.splice(sectionPos.index + 1, 0, block);
      } else {
        state.layout.push(block);
      }
      return;
    }
    var pos = locate(selected);
    if (!pos) {
      state.layout.push(block);
      return;
    }
    if (block.kind === 'SECTION' && pos.section) {
      var top = locate(pos.section);
      top.list.splice(top.index + 1, 0, block);
      return;
    }
    pos.list.splice(pos.index + 1, 0, block);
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

  function updateLayoutList() {
    var list = $('layout-list');
    list.textContent = '';
    var fieldSeq = 0;
    var totalFields = fieldBlocks(state.layout).length;

    function renderInto(container, blocks, isChild) {
      blocks.forEach(function (block) {
        var li = el('li', 'layout-item' + (isChild ? ' layout-child' : '') + (block === selected ? ' selected' : ''));
        li.tabIndex = 0;
        li.setAttribute('role', 'button');

        var icon = el('span', 'field-num');
        var info = el('div', 'field-info');
        var name = el('span', 'field-name');
        var sub = el('span', 'field-meta muted small');

        if (block.kind === 'FIELD') {
          fieldSeq += 1;
          icon.textContent = String(fieldSeq);
          name.textContent = block.label || t('unnamedField');
          sub.textContent = typeLabel(block.type) + ' · ' + (block.key || '?')
            + (block.required ? ' · ' + t('required') : '')
            + (block.width !== 'FULL' ? ' · ' + widthLabel(block.width) : '');
        } else if (block.kind === 'SUBHEADING') {
          icon.className = 'field-num layout-icon kind-subheading';
          icon.textContent = 'H';
          name.textContent = block.title || t('unnamedSubheading');
          sub.textContent = kindLabel('SUBHEADING');
        } else if (block.kind === 'DIVIDER') {
          icon.className = 'field-num layout-icon kind-divider';
          icon.textContent = '—';
          name.textContent = kindLabel('DIVIDER');
          sub.textContent = kindLabel('DIVIDER');
        } else if (block.kind === 'IMAGE') {
          icon.className = 'field-num layout-icon kind-image';
          icon.textContent = '▧';
          name.textContent = block.title || t('unnamedImage');
          sub.textContent = kindLabel('IMAGE')
            + (block.width !== 'FULL' ? ' · ' + widthLabel(block.width) : '');
        } else {
          icon.className = 'field-num layout-icon kind-section';
          icon.textContent = '▣';
          name.textContent = block.title || t('unnamedSection');
          sub.textContent = kindLabel('SECTION') + ' · ' + t('childCount', block.blocks.length);
        }

        info.appendChild(name);
        info.appendChild(sub);
        li.appendChild(icon);
        li.appendChild(info);
        li.addEventListener('click', function (ev) {
          ev.stopPropagation();
          select(block);
        });
        li.addEventListener('keydown', function (ev) {
          if (ev.key === 'Enter' || ev.key === ' ') {
            ev.preventDefault();
            select(block);
          }
        });
        container.appendChild(li);

        if (block.kind === 'SECTION') {
          var childList = el('ul', 'layout-children');
          renderInto(childList, block.blocks, true);
          container.appendChild(childList);
        }
      });
    }

    renderInto(list, state.layout, false);
    $('layout-empty').hidden = state.layout.length > 0;
    $('field-count').textContent = t('fieldCount', totalFields);
  }

  function updateMoveButtons(block) {
    var pos = block ? locate(block) : null;
    $('btn-move-up').disabled = !pos || pos.index === 0;
    $('btn-move-down').disabled = !pos || pos.index === pos.list.length - 1;
  }

  function populateEditor(block) {
    syncing = true;
    $('field-form').hidden = true;
    $('subheading-form').hidden = true;
    $('section-form').hidden = true;
    $('image-form').hidden = true;
    $('divider-form').hidden = true;
    $('editor-empty').hidden = !!block;
    $('block-actions').hidden = !block;
    if (!block) {
      syncing = false;
      return;
    }

    var deleteBtn = $('btn-delete-block');
    if (block.kind === 'FIELD') {
      var meta = TYPE_META[block.type];
      var c = block.constraints || {};
      $('field-form').hidden = false;
      $('f-label').value = block.label || '';
      $('f-key').value = block.key || '';
      $('f-type').value = block.type;
      $('f-required').checked = !!block.required;
      $('f-placeholder').value = block.placeholder || '';
      $('f-help').value = block.helpText || '';
      $('f-width').value = WIDTHS.indexOf(block.width) >= 0 ? block.width : 'FULL';

      $('f-required-wrap').hidden = block.type === 'CONSENT';
      $('f-required-hint').textContent = block.type === 'CONSENT'
        ? t('consentAlwaysRequired')
        : t('requiredHintOff');

      $('f-options-wrap').hidden = !meta.options;
      $('f-options').value = meta.options ? (block.options || []).join('\n') : '';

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
      deleteBtn.textContent = t('deleteField');
    } else if (block.kind === 'SUBHEADING') {
      $('subheading-form').hidden = false;
      $('sh-title').value = block.title || '';
      deleteBtn.textContent = t('deleteSubheading');
    } else if (block.kind === 'SECTION') {
      $('section-form').hidden = false;
      $('sec-title').value = block.title || '';
      $('sec-desc').value = block.description || '';
      deleteBtn.textContent = t('deleteSection');
    } else if (block.kind === 'IMAGE') {
      $('image-form').hidden = false;
      $('img-title').value = block.title || '';
      $('img-alt').value = block.alt || '';
      $('img-width').value = WIDTHS.indexOf(block.width) >= 0 ? block.width : 'FULL';
      $('img-file').value = '';
      var thumb = $('img-preview');
      if (isImageUrl(block.image)) {
        thumb.src = block.image;
        thumb.hidden = false;
        $('img-status').textContent = t('imageUploaded');
      } else {
        thumb.hidden = true;
        thumb.removeAttribute('src');
        $('img-status').textContent = t('imageEmpty');
      }
      deleteBtn.textContent = t('deleteImage');
    } else {
      $('divider-form').hidden = false;
      deleteBtn.textContent = t('deleteDivider');
    }
    updateMoveButtons(block);
    syncing = false;
  }

  function refresh() {
    updateLayoutList();
    populateEditor(selected);
    renderPreview();
  }

  function select(block) {
    selected = block || null;
    updateLayoutList();
    populateEditor(selected);
  }

  function syncEditorToState() {
    if (syncing || !selected) {
      return;
    }
    var block = selected;
    if (block.kind === 'FIELD') {
      var meta = TYPE_META[block.type];
      block.label = $('f-label').value;
      block.key = $('f-key').value.trim();
      block.required = block.type === 'CONSENT' ? true : $('f-required').checked;
      block.placeholder = $('f-placeholder').value;
      block.helpText = $('f-help').value;
      block.width = WIDTHS.indexOf($('f-width').value) >= 0 ? $('f-width').value : 'FULL';
      block.options = meta.options ? parseOptions($('f-options').value) : [];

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
      block.constraints = c;
    } else if (block.kind === 'SUBHEADING') {
      block.title = $('sh-title').value;
    } else if (block.kind === 'SECTION') {
      block.title = $('sec-title').value;
      block.description = $('sec-desc').value;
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

  function onTypeChange() {
    if (syncing || !selected || selected.kind !== 'FIELD') {
      return;
    }
    var block = selected;
    var newType = $('f-type').value;
    if (!TYPE_META[newType] || newType === block.type) {
      return;
    }
    var meta = TYPE_META[newType];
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

  function addField(type) {
    if (!TYPE_META[type]) {
      type = 'TEXT';
    }
    var meta = TYPE_META[type];
    var base = type.toLowerCase();
    var n = fieldBlocks(state.layout).length + 1;
    var existing = {};
    fieldBlocks(state.layout).forEach(function (f) { existing[f.key] = true; });
    var key = base + '_' + n;
    while (existing[key]) {
      n += 1;
      key = base + '_' + n;
    }
    var block = fieldBlock({
      key: key,
      type: type,
      label: typeLabel(type),
      required: type === 'CONSENT',
      placeholder: null,
      helpText: null,
      options: meta.options ? [t('defaultOption1'), t('defaultOption2')] : [],
      constraints: {}
    }, 'FULL');
    appendBlock(block);
    selected = block;
    refresh();
    markDirty();
    $('f-label').focus();
    $('f-label').select();
  }

  function addSubheading() {
    var block = { kind: 'SUBHEADING', title: t('defaultSubheading') };
    appendBlock(block);
    selected = block;
    refresh();
    markDirty();
    $('sh-title').focus();
    $('sh-title').select();
  }

  function addDivider() {
    var block = { kind: 'DIVIDER' };
    appendBlock(block);
    selected = block;
    refresh();
    markDirty();
  }

  function addSection() {
    var block = { kind: 'SECTION', title: t('defaultSection'), description: '', blocks: [] };
    appendBlock(block);
    selected = block;
    refresh();
    markDirty();
    $('sec-title').focus();
    $('sec-title').select();
  }

  function addImage() {
    var block = { kind: 'IMAGE', width: 'FULL', title: '', alt: '', image: '' };
    appendBlock(block);
    selected = block;
    refresh();
    markDirty();
    $('img-file').focus();
  }

  function approxKb(bytes) {
    return Math.max(1, Math.round(bytes / 1024));
  }

  function onImageFileChange() {
    var input = $('img-file');
    var file = input.files && input.files[0];
    if (!file || !selected || selected.kind !== 'IMAGE') {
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
    var block = selected;
    var form = new FormData();
    form.append('file', file);
    $('img-status').textContent = t('imageUploading');
    portal.upload('/api/admin/uploads', form).then(function (data) {
      if (!isImageUrl(data && data.url) || !locate(block)) {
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
      if (locate(block)) {
        populateEditor(block);
      }
      showAlert('error', err.message);
    });
  }

  function moveSelected(delta) {
    if (!selected) {
      return;
    }
    var pos = locate(selected);
    if (!pos) {
      return;
    }
    var target = pos.index + delta;
    if (target < 0 || target >= pos.list.length) {
      return;
    }
    var tmp = pos.list[target];
    pos.list[target] = pos.list[pos.index];
    pos.list[pos.index] = tmp;
    markDirty();
    updateLayoutList();
    populateEditor(selected);
    renderPreview();
  }

  function deleteSelected() {
    if (!selected) {
      return;
    }
    var block = selected;
    var name;
    var confirmed;
    if (block.kind === 'FIELD') {
      name = block.label || t('unnamed');
      confirmed = window.confirm(t('confirmDeleteField', name));
    } else if (block.kind === 'SECTION') {
      name = block.title || t('unnamedSection');
      confirmed = window.confirm(t('confirmDeleteSection', name));
    } else if (block.kind === 'SUBHEADING') {
      name = block.title || t('unnamedSubheading');
      confirmed = window.confirm(t('confirmDeleteBlock', kindLabel('SUBHEADING'), name));
    } else if (block.kind === 'IMAGE') {
      name = block.title || t('unnamedImage');
      confirmed = window.confirm(t('confirmDeleteBlock', kindLabel('IMAGE'), name));
    } else {
      confirmed = window.confirm(t('confirmDeleteBlock', kindLabel('DIVIDER'), kindLabel('DIVIDER')));
    }
    if (!confirmed) {
      return;
    }
    var pos = locate(block);
    if (!pos) {
      return;
    }
    pos.list.splice(pos.index, 1);
    var next = pos.list[pos.index] || pos.list[pos.index - 1] || null;
    selected = next;
    markDirty();
    refresh();
  }

  function renderBlocks(blocks, container) {
    blocks.forEach(function (block) {
      if (block.kind === 'FIELD') {
        container.appendChild(previewField(block));
      } else if (block.kind === 'SUBHEADING') {
        var heading = el('h3', 'pf-subheading');
        heading.textContent = block.title || t('previewSubheadingPlaceholder');
        container.appendChild(heading);
      } else if (block.kind === 'DIVIDER') {
        container.appendChild(el('hr', 'pf-divider'));
      } else if (block.kind === 'IMAGE') {
        var width = WIDTHS.indexOf(block.width) >= 0 ? block.width.toLowerCase() : 'full';
        var figure = el('figure', 'pf-image w-' + width);
        if (isImageUrl(block.image)) {
          var img = el('img');
          img.src = block.image;
          img.alt = block.alt || block.title || '';
          figure.appendChild(img);
        } else {
          var placeholder = el('div', 'pf-image-empty');
          placeholder.textContent = t('previewImagePlaceholder');
          figure.appendChild(placeholder);
        }
        if (block.title) {
          var figcaption = el('figcaption');
          figcaption.textContent = block.title;
          figure.appendChild(figcaption);
        }
        container.appendChild(figure);
      } else if (block.kind === 'SECTION') {
        var section = el('fieldset', 'pf-section');
        var legend = el('legend', 'pf-section-title');
        legend.textContent = block.title || t('previewSectionTitlePlaceholder');
        section.appendChild(legend);
        if (block.description) {
          var desc = el('p', 'pf-section-desc');
          desc.textContent = block.description;
          section.appendChild(desc);
        }
        var grid = el('div', 'pf-grid');
        if (block.blocks.length === 0) {
          var empty = el('p', 'pf-section-desc preview-section-empty');
          empty.textContent = t('previewSectionEmpty');
          grid.appendChild(empty);
        } else {
          renderBlocks(block.blocks, grid);
        }
        section.appendChild(grid);
        container.appendChild(section);
      }
    });
  }

  function previewField(block) {
    var width = WIDTHS.indexOf(block.width) >= 0 ? block.width.toLowerCase() : 'full';
    var wrap = el('div', 'pf-field w-' + width);

    if (block.type !== 'CONSENT') {
      var label = el('label', 'pf-label');
      var labelText = el('span');
      labelText.textContent = block.label || t('unnamedField');
      label.appendChild(labelText);
      if (block.required) {
        var req = el('span', 'req');
        req.setAttribute('aria-hidden', 'true');
        req.textContent = '*';
        label.appendChild(req);
      }
      wrap.appendChild(label);
    }
    if (block.helpText) {
      var help = el('p', 'pf-help');
      help.textContent = block.helpText;
      wrap.appendChild(help);
    }

    if (block.type === 'TEXTAREA') {
      var textarea = el('textarea', 'pf-input');
      textarea.rows = 5;
      if (block.placeholder) {
        textarea.placeholder = block.placeholder;
      }
      wrap.appendChild(textarea);
    } else if (block.type === 'SELECT') {
      var select = el('select', 'pf-input');
      var first = el('option');
      first.value = '';
      first.textContent = t('selectPlaceholder');
      select.appendChild(first);
      (block.options || []).forEach(function (opt) {
        var option = el('option');
        option.value = opt;
        option.textContent = opt;
        select.appendChild(option);
      });
      wrap.appendChild(select);
    } else if (block.type === 'RADIO' || block.type === 'CHECKBOX') {
      var options = el('div', 'pf-options');
      (block.options || []).forEach(function (opt) {
        var optionLabel = el('label', 'pf-option');
        var input = el('input');
        input.type = block.type === 'RADIO' ? 'radio' : 'checkbox';
        var text = el('span');
        text.textContent = opt;
        optionLabel.appendChild(input);
        optionLabel.appendChild(text);
        options.appendChild(optionLabel);
      });
      wrap.appendChild(options);
    } else if (block.type === 'CONSENT') {
      var consent = el('label', 'pf-consent');
      var checkbox = el('input');
      checkbox.type = 'checkbox';
      var consentText = el('span');
      consentText.textContent = block.label || t('unnamedField');
      var consentReq = el('span', 'req');
      consentReq.setAttribute('aria-hidden', 'true');
      consentReq.textContent = '*';
      consent.appendChild(checkbox);
      consent.appendChild(consentText);
      consent.appendChild(consentReq);
      wrap.appendChild(consent);
    } else {
      var input = el('input', 'pf-input');
      input.type = block.type === 'EMAIL' ? 'email'
        : (block.type === 'PHONE' ? 'tel' : (block.type === 'DATE' ? 'date' : 'text'));
      if (block.type === 'NUMBER') {
        input.setAttribute('inputmode', 'decimal');
      }
      if (block.placeholder && block.type !== 'DATE') {
        input.placeholder = block.placeholder;
      }
      wrap.appendChild(input);
    }

    wrap.querySelectorAll('input, textarea, select').forEach(function (control) {
      control.disabled = true;
    });
    return wrap;
  }

  function renderPreview() {
    var card = $('preview-card');
    var title = (state.title || '').trim();
    $('preview-title').textContent = title || t('previewTitlePlaceholder');
    var desc = $('preview-desc');
    desc.textContent = state.description || '';
    desc.hidden = !state.description;
    var themeId = String(state.settings.theme || 'DEFAULT').toLowerCase();
    var themeAllowed = themeNames.some(function (name) {
      return name.toLowerCase() === themeId;
    });
    card.dataset.theme = themeAllowed ? themeId : 'default';
    $('preview-submit').textContent = state.settings.submitButtonLabel || t('defaultSubmitLabel');

    var root = $('preview-fields');
    root.textContent = '';
    renderBlocks(state.layout, root);
    $('preview-empty').hidden = state.layout.length > 0;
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
    var theme = $('meta-theme').value;
    state.settings.theme = themeNames.indexOf(theme) >= 0 ? theme : 'DEFAULT';
    state.settings.opensAt = $('meta-opens-at').value.trim();
    state.settings.closesAt = $('meta-closes-at').value.trim();
  }

  function onMetaInput() {
    collectMeta();
    markDirty();
    renderPreview();
  }

  function buildPayload() {
    collectMeta();
    return {
      title: state.title,
      slug: state.slug,
      description: state.description,
      settings: {
        submitButtonLabel: state.settings.submitButtonLabel,
        successMessage: state.settings.successMessage,
        theme: state.settings.theme,
        opensAt: state.settings.opensAt || null,
        closesAt: state.settings.closesAt || null
      },
      schema: {
        fields: collectFields(),
        layout: toApiLayout(state.layout)
      },
      version: state.id ? state.version : null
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

  function setPreviewMode(mode) {
    $('preview-stage').classList.toggle('is-mobile', mode === 'mobile');
    $('btn-preview-desktop').setAttribute('aria-pressed', mode === 'desktop' ? 'true' : 'false');
    $('btn-preview-mobile').setAttribute('aria-pressed', mode === 'mobile' ? 'true' : 'false');
  }

  function bindEvents() {
    ['meta-title', 'meta-slug', 'meta-description', 'meta-submit-label', 'meta-success',
      'meta-opens-at', 'meta-closes-at'].forEach(function (id) {
      $(id).addEventListener('input', onMetaInput);
    });
    $('meta-theme').addEventListener('change', onMetaInput);

    ['field-form', 'subheading-form', 'section-form', 'image-form'].forEach(function (id) {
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
    var root = $('builder');
    if (!root) {
      return;
    }
    themeNames = Array.prototype.map.call($('meta-theme').options, function (option) {
      return option.value;
    });
    state = normalizeState(JSON.parse(root.dataset.form || '{}'));
    bindEvents();
    $('meta-title').value = state.title;
    $('meta-slug').value = state.slug;
    $('meta-slug').placeholder = state.id ? '' : t('slugPlaceholderNew');
    $('meta-description').value = state.description;
    $('meta-submit-label').value = state.settings.submitButtonLabel;
    $('meta-success').value = state.settings.successMessage;
    $('meta-opens-at').value = state.settings.opensAt;
    $('meta-closes-at').value = state.settings.closesAt;
    $('meta-theme').value = state.settings.theme;
    setStatusUI();
    selected = state.layout.length > 0 ? state.layout[0] : null;
    refresh();
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', init);
  } else {
    init();
  }
})();
