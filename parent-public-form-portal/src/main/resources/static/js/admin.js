(function () {
  'use strict';

  var portal = window.Portal;

  function showError(message) {
    var box = document.getElementById('page-alert');
    if (!box) {
      window.alert(message);
      return;
    }
    box.textContent = message;
    box.hidden = false;
    box.scrollIntoView({ block: 'center', behavior: 'smooth' });
  }

  document.addEventListener('click', async function (ev) {
    var btn = ev.target.closest('[data-action]');
    if (!btn) {
      return;
    }
    var action = btn.dataset.action;
    var id = btn.dataset.id;
    var title = btn.dataset.title || '';
    if (!id) {
      return;
    }
    if (action === 'delete' && !window.confirm(portal.t('confirmDeleteDraft', title))) {
      return;
    }
    if (action === 'publish' && !window.confirm(portal.t('confirmPublish', title))) {
      return;
    }
    if (action === 'close' && !window.confirm(portal.t('confirmClose', title))) {
      return;
    }
    var method = action === 'delete' ? 'DELETE' : 'POST';
    var url = action === 'delete'
      ? '/api/admin/forms/' + encodeURIComponent(id)
      : '/api/admin/forms/' + encodeURIComponent(id) + '/' + encodeURIComponent(action);
    btn.disabled = true;
    try {
      await portal.request(method, url);
      window.location.reload();
    } catch (err) {
      btn.disabled = false;
      showError(err.message);
    }
  });
})();
