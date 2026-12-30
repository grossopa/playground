'use strict';

// Accessibility audit (axe-core, WCAG 2.0/2.1 A+AA and best-practice rules) for the
// portal's key pages. Seeds a full-featured form through the admin API, submits it
// once through the public page and then audits anonymous, admin and public pages.
//
// Usage:
//   BASE=https://localhost:18443 ADMIN_USER=admin ADMIN_PASS=... \
//     OUT=docs/evidence/logs/a11y-audit-YYYYMMDD.json node scripts/e2e/a11y-audit.cjs
//
// Exits non-zero when a critical or serious violation is found.

const { AxeBuilder } = require('@axe-core/playwright');
const { config, launchBrowser, createTracker, loginAsAdmin, xsrfToken, TINY_PNG } = require('./lib.cjs');

const TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'best-practice'];
const BLOCKING_IMPACTS = new Set(['critical', 'serious']);

const cfg = config();
const tracker = createTracker();
tracker.result.base = cfg.base;
tracker.result.pages = [];

function fullFormPayload(imageUrl) {
  const field = (key, type, label, extra) => Object.assign({
    key, type, label, required: false, placeholder: null, helpText: null, options: [], constraints: {}
  }, extra || {});
  return {
    title: '春季亲子活动报名',
    slug: 'a11y-full-form',
    description: '请填写以下信息完成活动报名，带 * 的为必填项。',
    settings: {
      submitButtonLabel: '提交报名',
      successMessage: '报名信息已提交，感谢您的参与！',
      theme: 'FOREST',
      opensAt: null,
      closesAt: null
    },
    schema: {
      fields: [
        field('full_name', 'TEXT', '姓名', { required: true, placeholder: '请输入姓名', helpText: '请填写与证件一致的姓名', constraints: { maxLength: 50 } }),
        field('email', 'EMAIL', '电子邮箱', { required: true, placeholder: 'name@example.com' }),
        field('phone', 'PHONE', '联系电话', { required: true, placeholder: '13800138000' }),
        field('age', 'NUMBER', '年龄', { required: true, constraints: { minValue: '0', maxValue: '120' } }),
        field('birth', 'DATE', '出生日期', { constraints: { minValue: '2000-01-01', maxValue: '2026-12-31' } }),
        field('level', 'SELECT', '就读年级', { required: true, options: ['幼儿园', '小学', '初中'] }),
        field('gender', 'RADIO', '性别', { required: true, options: ['男', '女'] }),
        field('topics', 'CHECKBOX', '兴趣方向', { required: true, options: ['阅读', '运动', '音乐'], constraints: { minSelected: 1, maxSelected: 3 } }),
        field('comments', 'TEXTAREA', '补充说明', { placeholder: '可填写需要说明的情况', constraints: { maxLength: 500 } }),
        field('school', 'TEXT', '学校名称', { required: true, constraints: { maxLength: 60 } }),
        field('guardian', 'TEXT', '监护人姓名', { required: true, constraints: { maxLength: 60 } }),
        field('guardian_phone', 'PHONE', '监护人电话', { required: true, placeholder: '13800138000' }),
        field('consent', 'CONSENT', '我已知悉并同意以上信息用于本次活动报名', { required: true })
      ],
      layout: [
        { kind: 'SUBHEADING', title: '基本信息' },
        { kind: 'FIELD', key: 'full_name', width: 'FULL' },
        { kind: 'FIELD', key: 'email', width: 'HALF' },
        { kind: 'FIELD', key: 'phone', width: 'HALF' },
        { kind: 'FIELD', key: 'age', width: 'THIRD' },
        { kind: 'FIELD', key: 'birth', width: 'THIRD' },
        { kind: 'FIELD', key: 'level', width: 'THIRD' },
        { kind: 'DIVIDER' },
        { kind: 'IMAGE', width: 'FULL', image: imageUrl, title: '春季亲子活动横幅', alt: '孩子们在草地上放风筝' },
        { kind: 'SUBHEADING', title: '补充信息' },
        { kind: 'FIELD', key: 'gender', width: 'FULL' },
        { kind: 'FIELD', key: 'topics', width: 'FULL' },
        { kind: 'FIELD', key: 'comments', width: 'FULL' },
        {
          kind: 'SECTION',
          title: '学校与监护人',
          description: '请填写孩子所在学校及监护人联系方式',
          blocks: [
            { kind: 'FIELD', key: 'school', width: 'FULL' },
            { kind: 'FIELD', key: 'guardian', width: 'HALF' },
            { kind: 'FIELD', key: 'guardian_phone', width: 'HALF' }
          ]
        },
        { kind: 'FIELD', key: 'consent', width: 'FULL' }
      ]
    }
  };
}

function closedFormPayload() {
  return {
    title: '已结束的体验课预约',
    slug: 'a11y-closed-form',
    description: '',
    settings: { submitButtonLabel: '提交', successMessage: '感谢您的提交！', theme: 'DEFAULT', opensAt: null, closesAt: null },
    schema: {
      fields: [
        { key: 'name', type: 'TEXT', label: '姓名', required: true, placeholder: null, helpText: null, options: [], constraints: {} }
      ],
      layout: []
    }
  };
}

function steppedFormPayload() {
  const field = (key, type, label, extra) => Object.assign({
    key, type, label, required: false, placeholder: null, helpText: null, options: [], constraints: {}
  }, extra || {});
  return {
    title: '分步活动报名',
    slug: 'a11y-stepped-form',
    description: '请按步骤填写报名信息。',
    settings: { submitButtonLabel: '提交报名', successMessage: '报名成功，感谢您的参与！', theme: 'OCEAN', opensAt: null, closesAt: null },
    schema: {
      fields: [
        field('name', 'TEXT', '姓名', { required: true, constraints: { maxLength: 50 } }),
        field('email', 'EMAIL', '电子邮箱', { required: true }),
        field('session', 'RADIO', '参加场次', { required: true, options: ['上午场', '下午场'] }),
        field('topics', 'CHECKBOX', '兴趣方向', { required: true, options: ['参观', '讲座'], constraints: { minSelected: 1, maxSelected: 2 } }),
        field('consent', 'CONSENT', '我已知悉并同意以上信息用于本次活动报名', { required: true })
      ],
      layout: [
        { kind: 'STEP', title: '参会信息', description: '请填写您的个人信息', blocks: [
          { kind: 'FIELD', key: 'name', width: 'HALF' },
          { kind: 'FIELD', key: 'email', width: 'HALF' }
        ] },
        { kind: 'STEP', title: '参会选择', blocks: [
          { kind: 'SECTION', title: '场次与兴趣', description: '请选择参加场次与感兴趣的内容', blocks: [
            { kind: 'FIELD', key: 'session', width: 'FULL' },
            { kind: 'FIELD', key: 'topics', width: 'FULL' }
          ] },
          { kind: 'FIELD', key: 'consent', width: 'FULL' }
        ] }
      ]
    }
  };
}

async function runAxe(page, name, urlPath, status, extra) {
  const results = await new AxeBuilder({ page }).withTags(TAGS).analyze();
  const entry = {
    name,
    path: urlPath,
    status,
    violations: results.violations.map(v => ({
      id: v.id,
      impact: v.impact,
      help: v.help,
      helpUrl: v.helpUrl,
      nodes: v.nodes.map(n => ({ target: n.target, html: n.html.slice(0, 240), failureSummary: n.failureSummary }))
    })),
    incomplete: results.incomplete.map(v => ({ id: v.id, impact: v.impact, nodes: v.nodes.length })),
    passes: results.passes.length
  };
  if (extra) {
    Object.assign(entry, extra);
  }
  tracker.result.pages.push(entry);
  const nodes = entry.violations.reduce((n, v) => n + v.nodes.length, 0);
  console.log(`[axe] ${name} ${urlPath} status=${status} rules=${entry.violations.length} nodes=${nodes} passes=${entry.passes}`);
  return entry;
}

async function auditPage(page, name, urlPath, extra) {
  const response = await page.goto(cfg.base + urlPath, { waitUntil: 'networkidle' });
  const status = response ? response.status() : 0;
  return runAxe(page, name, urlPath, status, extra);
}

(async () => {
  const browser = await launchBrowser(cfg);
  let failed = false;
  try {
    const adminContext = await browser.newContext({ viewport: { width: 1440, height: 1000 }, ignoreHTTPSErrors: true });
    const anonContext = await browser.newContext({ viewport: { width: 1440, height: 1000 }, ignoreHTTPSErrors: true });
    tracker.wire(adminContext, 'admin');
    tracker.wire(anonContext, 'public');

    const admin = await adminContext.newPage();
    await loginAsAdmin(admin, cfg);
    const token = await xsrfToken(adminContext);
    const headers = { 'X-XSRF-TOKEN': token };

    const upload = await adminContext.request.post(cfg.base + '/api/admin/uploads', {
      headers,
      multipart: { file: { name: 'banner.png', mimeType: 'image/png', buffer: TINY_PNG } }
    });
    if (upload.status() !== 201) {
      throw new Error('seed upload failed: ' + upload.status() + ' ' + (await upload.text()));
    }
    const imageUrl = (await upload.json()).url;

    const created = await adminContext.request.post(cfg.base + '/api/admin/forms', {
      headers, data: fullFormPayload(imageUrl)
    });
    if (created.status() !== 201) {
      throw new Error('seed form failed: ' + created.status() + ' ' + (await created.text()));
    }
    const form = await created.json();
    const published = await adminContext.request.post(`${cfg.base}/api/admin/forms/${form.id}/publish`, { headers });
    if (published.status() !== 200) {
      throw new Error('seed publish failed: ' + published.status() + ' ' + (await published.text()));
    }

    const closed = await adminContext.request.post(cfg.base + '/api/admin/forms', {
      headers, data: closedFormPayload()
    });
    const closedForm = await closed.json();
    await adminContext.request.post(`${cfg.base}/api/admin/forms/${closedForm.id}/publish`, { headers });
    await adminContext.request.post(`${cfg.base}/api/admin/forms/${closedForm.id}/close`, { headers });

    const stepped = await adminContext.request.post(cfg.base + '/api/admin/forms', {
      headers, data: steppedFormPayload()
    });
    if (stepped.status() !== 201) {
      throw new Error('seed stepped form failed: ' + stepped.status() + ' ' + (await stepped.text()));
    }
    const steppedForm = await stepped.json();
    const steppedPublished = await adminContext.request.post(`${cfg.base}/api/admin/forms/${steppedForm.id}/publish`, { headers });
    if (steppedPublished.status() !== 200) {
      throw new Error('seed stepped publish failed: ' + steppedPublished.status() + ' ' + (await steppedPublished.text()));
    }
    tracker.step('seeded forms via API', {
      formId: form.id, imageUrl, closedFormId: closedForm.id, steppedFormId: steppedForm.id
    });

    // Anonymous visitor submits the full form once so the submitted and detail pages exist.
    const visitor = await anonContext.newPage();
    await visitor.goto(cfg.base + '/f/a11y-full-form?lang=zh', { waitUntil: 'networkidle' });
    await visitor.fill('#f_full_name', '张三');
    await visitor.fill('#f_email', 'zhang@example.com');
    await visitor.fill('#f_phone', '13800138000');
    await visitor.fill('#f_age', '36');
    await visitor.fill('#f_birth', '2015-06-01');
    await visitor.selectOption('#f_level', '小学');
    await visitor.check('input[name="f_gender"][value="女"]');
    await visitor.check('input[name="f_topics"][value="阅读"]');
    await visitor.fill('#f_comments', '希望安排靠前的位置。');
    await visitor.fill('#f_school', '实验小学');
    await visitor.fill('#f_guardian', '李四');
    await visitor.fill('#f_guardian_phone', '13900139000');
    await visitor.check('#f_consent');
    await visitor.waitForTimeout(1800);
    await Promise.all([
      visitor.waitForURL(/\/f\/a11y-full-form\/done/, { timeout: 15000 }),
      visitor.click('button[type="submit"]')
    ]);
    const doneUrl = new URL(visitor.url());
    const reference = doneUrl.searchParams.get('ref');
    tracker.step('public form submitted', { donePath: doneUrl.pathname, reference });
    await auditPage(visitor, 'public-form-submitted', doneUrl.pathname + doneUrl.search);

    await auditPage(visitor, 'public-form-zh', '/f/a11y-full-form?lang=zh');
    await auditPage(visitor, 'public-form-en', '/f/a11y-full-form?lang=en');
    await auditPage(visitor, 'public-form-ja', '/f/a11y-full-form?lang=ja');
    await auditPage(visitor, 'public-form-closed', '/f/a11y-closed-form?lang=zh');

    // Stepped wizard: landing step bar, the review step with entered answers, and the confirmation page.
    const stepper = await anonContext.newPage();
    await auditPage(stepper, 'public-stepped-zh', '/f/a11y-stepped-form?lang=zh');
    await auditPage(stepper, 'public-stepped-en', '/f/a11y-stepped-form?lang=en');
    await stepper.goto(cfg.base + '/f/a11y-stepped-form?lang=zh', { waitUntil: 'networkidle' });
    await stepper.fill('#f_name', '王五');
    await stepper.fill('#f_email', 'wang@example.com');
    await stepper.click('.pf-step-panel[data-step-index="0"] [data-wizard-next]');
    await stepper.check('input[name="f_session"][value="上午场"]');
    await stepper.check('input[name="f_topics"][value="参观"]');
    await stepper.check('#f_consent');
    await stepper.click('.pf-step-panel[data-step-index="1"] [data-wizard-next]');
    await stepper.waitForSelector('.pf-step-review:not([hidden])');
    await runAxe(stepper, 'public-stepped-review', '/f/a11y-stepped-form?lang=zh', 200, { state: 'review' });
    await stepper.waitForTimeout(1800);
    await Promise.all([
      stepper.waitForURL(/\/f\/a11y-stepped-form\/done/, { timeout: 15000 }),
      stepper.click('.pf-step-review button[type="submit"]')
    ]);
    const steppedDoneUrl = new URL(stepper.url());
    tracker.step('stepped form submitted', {
      donePath: steppedDoneUrl.pathname, reference: steppedDoneUrl.searchParams.get('ref')
    });
    await auditPage(stepper, 'public-stepped-submitted', steppedDoneUrl.pathname + steppedDoneUrl.search);

    tracker.expectRejection = true;
    await auditPage(visitor, 'public-not-found', '/f/no-such-form-a11y?lang=zh');
    await visitor.waitForTimeout(250);
    tracker.expectRejection = false;
    await auditPage(visitor, 'home-zh', '/?lang=zh');
    await auditPage(visitor, 'home-en', '/?lang=en');
    await auditPage(visitor, 'login-zh', '/admin/login?lang=zh');
    await auditPage(visitor, 'login-en', '/admin/login?lang=en');
    await auditPage(visitor, 'login-ja', '/admin/login?lang=ja');

    // Admin pages (fresh page in the authenticated context).
    const adminPage = await adminContext.newPage();
    await auditPage(adminPage, 'admin-dashboard', '/admin?lang=zh');
    await auditPage(adminPage, 'admin-forms', '/admin/forms?lang=zh');
    await auditPage(adminPage, 'admin-builder-new', '/admin/forms/new?lang=zh');
    await auditPage(adminPage, 'admin-builder-edit', `/admin/forms/${form.id}/edit?lang=zh`);
    await auditPage(adminPage, 'admin-builder-stepped', `/admin/forms/${steppedForm.id}/edit?lang=zh`);
    await auditPage(adminPage, 'admin-submissions', `/admin/forms/${form.id}/submissions?lang=zh`);
    const detailHref = await adminPage.evaluate(() => {
      const link = document.querySelector('a[href*="/admin/submissions/"]');
      return link ? link.getAttribute('href') : null;
    });
    if (!detailHref) {
      throw new Error('submissions list has no detail link');
    }
    await auditPage(adminPage, 'admin-submission-detail', detailHref + (detailHref.includes('?') ? '&' : '?') + 'lang=zh');
    await auditPage(adminPage, 'admin-audit', '/admin/audit?lang=zh');
    await auditPage(adminPage, 'admin-forms-en', '/admin/forms?lang=en');
    await auditPage(adminPage, 'admin-audit-ja', '/admin/audit?lang=ja');

    const all = tracker.result.pages.flatMap(p => p.violations.map(v => ({ page: p.name, ...v })));
    const blocking = all.filter(v => BLOCKING_IMPACTS.has(v.impact));
    const summary = {
      pages: tracker.result.pages.length,
      violationRules: all.length,
      violationNodes: all.reduce((n, v) => n + v.nodes.length, 0),
      blockingRules: blocking.length,
      byRule: {}
    };
    all.forEach(v => {
      summary.byRule[v.id] = summary.byRule[v.id] || { impact: v.impact, nodes: 0, pages: new Set() };
      summary.byRule[v.id].nodes += v.nodes.length;
      summary.byRule[v.id].pages.add(v.page);
    });
    Object.values(summary.byRule).forEach(v => { v.pages = Array.from(v.pages); });
    tracker.result.summary = summary;
    tracker.result.blockers = tracker.blockers;
    tracker.result.warnings = tracker.warnings;
    console.log('[summary] ' + JSON.stringify(summary));
    if (tracker.blockers.length) {
      console.log('[blockers] ' + JSON.stringify(tracker.blockers.slice(0, 10)));
      failed = true;
    }
    if (blocking.length) {
      failed = true;
    }
  } catch (err) {
    tracker.result.error = err.stack || String(err);
    console.error('[error] ' + tracker.result.error);
    failed = true;
  } finally {
    await browser.close();
    tracker.result.finishedAt = new Date().toISOString();
    tracker.result.ok = !failed;
    tracker.write(cfg.out);
    console.log('[out] ' + cfg.out);
  }
  process.exit(failed ? 1 : 0);
})();
