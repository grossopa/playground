(function () {
  'use strict';

  var doc = document;
  doc.documentElement.classList.add('js');

  Array.prototype.forEach.call(doc.querySelectorAll('[data-pf-print]'), function (btn) {
    btn.addEventListener('click', function () {
      window.print();
    });
  });

  var form = doc.querySelector('form.pf-wizard');
  if (!form) {
    return;
  }

  var i18n = {};
  if (form.dataset.i18n) {
    try {
      i18n = JSON.parse(form.dataset.i18n) || {};
    } catch {
      i18n = {};
    }
  }

  function t(key) {
    var text = Object.prototype.hasOwnProperty.call(i18n, key) ? String(i18n[key]) : key;
    var args = Array.prototype.slice.call(arguments, 1);
    if (!args.length) {
      return text;
    }
    return text.replace(/\{(\d+)\}/g, function (match, index) {
      var i = Number(index);
      return i < args.length ? String(args[i]) : match;
    });
  }

  var panels = Array.prototype.slice.call(form.querySelectorAll('.pf-step-panel'));
  var reviewPanel = form.querySelector('.pf-step-panel.pf-step-review');
  var reviewIndex = panels.indexOf(reviewPanel);
  if (reviewIndex < 1) {
    return;
  }
  var indicators = Array.prototype.slice.call(doc.querySelectorAll('.pf-steps-nav .pf-step[data-step-index]'));
  var reviewBody = doc.getElementById('pf-review');
  var reviewEmpty = doc.getElementById('pf-review-empty');

  var current = 0;
  // Re-open the first step that carries a server-side validation error.
  for (var i = 0; i < reviewIndex; i++) {
    if (panels[i].querySelector('.pf-field.has-error')) {
      current = i;
      break;
    }
  }

  function setIndicator(activeIndex) {
    indicators.forEach(function (li) {
      var idx = Number(li.dataset.stepIndex);
      var done = idx < activeIndex;
      li.classList.toggle('is-complete', done);
      li.classList.toggle('is-current', idx === activeIndex);
      if (idx === activeIndex) {
        li.setAttribute('aria-current', 'step');
      } else {
        li.removeAttribute('aria-current');
      }
      if (done) {
        li.setAttribute('tabindex', '0');
      } else {
        li.removeAttribute('tabindex');
      }
    });
  }

  function show(index, focus) {
    current = Math.max(0, Math.min(index, reviewIndex));
    panels.forEach(function (panel, i) {
      panel.hidden = i !== current;
    });
    if (current === reviewIndex) {
      buildReview();
    }
    setIndicator(current);
    if (focus) {
      var heading = panels[current].querySelector('.pf-step-title');
      if (heading) {
        heading.focus();
      }
    }
  }

  function labelOf(fieldEl) {
    var label = fieldEl.querySelector('.pf-label span:not(.req)')
      || fieldEl.querySelector('.pf-consent span:not(.req)');
    return label ? label.textContent.trim() : '';
  }

  function optionText(box) {
    var option = box.closest('label');
    var span = option ? option.querySelector('span') : null;
    return span ? span.textContent.trim() : box.value;
  }

  function valueOf(fieldEl) {
    var type = fieldEl.dataset.fieldType;
    if (type === 'SELECT') {
      var select = fieldEl.querySelector('select');
      if (!select || select.selectedIndex < 0) {
        return '';
      }
      var opt = select.options[select.selectedIndex];
      return (select.value === '' || !opt) ? '' : opt.textContent.trim();
    }
    if (type === 'RADIO') {
      var checked = fieldEl.querySelector('input[type="radio"]:checked');
      return checked ? optionText(checked) : '';
    }
    if (type === 'CHECKBOX') {
      var values = [];
      Array.prototype.forEach.call(fieldEl.querySelectorAll('input[type="checkbox"]:checked'), function (box) {
        values.push(optionText(box));
      });
      return values.join(t('listSeparator'));
    }
    if (type === 'CONSENT') {
      var consent = fieldEl.querySelector('input[type="checkbox"]');
      return consent && consent.checked ? t('consented') : '';
    }
    var input = fieldEl.querySelector('input, textarea');
    return input ? input.value.trim() : '';
  }

  function buildReview() {
    if (!reviewBody) {
      return;
    }
    reviewBody.textContent = '';
    var hasRows = false;
    var rowCount = 0;
    panels.slice(0, reviewIndex).forEach(function (panel) {
      var rows = [];
      Array.prototype.forEach.call(panel.querySelectorAll('.pf-field'), function (fieldEl) {
        var value = valueOf(fieldEl);
        if (value) {
          rows.push({ label: labelOf(fieldEl), value: value });
        }
      });
      if (!rows.length) {
        return;
      }
      var group = doc.createElement('section');
      group.className = 'pf-review-group';
      var heading = panel.querySelector('.pf-step-title');
      var title = doc.createElement('h3');
      title.className = 'pf-review-title';
      title.textContent = heading ? heading.textContent.trim() : '';
      group.appendChild(title);
      var list = doc.createElement('dl');
      list.className = 'pf-review-list';
      rows.forEach(function (row) {
        var item = doc.createElement('div');
        item.className = 'pf-review-row' + (rowCount % 2 === 0 ? ' is-even' : '');
        rowCount += 1;
        var dt = doc.createElement('dt');
        dt.textContent = row.label;
        var dd = doc.createElement('dd');
        dd.textContent = row.value;
        item.appendChild(dt);
        item.appendChild(dd);
        list.appendChild(item);
      });
      group.appendChild(list);
      reviewBody.appendChild(group);
      hasRows = true;
    });
    if (reviewEmpty) {
      reviewEmpty.hidden = hasRows;
    }
  }

  function controls(fieldEl) {
    return Array.prototype.slice.call(fieldEl.querySelectorAll('input, select, textarea'));
  }

  function fieldValid(fieldEl) {
    if (fieldEl.dataset.required !== 'true') {
      return true;
    }
    var type = fieldEl.dataset.fieldType;
    if (type === 'RADIO' || type === 'CHECKBOX') {
      return !!fieldEl.querySelector('input[type="checkbox"]:checked, input[type="radio"]:checked');
    }
    if (type === 'CONSENT') {
      var box = fieldEl.querySelector('input[type="checkbox"]');
      return !!(box && box.checked);
    }
    if (type === 'SELECT') {
      var select = fieldEl.querySelector('select');
      return !!(select && select.value !== '');
    }
    var input = fieldEl.querySelector('input, textarea');
    return !!(input && input.value.trim() !== '');
  }

  function markInvalid(fieldEl) {
    fieldEl.classList.add('has-error');
    var list = controls(fieldEl);
    list.forEach(function (control) {
      control.setAttribute('aria-invalid', 'true');
    });
    var err = fieldEl.querySelector('.pf-error');
    if (!err) {
      err = doc.createElement('p');
      err.className = 'pf-error';
      err.setAttribute('data-client-error', '');
      fieldEl.appendChild(err);
    }
    err.textContent = t('fieldRequired');
    return list[0] || null;
  }

  function clearFieldError(fieldEl) {
    if (!fieldEl.classList.contains('has-error') && !fieldEl.querySelector('.pf-error')) {
      return;
    }
    fieldEl.classList.remove('has-error');
    Array.prototype.forEach.call(fieldEl.querySelectorAll('.pf-error'), function (p) {
      p.remove();
    });
    Array.prototype.forEach.call(fieldEl.querySelectorAll('[aria-invalid="true"]'), function (control) {
      control.setAttribute('aria-invalid', 'false');
    });
  }

  function validatePanel(panel) {
    var firstInvalid = null;
    Array.prototype.forEach.call(panel.querySelectorAll('.pf-field'), function (fieldEl) {
      if (!fieldValid(fieldEl)) {
        var control = markInvalid(fieldEl);
        if (!firstInvalid) {
          firstInvalid = control || fieldEl;
        }
      }
    });
    if (firstInvalid && typeof firstInvalid.focus === 'function') {
      firstInvalid.focus();
    }
    return !firstInvalid;
  }

  function advance(target) {
    if (validatePanel(panels[current])) {
      show(target, true);
    }
  }

  form.addEventListener('click', function (event) {
    if (event.target.closest('[data-wizard-next]')) {
      advance(current + 1);
    } else if (event.target.closest('[data-wizard-back]')) {
      show(current - 1, true);
    }
  });

  function goBackTo(li) {
    var idx = Number(li.dataset.stepIndex);
    if (li.classList.contains('is-complete') && idx < current) {
      show(idx, true);
    }
  }

  indicators.forEach(function (li) {
    li.addEventListener('click', function () {
      goBackTo(li);
    });
    li.addEventListener('keydown', function (event) {
      if (event.key === 'Enter' || event.key === ' ') {
        event.preventDefault();
        goBackTo(li);
      }
    });
  });

  function onEdit(event) {
    var target = event.target;
    var fieldEl = target && target.closest ? target.closest('.pf-field') : null;
    if (fieldEl) {
      clearFieldError(fieldEl);
    }
  }
  form.addEventListener('input', onEdit);
  form.addEventListener('change', onEdit);

  form.addEventListener('submit', function (event) {
    if (current < reviewIndex) {
      event.preventDefault();
      advance(current + 1);
    }
  });

  show(current, false);
})();
