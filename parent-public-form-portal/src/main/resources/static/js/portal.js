(function () {
  'use strict';

  var i18n = {};
  var root = document.querySelector('[data-i18n]');
  if (root && root.dataset.i18n) {
    try {
      i18n = JSON.parse(root.dataset.i18n) || {};
    } catch (e) {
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

  function getCookie(name) {
    var parts = ('; ' + document.cookie).split('; ' + name + '=');
    return parts.length === 2 ? decodeURIComponent(parts[1].split(';')[0]) : null;
  }

  function handle(res) {
    if (res.status === 204) {
      return null;
    }
    return res.text().then(function (text) {
      var data = null;
      if (text) {
        try {
          data = JSON.parse(text);
        } catch (e) {
          data = null;
        }
      }
      if (!res.ok) {
        var err = new Error((data && data.message) || t('requestFailed', res.status));
        err.status = res.status;
        err.errors = data && Array.isArray(data.errors) ? data.errors : null;
        throw err;
      }
      return data;
    });
  }

  // Same-origin JSON request with the CSRF header. Resolves with the parsed JSON body
  // (or null for 204) and rejects with an Error carrying status, message and errors.
  function request(method, url, body) {
    var headers = { 'Accept': 'application/json' };
    var token = getCookie('XSRF-TOKEN');
    if (token) {
      headers['X-XSRF-TOKEN'] = token;
    }
    var options = { method: method, credentials: 'same-origin', headers: headers };
    if (body !== undefined) {
      headers['Content-Type'] = 'application/json';
      options.body = JSON.stringify(body);
    }
    return fetch(url, options).then(handle);
  }

  // Multipart POST (file uploads) with the CSRF header; the browser sets the boundary.
  function upload(url, formData) {
    var headers = { 'Accept': 'application/json' };
    var token = getCookie('XSRF-TOKEN');
    if (token) {
      headers['X-XSRF-TOKEN'] = token;
    }
    return fetch(url, { method: 'POST', credentials: 'same-origin', headers: headers, body: formData })
      .then(handle);
  }

  window.Portal = { t: t, getCookie: getCookie, request: request, upload: upload };
})();
