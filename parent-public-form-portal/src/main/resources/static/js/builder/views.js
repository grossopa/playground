import { $, el, t } from './i18n.js';
import { TYPE_META, WIDTHS, fieldBlocks, isImageUrl, locate } from './model.js';
import { kindLabel, typeLabel, typePlaceholder, widthLabel } from './labels.js';
import { store } from './store.js';

export function showAlert(kind, message, errors) {
  const box = $('builder-alert');
  box.textContent = '';
  box.className = 'alert ' + (kind === 'success' ? 'success' : 'error');
  const line = document.createElement('div');
  line.textContent = message;
  box.appendChild(line);
  if (errors && errors.length) {
    const ul = document.createElement('ul');
    ul.className = 'alert-list';
    errors.forEach(function (item) {
      const li = document.createElement('li');
      li.textContent = item;
      ul.appendChild(li);
    });
    box.appendChild(ul);
  }
  box.hidden = false;
  box.scrollIntoView({ block: 'center', behavior: 'smooth' });
}

export function hideAlert() {
  const box = $('builder-alert');
  box.hidden = true;
  box.textContent = '';
}

export function updateLayoutList() {
  const list = $('layout-list');
  list.textContent = '';
  let fieldSeq = 0;
  const totalFields = fieldBlocks(store.state.layout).length;

  function renderInto(container, blocks, isChild) {
    blocks.forEach(function (block) {
      const selected = block === store.selected;
      const li = el('li', 'layout-item' + (isChild ? ' layout-child' : '') + (selected ? ' selected' : ''));
      const btn = el('button', 'layout-item-btn');
      btn.type = 'button';
      if (selected) {
        btn.setAttribute('aria-current', 'true');
      }

      const icon = el('span', 'field-num');
      const info = el('div', 'field-info');
      const name = el('span', 'field-name');
      const sub = el('span', 'field-meta muted small');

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
      } else if (block.kind === 'STEP') {
        icon.className = 'field-num layout-icon kind-step';
        icon.textContent = '▤';
        name.textContent = block.title || t('unnamedStep');
        sub.textContent = kindLabel('STEP') + ' · ' + t('childCount', block.blocks.length);
      } else {
        icon.className = 'field-num layout-icon kind-section';
        icon.textContent = '▣';
        name.textContent = block.title || t('unnamedSection');
        sub.textContent = kindLabel('SECTION') + ' · ' + t('childCount', block.blocks.length);
      }

      info.appendChild(name);
      info.appendChild(sub);
      btn.appendChild(icon);
      btn.appendChild(info);
      btn.addEventListener('click', function (ev) {
        ev.stopPropagation();
        select(block);
      });
      li.appendChild(btn);

      if (block.kind === 'SECTION' || block.kind === 'STEP') {
        const childList = el('ul', 'layout-children');
        renderInto(childList, block.blocks, true);
        li.appendChild(childList);
      }
      container.appendChild(li);
    });
  }

  renderInto(list, store.state.layout, false);
  $('layout-empty').hidden = store.state.layout.length > 0;
  $('field-count').textContent = t('fieldCount', totalFields);
}

function updateMoveButtons(block) {
  const pos = block ? locate(block, store.state.layout) : null;
  $('btn-move-up').disabled = !pos || pos.index === 0;
  $('btn-move-down').disabled = !pos || pos.index === pos.list.length - 1;
}

export function populateEditor(block) {
  store.syncing = true;
  $('field-form').hidden = true;
  $('subheading-form').hidden = true;
  $('section-form').hidden = true;
  $('step-form').hidden = true;
  $('image-form').hidden = true;
  $('divider-form').hidden = true;
  $('editor-empty').hidden = !!block;
  $('block-actions').hidden = !block;
  if (!block) {
    store.syncing = false;
    return;
  }

  const deleteBtn = $('btn-delete-block');
  if (block.kind === 'FIELD') {
    const meta = TYPE_META[block.type];
    const c = block.constraints || {};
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

    const showRange = !!meta.range;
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

    const showSelected = !!meta.selected;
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
  } else if (block.kind === 'STEP') {
    $('step-form').hidden = false;
    $('step-title').value = block.title || '';
    $('step-desc').value = block.description || '';
    deleteBtn.textContent = t('deleteStep');
  } else if (block.kind === 'IMAGE') {
    $('image-form').hidden = false;
    $('img-title').value = block.title || '';
    $('img-alt').value = block.alt || '';
    $('img-width').value = WIDTHS.indexOf(block.width) >= 0 ? block.width : 'FULL';
    $('img-file').value = '';
    const thumb = $('img-preview');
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
  store.syncing = false;
}

export function select(block) {
  store.selected = block || null;
  updateLayoutList();
  populateEditor(store.selected);
}

export function refresh() {
  updateLayoutList();
  populateEditor(store.selected);
  renderPreview();
}

function renderBlocks(blocks, container) {
  blocks.forEach(function (block) {
    if (block.kind === 'FIELD') {
      container.appendChild(previewField(block));
    } else if (block.kind === 'SUBHEADING') {
      const heading = el('h2', 'pf-subheading');
      heading.textContent = block.title || t('previewSubheadingPlaceholder');
      container.appendChild(heading);
    } else if (block.kind === 'DIVIDER') {
      container.appendChild(el('hr', 'pf-divider'));
    } else if (block.kind === 'IMAGE') {
      const width = WIDTHS.indexOf(block.width) >= 0 ? block.width.toLowerCase() : 'full';
      const figure = el('figure', 'pf-image w-' + width);
      if (isImageUrl(block.image)) {
        const img = el('img');
        img.src = block.image;
        img.alt = block.alt || block.title || '';
        figure.appendChild(img);
      } else {
        const placeholder = el('div', 'pf-image-empty');
        placeholder.textContent = t('previewImagePlaceholder');
        figure.appendChild(placeholder);
      }
      if (block.title) {
        const figcaption = el('figcaption');
        figcaption.textContent = block.title;
        figure.appendChild(figcaption);
      }
      container.appendChild(figure);
    } else if (block.kind === 'SECTION') {
      const section = el('fieldset', 'pf-section');
      const legend = el('legend', 'pf-section-title');
      legend.textContent = block.title || t('previewSectionTitlePlaceholder');
      section.appendChild(legend);
      if (block.description) {
        const desc = el('p', 'pf-section-desc');
        desc.textContent = block.description;
        section.appendChild(desc);
      }
      const grid = el('div', 'pf-grid');
      if (block.blocks.length === 0) {
        const empty = el('p', 'pf-section-desc preview-section-empty');
        empty.textContent = t('previewSectionEmpty');
        grid.appendChild(empty);
      } else {
        renderBlocks(block.blocks, grid);
      }
      section.appendChild(grid);
      container.appendChild(section);
    } else if (block.kind === 'STEP') {
      const panel = el('section', 'pf-step-panel');
      const title = el('h2', 'pf-step-title');
      title.textContent = block.title || t('previewStepTitlePlaceholder');
      panel.appendChild(title);
      if (block.description) {
        const desc = el('p', 'pf-step-desc');
        desc.textContent = block.description;
        panel.appendChild(desc);
      }
      const grid = el('div', 'pf-grid');
      if (block.blocks.length === 0) {
        const empty = el('p', 'muted small preview-step-empty');
        empty.textContent = t('previewStepEmpty');
        grid.appendChild(empty);
      } else {
        renderBlocks(block.blocks, grid);
      }
      panel.appendChild(grid);
      container.appendChild(panel);
    }
  });
}

let previewSeq = 0;

function previewField(block) {
  const width = WIDTHS.indexOf(block.width) >= 0 ? block.width.toLowerCase() : 'full';
  const wrap = el('div', 'pf-field w-' + width);
  const single = block.type !== 'RADIO' && block.type !== 'CHECKBOX' && block.type !== 'CONSENT';
  const controlId = 'pv_' + (previewSeq += 1);

  if (block.type !== 'CONSENT') {
    const label = el('label', 'pf-label');
    if (single) {
      label.htmlFor = controlId;
    }
    const labelText = el('span');
    labelText.textContent = block.label || t('unnamedField');
    label.appendChild(labelText);
    if (block.required) {
      const req = el('span', 'req');
      req.setAttribute('aria-hidden', 'true');
      req.textContent = '*';
      label.appendChild(req);
    }
    wrap.appendChild(label);
  }
  if (block.helpText) {
    const help = el('p', 'pf-help');
    help.textContent = block.helpText;
    wrap.appendChild(help);
  }

  if (block.type === 'TEXTAREA') {
    const textarea = el('textarea', 'pf-input');
    textarea.id = controlId;
    textarea.rows = 5;
    if (block.placeholder) {
      textarea.placeholder = block.placeholder;
    }
    wrap.appendChild(textarea);
  } else if (block.type === 'SELECT') {
    const select = el('select', 'pf-input');
    select.id = controlId;
    const first = el('option');
    first.value = '';
    first.textContent = t('selectPlaceholder');
    select.appendChild(first);
    (block.options || []).forEach(function (opt) {
      const option = el('option');
      option.value = opt;
      option.textContent = opt;
      select.appendChild(option);
    });
    wrap.appendChild(select);
  } else if (block.type === 'RADIO' || block.type === 'CHECKBOX') {
    const options = el('div', 'pf-options');
    (block.options || []).forEach(function (opt) {
      const optionLabel = el('label', 'pf-option');
      const input = el('input');
      input.type = block.type === 'RADIO' ? 'radio' : 'checkbox';
      const text = el('span');
      text.textContent = opt;
      optionLabel.appendChild(input);
      optionLabel.appendChild(text);
      options.appendChild(optionLabel);
    });
    wrap.appendChild(options);
  } else if (block.type === 'CONSENT') {
    const consent = el('label', 'pf-consent');
    const checkbox = el('input');
    checkbox.type = 'checkbox';
    const consentText = el('span');
    consentText.textContent = block.label || t('unnamedField');
    const consentReq = el('span', 'req');
    consentReq.setAttribute('aria-hidden', 'true');
    consentReq.textContent = '*';
    consent.appendChild(checkbox);
    consent.appendChild(consentText);
    consent.appendChild(consentReq);
    wrap.appendChild(consent);
  } else {
    const input = el('input', 'pf-input');
    input.id = controlId;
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

export function renderPreview() {
  const card = $('preview-card');
  const title = (store.state.title || '').trim();
  $('preview-title').textContent = title || t('previewTitlePlaceholder');
  const desc = $('preview-desc');
  desc.textContent = store.state.description || '';
  desc.hidden = !store.state.description;
  const themeId = String(store.state.settings.theme || 'DEFAULT').toLowerCase();
  const themeAllowed = store.themeNames.some(function (name) {
    return name.toLowerCase() === themeId;
  });
  card.dataset.theme = themeAllowed ? themeId : 'default';
  $('preview-submit').textContent = store.state.settings.submitButtonLabel || t('defaultSubmitLabel');

  const root = $('preview-fields');
  root.textContent = '';
  previewSeq = 0;
  renderBlocks(store.state.layout, root);
  $('preview-empty').hidden = store.state.layout.length > 0;
}

export function setStatusUI() {
  const state = store.state;
  const statusEl = $('builder-status');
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

  const locked = !!state.id && state.status !== 'DRAFT';
  $('meta-slug').disabled = locked;
  $('slug-hint').textContent = locked
    ? t('slugLocked')
    : t('slugHint');

  $('btn-submissions').hidden = !state.id;
  if (state.id) {
    $('btn-submissions').href = '/admin/forms/' + encodeURIComponent(state.id) + '/submissions';
  }
  const publicVisible = !!state.id && state.status !== 'DRAFT';
  $('btn-public').hidden = !publicVisible;
  if (publicVisible) {
    $('btn-public').href = '/f/' + encodeURIComponent(state.slug);
  }
  $('btn-publish').hidden = !!state.id && state.status !== 'DRAFT';
  $('btn-close').hidden = state.status !== 'PUBLISHED';
  $('btn-reopen').hidden = state.status !== 'CLOSED';
}

export function setPreviewMode(mode) {
  $('preview-stage').classList.toggle('is-mobile', mode === 'mobile');
  $('btn-preview-desktop').setAttribute('aria-pressed', mode === 'desktop' ? 'true' : 'false');
  $('btn-preview-mobile').setAttribute('aria-pressed', mode === 'mobile' ? 'true' : 'false');
}
