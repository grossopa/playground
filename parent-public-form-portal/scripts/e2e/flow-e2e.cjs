'use strict';

// Browser golden-path E2E for the portal: admin login -> build a form in the
// zero-build ES-module builder (fields, subheading, divider, image upload, section,
// consent) -> save draft -> publish -> public submission -> done page -> admin
// submissions list/detail -> CSV export -> close -> public closed page -> reopen.
// Every browser console error, page error, failed request or HTTP >= 400 response
// is a blocker unless explicitly expected.
//
// Usage:
//   BASE=https://localhost:18443 ADMIN_USER=admin ADMIN_PASS=... \
//     OUT=docs/evidence/logs/flow-e2e-YYYYMMDD.json node scripts/e2e/flow-e2e.cjs

const { config, launchBrowser, createTracker, loginAsAdmin, TINY_PNG } = require('./lib.cjs');

const cfg = config();
const tracker = createTracker();
tracker.result.base = cfg.base;
const checks = [];

function check(name, condition, detail) {
  const ok = !!condition;
  checks.push({ name, ok, detail: detail === undefined ? null : detail });
  if (!ok) {
    throw new Error('check failed: ' + name + (detail !== undefined ? ' — ' + JSON.stringify(detail) : ''));
  }
  console.log('[check] ' + name + (detail !== undefined ? ' ' + JSON.stringify(detail) : ''));
}

function text(page, selector) {
  return page.textContent(selector).then(value => (value || '').trim());
}

async function waitBuilder(page) {
  await page.waitForFunction(() => {
    const title = document.getElementById('preview-title');
    return !!title && title.textContent.length > 0;
  }, null, { timeout: 15000 });
}

async function addField(page, type, label, key, required) {
  await page.selectOption('#new-field-type', type);
  await page.click('#btn-add-field');
  await page.waitForSelector('#field-form:not([hidden])', { state: 'visible' });
  await page.fill('#f-label', label);
  if (key) {
    await page.fill('#f-key', key);
  }
  if (required) {
    await page.check('#f-required');
  }
}

(async () => {
  const browser = await launchBrowser(cfg);
  let failed = false;
  try {
    const adminContext = await browser.newContext({ viewport: { width: 1440, height: 1000 }, ignoreHTTPSErrors: true });
    const anonContext = await browser.newContext({ viewport: { width: 390, height: 844 }, ignoreHTTPSErrors: true });
    tracker.wire(adminContext, 'admin');
    tracker.wire(anonContext, 'public');

    const admin = await adminContext.newPage();
    admin.setDefaultTimeout(15000);
    await loginAsAdmin(admin, cfg);
    tracker.step('admin logged in');

    const suffix = Date.now().toString(36) + Math.random().toString(36).slice(2, 6);
    const slug = 'flow-' + suffix;
    const title = '春季亲子运动会报名';
    const description = '请填写以下信息完成报名，带 * 的为必填项。';
    const successMessage = '报名成功，感谢您的参与！';

    // ---------- 1. Build a new form in the browser ----------
    await admin.goto(cfg.base + '/admin/forms/new?lang=zh', { waitUntil: 'networkidle' });
    await waitBuilder(admin);
    check('new builder starts empty', (await admin.locator('#layout-list > li').count()) === 0);
    check('new builder is not dirty', await admin.locator('#dirty-flag').isHidden());

    await admin.fill('#meta-title', title);
    await admin.fill('#meta-slug', slug);
    await admin.fill('#meta-description', description);
    await admin.fill('#meta-submit-label', '提交报名');
    await admin.fill('#meta-success', successMessage);
    await admin.selectOption('#meta-theme', 'FOREST');
    await admin.fill('#meta-opens-at', '');
    check('preview reflects meta', (await text(admin, '#preview-title')) === title
      && (await admin.getAttribute('#preview-card', 'data-theme')) === 'forest');
    check('dirty flag appears after meta edit', await admin.locator('#dirty-flag').isVisible());

    await admin.click('#btn-add-subheading');
    await admin.fill('#sh-title', '基本信息');

    await addField(admin, 'TEXT', '孩子姓名', 'child_name', true);
    await addField(admin, 'EMAIL', '家长邮箱', 'parent_email', true);

    await admin.selectOption('#new-field-type', 'SELECT');
    await admin.click('#btn-add-field');
    await admin.waitForSelector('#f-options-wrap:not([hidden])', { state: 'visible' });
    await admin.fill('#f-label', '就读年级');
    await admin.fill('#f-key', 'grade');
    await admin.fill('#f-options', '幼儿园\n小学\n初中');
    await admin.check('#f-required');

    await admin.click('#btn-add-divider');

    await admin.click('#btn-add-image');
    await admin.waitForSelector('#image-form:not([hidden])', { state: 'visible' });
    await admin.fill('#img-title', '运动会横幅');
    await admin.fill('#img-alt', '孩子们在操场上参加运动会');
    const [uploadResponse] = await Promise.all([
      admin.waitForResponse(r => r.url().includes('/api/admin/uploads') && r.request().method() === 'POST'),
      admin.setInputFiles('#img-file', { name: 'banner.png', mimeType: 'image/png', buffer: TINY_PNG })
    ]);
    check('image upload accepted', uploadResponse.status() === 201, uploadResponse.status());
    await admin.waitForSelector('#img-preview:not([hidden])', { state: 'visible' });
    const imageUrl = await admin.getAttribute('#img-preview', 'src');
    check('image preview shows uploaded upload url', /^\/uploads\/[0-9a-f-]+\.png$/.test(imageUrl || ''), imageUrl);

    await admin.click('#btn-add-section');
    await admin.fill('#sec-title', '补充信息');
    await admin.fill('#sec-desc', '以下为选填内容');
    await addField(admin, 'TEXTAREA', '备注', 'notes', false);

    // Select the section again, then add a top-level consent field after it.
    await admin.locator('#layout-list > li.layout-item > .layout-item-btn', { hasText: '补充信息' }).click();
    await admin.waitForSelector('#section-form:not([hidden])', { state: 'visible' });
    await addField(admin, 'CONSENT', '我已知悉并同意以上信息用于本次活动报名', 'consent', false);

    // Structure list: real buttons inside li, child list nested in the section li.
    check('layout list has 8 top-level items', (await admin.locator('#layout-list > li.layout-item').count()) === 8);
    check('layout items are buttons', (await admin.locator('#layout-list li.layout-item > button.layout-item-btn').count()) === 9);
    check('section has one nested child', (await admin.locator('#layout-list li.layout-item ul.layout-children > li.layout-child').count()) === 1);
    check('field counter shows 5 fields', (await text(admin, '#field-count')).includes('5'), await text(admin, '#field-count'));
    check('preview shows subheading as h2', (await admin.locator('#preview-fields h2.pf-subheading').count()) === 1);
    check('preview section holds the notes field', (await admin.locator('#preview-fields fieldset.pf-section .pf-field').count()) === 1);
    check('preview labels reference controls', (await admin.locator('#preview-fields label.pf-label[for]').count()) === 4);
    check('preview renders the uploaded image', (await admin.locator('#preview-fields figure.pf-image img').count()) === 1);

    await admin.click('#btn-preview-mobile');
    check('mobile preview toggles on', (await admin.locator('#preview-stage.is-mobile').count()) === 1);
    await admin.click('#btn-preview-desktop');
    check('desktop preview toggles back', (await admin.locator('#preview-stage.is-mobile').count()) === 0);

    tracker.step('builder edits complete', { slug });

    // ---------- 2. Save draft ----------
    await admin.click('#btn-save');
    await admin.waitForURL(/\/admin\/forms\/[0-9a-f-]{36}\/edit/, { timeout: 15000 });
    await admin.waitForLoadState('networkidle');
    await waitBuilder(admin);
    const formId = new URL(admin.url()).pathname.split('/')[3];
    await admin.waitForSelector('#builder-status:not([hidden])', { state: 'visible' });
    check('saved form is a draft', (await text(admin, '#builder-status')) === '草稿', await text(admin, '#builder-status'));
    check('saved slug kept', (await admin.inputValue('#meta-slug')) === slug);
    check('publish button offered for draft', await admin.locator('#btn-publish').isVisible());
    check('public link hidden for draft', await admin.locator('#btn-public').isHidden());
    check('submissions link offered after save', await admin.locator('#btn-submissions').isVisible());
    check('builder survives reload with 8 top-level items', (await admin.locator('#layout-list > li.layout-item').count()) === 8);
    check('builder survives reload with nested child', (await admin.locator('#layout-list li.layout-item ul.layout-children > li.layout-child').count()) === 1);
    tracker.step('draft saved', { formId, slug });

    // ---------- 3. Publish ----------
    await admin.click('#btn-publish');
    await admin.waitForSelector('#btn-public:not([hidden])', { state: 'visible' });
    check('published status badge', (await text(admin, '#builder-status')) === '已发布', await text(admin, '#builder-status'));
    check('public link visible', (await admin.getAttribute('#btn-public', 'href')) === '/f/' + slug);
    check('close button offered when published', await admin.locator('#btn-close').isVisible());
    tracker.step('form published', { publicPath: '/f/' + slug });

    // ---------- 4. Public submission ----------
    const visitor = await anonContext.newPage();
    visitor.setDefaultTimeout(15000);
    const formResponse = await visitor.goto(cfg.base + '/f/' + slug + '?lang=zh', { waitUntil: 'networkidle' });
    check('public form loads', formResponse && formResponse.status() === 200, formResponse && formResponse.status());
    check('public form title rendered', (await text(visitor, 'h1')) === title);
    check('public form renders theme', (await visitor.locator('article.form-card[data-theme="forest"]').count()) === 1);
    check('public form renders subheading h2', (await visitor.locator('h2.pf-subheading').count()) === 1);
    check('public form renders image', (await visitor.locator('figure.pf-image img[alt="孩子们在操场上参加运动会"]').count()) === 1);
    await visitor.fill('#f_child_name', '王小明');
    await visitor.fill('#f_parent_email', 'parent@example.com');
    await visitor.selectOption('#f_grade', '小学');
    await visitor.fill('#f_notes', '希望参加下午场次。');
    await visitor.check('#f_consent');
    await visitor.waitForTimeout(1800);
    await Promise.all([
      visitor.waitForURL(/\/f\/flow-[a-z0-9]+\/done\?ref=/, { timeout: 15000 }),
      visitor.click('button[type="submit"]')
    ]);
    check('submitted page heading', (await text(visitor, 'h1')) === '提交成功', await text(visitor, 'h1'));
    check('submitted page success message', (await text(visitor, '.success-msg')) === successMessage);
    const reference = await text(visitor, '.ref-box code');
    check('submitted page shows reference', /^[A-Z0-9]{6,}$/.test(reference), reference);
    check('reference sits in done url', new URL(visitor.url()).searchParams.get('ref') === reference);
    tracker.step('public submission stored', { reference });

    // ---------- 5. Admin submissions, detail and CSV export ----------
    const listResponse = await admin.goto(cfg.base + '/admin/forms/' + formId + '/submissions?lang=zh', { waitUntil: 'networkidle' });
    check('submissions list loads', listResponse && listResponse.status() === 200, listResponse && listResponse.status());
    check('submissions list contains reference', (await text(admin, 'body')).includes(reference));
    check('submissions list shows one row', (await admin.locator('table.table tbody tr').count()) === 1);
    const detailHref = await admin.getAttribute('a[href*="/admin/submissions/"]', 'href');
    await admin.click('a[href*="/admin/submissions/"]');
    await admin.waitForURL(/\/admin\/submissions\/[0-9a-f-]{36}/, { timeout: 15000 });
    await admin.waitForLoadState('networkidle');
    const detailBody = await text(admin, 'body');
    check('detail page shows reference', detailBody.includes(reference));
    check('detail page shows child name', detailBody.includes('王小明'));
    check('detail page shows parent email', detailBody.includes('parent@example.com'));
    check('detail page shows selected grade', detailBody.includes('小学'));
    check('detail page shows notes', detailBody.includes('希望参加下午场次。'));
    check('detail page shows field label', detailBody.includes('孩子姓名'));

    const csvResponse = await adminContext.request.get(cfg.base + '/admin/forms/' + formId + '/export.csv');
    check('csv export status 200', csvResponse.status() === 200, csvResponse.status());
    const csvType = csvResponse.headers()['content-type'] || '';
    check('csv export content type', csvType.toLowerCase().includes('text/csv'), csvType);
    const csv = await csvResponse.text();
    check('csv export contains reference', csv.includes(reference));
    check('csv export contains answers', csv.includes('王小明') && csv.includes('parent@example.com') && csv.includes('小学'));
    tracker.step('admin verified submission', { detailPath: new URL(admin.url()).pathname, csvBytes: csv.length });

    // ---------- 6. Close the form and check the public closed page ----------
    await admin.goto(cfg.base + '/admin/forms/' + formId + '/edit?lang=zh', { waitUntil: 'networkidle' });
    await waitBuilder(admin);
    admin.once('dialog', dialog => dialog.accept());
    await admin.click('#btn-close');
    await admin.waitForSelector('#btn-reopen:not([hidden])', { state: 'visible' });
    check('closed status badge', (await text(admin, '#builder-status')) === '已关闭', await text(admin, '#builder-status'));
    const closedResponse = await visitor.goto(cfg.base + '/f/' + slug + '?lang=zh', { waitUntil: 'networkidle' });
    check('closed page loads', closedResponse && closedResponse.status() === 200, closedResponse && closedResponse.status());
    check('closed page message shown', (await text(visitor, 'body')).includes('该表单已停止收集'));
    check('closed page has no form', (await visitor.locator('#f_child_name').count()) === 0);
    tracker.step('form closed and public page gated');

    // ---------- 7. Reopen ----------
    await admin.click('#btn-reopen');
    await admin.waitForSelector('#btn-close:not([hidden])', { state: 'visible' });
    check('reopened status badge', (await text(admin, '#builder-status')) === '已发布', await text(admin, '#builder-status'));
    await visitor.goto(cfg.base + '/f/' + slug + '?lang=zh', { waitUntil: 'networkidle' });
    check('public form open again after reopen', (await visitor.locator('#f_child_name').count()) === 1);
    tracker.step('form reopened');

    tracker.result.checks = checks;
    tracker.result.artifact = { formId, slug, reference, imageUrl };
    console.log('[summary] ' + JSON.stringify({
      checks: checks.length,
      passed: checks.filter(c => c.ok).length,
      blockers: tracker.blockers.length,
      warnings: tracker.warnings.length
    }));
  } catch (err) {
    tracker.result.checks = checks;
    tracker.result.error = err.stack || String(err);
    console.error('[error] ' + tracker.result.error);
    failed = true;
  } finally {
    await browser.close();
    tracker.result.finishedAt = new Date().toISOString();
    tracker.result.blockers = tracker.blockers;
    tracker.result.warnings = tracker.warnings;
    if (tracker.blockers.length) {
      console.log('[blockers] ' + JSON.stringify(tracker.blockers.slice(0, 10)));
      failed = true;
    }
    tracker.result.ok = !failed;
    tracker.write(cfg.out);
    console.log('[out] ' + cfg.out);
  }
  process.exit(failed ? 1 : 0);
})();
