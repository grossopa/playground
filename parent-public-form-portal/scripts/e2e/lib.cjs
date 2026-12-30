'use strict';

const fs = require('fs');
const path = require('path');
const { chromium } = require('playwright');

function env(name, fallback) {
  const value = process.env[name];
  return value === undefined || value === '' ? fallback : value;
}

function config() {
  return {
    base: env('BASE', 'http://127.0.0.1:18081').replace(/\/+$/, ''),
    adminUser: env('ADMIN_USER', env('PORTAL_ADMIN_USERNAME', 'admin')),
    adminPass: env('ADMIN_PASS', env('PORTAL_ADMIN_PASSWORD', 'Admin#Dev2026')),
    out: path.resolve(env('OUT', 'docs/evidence/logs/e2e-result.json')),
    headless: env('HEADED', '') !== '1',
    // Optional override when the browser build cached on this machine differs from
    // the one bundled with the installed Playwright version.
    chromiumExec: env('CHROMIUM_EXEC', '')
  };
}

async function launchBrowser(cfg) {
  const options = { headless: cfg.headless };
  if (cfg.chromiumExec) {
    options.executablePath = cfg.chromiumExec;
  }
  return chromium.launch(options);
}

function createTracker() {
  const state = {
    result: { startedAt: new Date().toISOString(), steps: [], expectedRejections: [] },
    blockers: [],
    warnings: [],
    expectRejection: false
  };
  state.step = (name, detail) => {
    state.result.steps.push({ name, detail: detail === undefined ? null : detail });
    console.log('[step] ' + name + (detail !== undefined ? ' ' + JSON.stringify(detail) : ''));
  };
  state.wire = (context, label) => {
    context.on('console', msg => {
      const type = msg.type();
      const entry = label + ' console.' + type + ': ' + msg.text();
      if (type === 'error') {
        if (state.expectRejection) {
          state.result.expectedRejections.push(entry);
        } else {
          state.blockers.push(entry);
        }
      } else if (type === 'warning') {
        state.warnings.push(entry);
      }
    });
    context.on('pageerror', err => state.blockers.push(label + ' pageerror: ' + err.message));
    context.on('requestfailed', req => state.blockers.push(
      label + ' requestfailed: ' + req.url() + ' ' + (req.failure() ? req.failure().errorText : '')));
    context.on('response', res => {
      if (res.status() < 400) {
        return;
      }
      const entry = label + ' http ' + res.status() + ': ' + new URL(res.url()).pathname;
      if (state.expectRejection) {
        state.result.expectedRejections.push(entry);
      } else {
        state.blockers.push(entry);
      }
    });
  };
  state.write = file => {
    fs.mkdirSync(path.dirname(file), { recursive: true });
    fs.writeFileSync(file, JSON.stringify(state.result, null, 2) + '\n');
  };
  return state;
}

async function loginAsAdmin(page, cfg) {
  await page.goto(cfg.base + '/admin/login', { waitUntil: 'networkidle' });
  await page.fill('#username', cfg.adminUser);
  await page.fill('#password', cfg.adminPass);
  await Promise.all([
    page.waitForURL(url => url.pathname === '/admin', { timeout: 15000 }),
    page.click('button[type="submit"]')
  ]);
}

async function xsrfToken(context) {
  const cookie = (await context.cookies()).find(c => c.name === 'XSRF-TOKEN');
  if (!cookie) {
    throw new Error('XSRF-TOKEN cookie missing; log in first');
  }
  return decodeURIComponent(cookie.value);
}

// 1x1 transparent PNG; enough for the upload endpoint's magic-byte check.
const TINY_PNG = Buffer.from(
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==',
  'base64');

module.exports = { env, config, launchBrowser, createTracker, loginAsAdmin, xsrfToken, TINY_PNG, chromium };
