import { t } from './i18n.js';
import { TYPE_META, KIND_LABEL_KEY } from './model.js';

export function typeLabel(type) {
  return t('fieldType.' + (TYPE_META[type] ? type : 'TEXT'));
}

export function typePlaceholder(meta, key) {
  if (!meta) {
    return '';
  }
  return meta[key + 'Key'] ? t(meta[key + 'Key']) : (meta[key] || '');
}

export function widthLabel(width) {
  if (width === 'HALF') {
    return t('widthHalf');
  }
  if (width === 'THIRD') {
    return t('widthThird');
  }
  return t('widthFull');
}

export function kindLabel(kind) {
  return t(KIND_LABEL_KEY[kind] || 'layoutKindField');
}
