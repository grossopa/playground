import { t } from './i18n.js';

export const TYPE_META = {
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

export const WIDTHS = ['FULL', 'HALF', 'THIRD'];

export const KIND_LABEL_KEY = {
  FIELD: 'layoutKindField',
  SUBHEADING: 'layoutKindSubheading',
  DIVIDER: 'layoutKindDivider',
  SECTION: 'layoutKindSection',
  IMAGE: 'layoutKindImage',
  STEP: 'layoutKindStep'
};

export const IMAGE_MAX_BYTES = 5 * 1024 * 1024;

const IMAGE_URL = /^\/uploads\/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.(png|jpg|webp)$/;

export function normalizeField(f) {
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

export function isImageUrl(value) {
  return typeof value === 'string' && IMAGE_URL.test(value);
}

export function fieldBlock(field, width) {
  const block = { kind: 'FIELD', width: WIDTHS.indexOf(width) >= 0 ? width : 'FULL' };
  return Object.assign(block, normalizeField(field));
}

function normalizeBlock(raw, fieldsByKey) {
  if (!raw || typeof raw !== 'object') {
    return null;
  }
  if (raw.kind === 'FIELD') {
    const field = fieldsByKey[raw.key];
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
    const children = [];
    (Array.isArray(raw.blocks) ? raw.blocks : []).forEach(function (child) {
      const block = normalizeBlock(child, fieldsByKey);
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
  if (raw.kind === 'STEP') {
    const children = [];
    (Array.isArray(raw.blocks) ? raw.blocks : []).forEach(function (child) {
      const block = normalizeBlock(child, fieldsByKey);
      if (block && block.kind !== 'STEP') {
        children.push(block);
      }
    });
    return {
      kind: 'STEP',
      title: raw.title || '',
      description: raw.description || '',
      blocks: children
    };
  }
  return null;
}

export function normalizeState(raw, themeNames) {
  const settings = raw.settings || {};
  let theme = String(settings.theme || 'DEFAULT').toUpperCase();
  if (themeNames.indexOf(theme) < 0) {
    theme = 'DEFAULT';
  }
  const fieldsByKey = {};
  (Array.isArray(raw.fields) ? raw.fields : []).forEach(function (f) {
    if (f && f.key) {
      fieldsByKey[f.key] = normalizeField(f);
    }
  });
  const layout = [];
  (Array.isArray(raw.layout) ? raw.layout : []).forEach(function (item) {
    const block = normalizeBlock(item, fieldsByKey);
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

export function fieldBlocks(blocks, out) {
  out = out || [];
  blocks.forEach(function (block) {
    if (block.kind === 'FIELD') {
      out.push(block);
    } else if (block.kind === 'SECTION' || block.kind === 'STEP') {
      fieldBlocks(block.blocks, out);
    }
  });
  return out;
}

export function collectFields(layout) {
  return fieldBlocks(layout).map(function (block) {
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

export function toApiLayout(blocks) {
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
    if (block.kind === 'SECTION') {
      return {
        kind: 'SECTION',
        title: block.title,
        description: block.description || '',
        blocks: toApiLayout(block.blocks)
      };
    }
    return {
      kind: 'STEP',
      title: block.title,
      description: block.description || '',
      blocks: toApiLayout(block.blocks)
    };
  });
}

// Locates a block inside the tree: returns the sibling list it lives in, its index
// and the nearest containing container (SECTION or STEP, null at root level).
export function locate(target, blocks, container) {
  container = container || null;
  for (let i = 0; i < blocks.length; i++) {
    if (blocks[i] === target) {
      return { list: blocks, index: i, section: container };
    }
    if (blocks[i].kind === 'SECTION' || blocks[i].kind === 'STEP') {
      const found = locate(target, blocks[i].blocks, blocks[i]);
      if (found) {
        return found;
      }
    }
  }
  return null;
}

export function appendBlock(layout, selected, block) {
  const stepped = layout.length > 0 && layout[0].kind === 'STEP';
  if (block.kind === 'STEP') {
    if (stepped && selected && selected.kind === 'STEP') {
      const stepPos = locate(selected, layout);
      stepPos.list.splice(stepPos.index + 1, 0, block);
    } else {
      layout.push(block);
    }
    return;
  }
  if (!selected) {
    if (stepped) {
      layout[layout.length - 1].blocks.push(block);
    } else {
      layout.push(block);
    }
    return;
  }
  if (selected.kind === 'STEP') {
    selected.blocks.push(block);
    return;
  }
  if (selected.kind === 'SECTION') {
    if (selected.blocks.length === 0) {
      selected.blocks.push(block);
      return;
    }
    const sectionPos = locate(selected, layout);
    if (sectionPos) {
      sectionPos.list.splice(sectionPos.index + 1, 0, block);
    } else {
      layout.push(block);
    }
    return;
  }
  const pos = locate(selected, layout);
  if (!pos) {
    layout.push(block);
    return;
  }
  if (block.kind === 'SECTION' && pos.section && pos.section.kind === 'SECTION') {
    const top = locate(pos.section, layout);
    top.list.splice(top.index + 1, 0, block);
    return;
  }
  pos.list.splice(pos.index + 1, 0, block);
}

export function optInt(value) {
  if (value === '' || value == null) {
    return null;
  }
  const n = Number(value);
  return Number.isInteger(n) ? n : null;
}

export function parseOptions(text) {
  return text.split('\n')
    .map(function (line) { return line.trim(); })
    .filter(function (line) { return line.length > 0; });
}
