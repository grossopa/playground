'use strict';

// Browser E2E for stepped (wizard) forms: build a two-step form in the builder (add-step
// guard, steps with description, fields and a section inside steps, step delete, live
// preview) -> save draft -> publish -> drive the public wizard (example-aligned flat step
// bar with 26px numbers and state stripes, click/keyboard back on completed tabs, per-step
// required validation, Back/Continue side by side, review step, submit, confirmation step
// bar, print link, mobile layout) -> admin submissions -> no-JS fallback submission.
// Every browser console error, page error, failed request or HTTP >= 400 response is a
// blocker unless explicitly expected.
//
// Usage:
//   BASE=http://127.0.0.1:18081 ADMIN_USER=admin ADMIN_PASS=... \
//     OUT=docs/evidence/logs/wizard-e2e-YYYYMMDD.json node scripts/e2e/wizard-e2e.cjs

const fs = require('fs');
const path = require('path');
const { config, launchBrowser, createTracker, loginAsAdmin } = require('./lib.cjs');

const cfg = config();
const tracker = createTracker();
tracker.result.base = cfg.base;
const checks = [];
const shotsDir = process.env.SHOTS ? path.resolve(process.env.SHOTS) : path.resolve('docs/evidence/screenshots');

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

async function shot(page, name, fullPage) {
  fs.mkdirSync(shotsDir, { recursive: true });
  const file = path.join(shotsDir, name + '.png');
  await page.screenshot({ path: file, fullPage: fullPage !== false });
  console.log('[shot] ' + file);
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

function panelVisible(page, index) {
  return page.locator('.pf-step-panel[data-step-index="' + index + '"]').isVisible();
}

async function printWorks(page, selector) {
  await page.evaluate(() => {
    window.__pfPrinted = 0;
    window.print = () => { window.__pfPrinted += 1; };
  });
  await page.click(selector);
  return (await page.evaluate(() => window.__pfPrinted)) === 1;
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
    admin.setDefaultTimeout(15000);
    await loginAsAdmin(admin, cfg);
    tracker.step('admin logged in');

    const suffix = Date.now().toString(36) + Math.random().toString(36).slice(2, 6);
    const slug = 'wizard-' + suffix;
    const title = '高峰论坛参会报名';
    const successMessage = '报名成功，感谢您的参与！';
    const consentLabel = '我已知悉并同意以上信息仅用于本次活动报名';

    // ---------- 1. Build a stepped form in the builder ----------
    await admin.goto(cfg.base + '/admin/forms/new?lang=zh', { waitUntil: 'networkidle' });
    await waitBuilder(admin);
    check('add-step control offered for a new form', await admin.locator('#btn-add-step').isVisible());
    check('step editor hidden before selecting a step', await admin.locator('#step-form').isHidden());

    await admin.click('#btn-add-subheading');
    await admin.fill('#sh-title', '临时子标题');
    await admin.click('#btn-add-step');
    check('add-step guard blocks mixed top-level layouts', await admin.locator('#builder-alert').isVisible()
      && (await text(admin, '#builder-alert')).includes('分步表单的顶层只能包含步骤'));
    check('blocked add-step leaves the tree unchanged',
      (await admin.locator('#layout-list > li.layout-item').count()) === 1
        && (await admin.locator('#step-form').isHidden()));
    admin.once('dialog', dialog => dialog.accept());
    await admin.click('#btn-delete-block');
    check('temporary subheading removed', (await admin.locator('#layout-list > li.layout-item').count()) === 0);
    await admin.reload({ waitUntil: 'networkidle' });
    await waitBuilder(admin);

    await admin.fill('#meta-title', title);
    await admin.fill('#meta-slug', slug);
    await admin.fill('#meta-description', '请按步骤填写参会信息，带 * 的为必填项。');
    await admin.fill('#meta-submit-label', '提交报名');
    await admin.fill('#meta-success', successMessage);
    await admin.selectOption('#meta-theme', 'OCEAN');
    check('preview reflects an ocean theme selection', (await admin.getAttribute('#preview-card', 'data-theme')) === 'ocean');
    await admin.selectOption('#meta-theme', 'DEFAULT');
    check('preview reflects meta and default red theme', (await text(admin, '#preview-title')) === title
      && (await admin.getAttribute('#preview-card', 'data-theme')) === 'default');

    // Step 1: title, description and two half-width fields inside the step.
    await admin.click('#btn-add-step');
    await admin.waitForSelector('#step-form:not([hidden])', { state: 'visible' });
    check('new step opens the step editor with defaults', (await admin.inputValue('#step-title')) === '步骤标题'
      && (await text(admin, '#btn-delete-block')) === '删除步骤');
    check('step row and preview placeholder appear',
      (await text(admin, '#layout-list > li.layout-item .field-name')) === '步骤标题'
        && (await admin.locator('#preview-fields > section.pf-step-panel .preview-step-empty').count()) === 1);
    await admin.fill('#step-title', '参会信息');
    await admin.fill('#step-desc', '请填写您的个人信息');
    check('preview shows the edited step title',
      (await admin.locator('#preview-fields > section.pf-step-panel > h2.pf-step-title').textContent()) === '参会信息');

    await addField(admin, 'TEXT', '姓名', 'name', true);
    await admin.selectOption('#f-width', 'HALF');
    await addField(admin, 'EMAIL', '邮箱', 'email', true);
    await admin.selectOption('#f-width', 'HALF');

    // Step 2: a section with radio + checkbox fields inside, then a consent field at step level.
    await admin.click('#btn-add-step');
    await admin.waitForSelector('#step-form:not([hidden])', { state: 'visible' });
    await admin.fill('#step-title', '参会选择');
    await admin.click('#btn-add-section');
    await admin.waitForSelector('#section-form:not([hidden])', { state: 'visible' });
    await admin.fill('#sec-title', '场次与兴趣');
    await admin.fill('#sec-desc', '请选择参加场次与感兴趣的内容');

    await addField(admin, 'RADIO', '参加场次', 'session', true);
    await admin.waitForSelector('#f-options-wrap:not([hidden])', { state: 'visible' });
    await admin.fill('#f-options', '上午场\n下午场');
    await addField(admin, 'CHECKBOX', '兴趣方向', 'interests', true);
    await admin.waitForSelector('#f-options-wrap:not([hidden])', { state: 'visible' });
    await admin.fill('#f-options', '参观\n讲座');

    // Select step 2 again, then add the consent field at step level (after the section).
    await admin.locator('#layout-list > li.layout-item > .layout-item-btn', { hasText: '参会选择' }).click();
    await admin.waitForSelector('#step-form:not([hidden])', { state: 'visible' });
    await addField(admin, 'CONSENT', consentLabel, 'consent', false);

    // Temporary third step to exercise step deletion, then remove it again.
    await admin.locator('#layout-list > li.layout-item > .layout-item-btn', { hasText: '参会选择' }).click();
    await admin.click('#btn-add-step');
    await admin.fill('#step-title', '临时步骤');
    check('third step inserted after the selected step', (await admin.locator('#layout-list > li.layout-item').count()) === 3
      && (await admin.locator('#preview-fields > section.pf-step-panel').count()) === 3);
    const dialogMessage = await new Promise(resolve => {
      admin.once('dialog', dialog => {
        const message = dialog.message();
        dialog.accept().then(() => resolve(message));
      });
      admin.click('#btn-delete-block');
    });
    check('step delete asks for confirmation naming the step',
      dialogMessage.includes('确定删除步骤“临时步骤”'), dialogMessage);
    check('deleted step removed from tree and preview', (await admin.locator('#layout-list > li.layout-item').count()) === 2
      && (await admin.locator('#preview-fields > section.pf-step-panel').count()) === 2);

    check('tree has two top-level steps with nested children', (await admin.locator('#layout-list > li.layout-item').count()) === 2
      && (await admin.locator('#layout-list li.layout-child').count()) === 6
      && (await admin.locator('#layout-list > li.layout-item > ul.layout-children > li.layout-child').count()) === 4);
    const stepMetas = await admin.locator('#layout-list > li.layout-item > .layout-item-btn .field-meta').allTextContents();
    check('step rows show child counts', stepMetas.join('|') === '步骤 · 2 项内容|步骤 · 2 项内容', stepMetas);
    check('field counter shows 5 fields', (await text(admin, '#field-count')).includes('5'), await text(admin, '#field-count'));
    check('preview renders two step panels in order',
      (await admin.locator('#preview-fields > section.pf-step-panel > h2.pf-step-title').allTextContents()).join('|')
        === '参会信息|参会选择');
    const previewStep1 = admin.locator('#preview-fields > section.pf-step-panel').nth(0);
    const previewStep2 = admin.locator('#preview-fields > section.pf-step-panel').nth(1);
    check('preview step 1 shows description and two half fields',
      (await previewStep1.locator('.pf-step-desc').textContent()) === '请填写您的个人信息'
        && (await previewStep1.locator('.pf-field.w-half').count()) === 2);
    check('preview step 2 shows section, options and consent',
      (await previewStep2.locator('fieldset.pf-section .pf-field').count()) === 2
        && (await previewStep2.locator('fieldset.pf-section .pf-options').count()) === 2
        && (await previewStep2.locator('.pf-consent').count()) === 1);

    await admin.locator('#layout-list > li.layout-item > .layout-item-btn', { hasText: '参会信息' }).click();
    await admin.waitForSelector('#step-form:not([hidden])', { state: 'visible' });
    await shot(admin, 'wizard-01-builder-steps');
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
    check('builder survives reload with both steps',
      (await admin.locator('#layout-list > li.layout-item').count()) === 2
        && (await admin.locator('#layout-list li.layout-child').count()) === 6
        && (await admin.locator('#preview-fields > section.pf-step-panel').count()) === 2);
    await admin.locator('#layout-list > li.layout-item > .layout-item-btn', { hasText: '参会信息' }).click();
    await admin.waitForSelector('#step-form:not([hidden])', { state: 'visible' });
    check('step editor reloads saved title and description',
      (await admin.inputValue('#step-title')) === '参会信息'
        && (await admin.inputValue('#step-desc')) === '请填写您的个人信息');
    tracker.step('draft saved', { formId, slug });

    // ---------- 3. Publish ----------
    await admin.click('#btn-publish');
    await admin.waitForSelector('#btn-public:not([hidden])', { state: 'visible' });
    check('published status badge', (await text(admin, '#builder-status')) === '已发布', await text(admin, '#builder-status'));
    check('public link visible', (await admin.getAttribute('#btn-public', 'href')) === '/f/' + slug);
    tracker.step('form published', { publicPath: '/f/' + slug });

    // ---------- 4. Public wizard: landing state ----------
    const visitor = await anonContext.newPage();
    visitor.setDefaultTimeout(15000);
    const formResponse = await visitor.goto(cfg.base + '/f/' + slug + '?lang=zh', { waitUntil: 'networkidle' });
    check('public wizard loads', formResponse && formResponse.status() === 200, formResponse && formResponse.status());
    check('form is marked as wizard', (await visitor.locator('form.pf-wizard').count()) === 1);
    check('theme applied to the wizard card', (await visitor.locator('article.form-card[data-theme="default"]').count()) === 1);
    check('form.js adds the js class', await visitor.evaluate(() => document.documentElement.classList.contains('js')));
    check('step bar shows steps, review and confirmation',
      (await visitor.locator('.pf-steps-nav .pf-step').count()) === 4
        && (await visitor.locator('.pf-steps-nav .pf-step-label').allTextContents()).join('|') === '参会信息|参会选择|审核|确认');
    check('step bar numbers start at 1',
      (await visitor.locator('.pf-steps-nav .pf-step .pf-step-num').allTextContents()).join('|') === '1|2|3|4');
    check('first step is current', (await visitor.locator('.pf-steps-nav .pf-step.is-current .pf-step-label').textContent()) === '参会信息'
      && (await visitor.getAttribute('.pf-steps-nav .pf-step.is-current', 'aria-current')) === 'step');
    const barStyle = await visitor.evaluate(() => {
      const track = getComputedStyle(document.querySelector('.pf-steps-nav .pf-steps'));
      const tabs = Array.from(document.querySelectorAll('.pf-steps-nav .pf-step'));
      const pick = li => {
        const cs = getComputedStyle(li);
        return {
          bg: cs.backgroundColor,
          stripe: cs.borderBottomWidth + ' ' + cs.borderBottomColor,
          radius: cs.borderTopLeftRadius,
          color: cs.color,
          numColor: getComputedStyle(li.querySelector('.pf-step-num')).color,
          labelSize: getComputedStyle(li.querySelector('.pf-step-label')).fontSize,
          numSize: getComputedStyle(li.querySelector('.pf-step-num')).fontSize,
          height: Math.round(li.getBoundingClientRect().height)
        };
      };
      const gap = Math.round(tabs[1].getBoundingClientRect().left - tabs[0].getBoundingClientRect().right);
      return { trackBg: track.backgroundColor, gap: gap, current: pick(tabs[0]), upcoming: pick(tabs[1]) };
    });
    check('step bar uses the example palette: #eeeeee track, 40px flat tabs, 26px numbers, 12px labels, 5px stripes',
      barStyle.trackBg === 'rgb(238, 238, 238)'
        && barStyle.gap === 1
        && barStyle.current.bg === 'rgb(247, 207, 206)'
        && barStyle.current.stripe === '5px rgb(204, 0, 0)'
        && barStyle.current.color === 'rgb(0, 0, 0)'
        && barStyle.current.radius === '0px'
        && barStyle.current.numSize === '26px'
        && barStyle.current.labelSize === '12px'
        && barStyle.current.height === 40
        && barStyle.upcoming.bg === 'rgb(238, 238, 238)'
        && barStyle.upcoming.stripe === '5px rgb(132, 132, 132)'
        && barStyle.upcoming.numColor === 'rgb(132, 132, 132)'
        && barStyle.upcoming.color === 'rgb(107, 107, 107)'
        && barStyle.upcoming.height === 40,
      barStyle);
    check('only the first panel is visible', await panelVisible(visitor, 0)
      && !(await panelVisible(visitor, 1)) && !(await panelVisible(visitor, 2)));
    check('continue buttons name the next step',
      (await text(visitor, '.pf-step-panel[data-step-index="0"] [data-wizard-next]')) === '下一步：参会选择'
        && (await text(visitor, '.pf-step-panel[data-step-index="1"] [data-wizard-next]')) === '下一步：审核');
    const actionsLayout = await visitor.evaluate(() => {
      const panel = document.querySelector('.pf-step-panel[data-step-index="0"]');
      const next = panel.querySelector('[data-wizard-next]').getBoundingClientRect();
      const title = panel.querySelector('.pf-step-title').getBoundingClientRect();
      return {
        offset: Math.round(next.left - title.left),
        nextLeft: Math.round(next.left),
        titleLeft: Math.round(title.left)
      };
    });
    check('first-step continue button sits 237px from the content left like the example',
      Math.abs(actionsLayout.offset - 237) <= 2, actionsLayout);
    check('fallback submit hidden when JS works', await visitor.locator('.pf-actions-fallback').isHidden());
    const printStyle = await visitor.evaluate(() => {
      const btn = document.querySelector('.form-head-top .pf-print');
      const cs = getComputedStyle(btn);
      return {
        display: cs.display,
        color: cs.color,
        bg: cs.backgroundColor,
        border: cs.borderTopWidth,
        fontSize: cs.fontSize,
        lineHeight: cs.lineHeight,
        icon: !!btn.querySelector('svg'),
        text: btn.textContent.trim()
      };
    });
    check('print control is the example red 11px text link with a printer icon',
      // A flex item blockifies inline-flex, so the computed display is flex inside the header row.
      printStyle.display === 'flex' && printStyle.color === 'rgb(204, 0, 0)'
        && printStyle.bg === 'rgba(0, 0, 0, 0)' && printStyle.border === '0px'
        && printStyle.fontSize === '11px' && printStyle.lineHeight === '20px'
        && printStyle.icon && printStyle.text === '打印页面',
      printStyle);
    check('print button visible and calls window.print',
      await visitor.locator('.form-head-top .pf-print').isVisible()
        && await printWorks(visitor, '.form-head-top [data-pf-print]'));

    // ---------- 5. Per-step validation ----------
    await visitor.click('.pf-step-panel[data-step-index="0"] [data-wizard-next]');
    check('empty step 1 stays on step 1', await panelVisible(visitor, 0) && !(await panelVisible(visitor, 1)));
    check('required fields get has-error', (await visitor.locator('.pf-step-panel[data-step-index="0"] .pf-field.has-error').count()) === 2);
    check('client error text shown on both fields',
      (await visitor.locator('.pf-step-panel[data-step-index="0"] .pf-error[data-client-error]').allTextContents()).join('|')
        === '此项为必填项|此项为必填项');
    check('aria-invalid set on invalid controls',
      (await visitor.getAttribute('#f_name', 'aria-invalid')) === 'true'
        && (await visitor.getAttribute('#f_email', 'aria-invalid')) === 'true');
    // Let the 150ms border-color transition finish before sampling the error palette.
    await visitor.waitForTimeout(200);
    const errorStyle = await visitor.evaluate(() => {
      const cs = getComputedStyle(document.getElementById('f_name'));
      return { border: cs.borderTopColor, bg: cs.backgroundColor };
    });
    check('invalid wizard controls use the example pink fill with red border',
      errorStyle.border === 'rgb(204, 0, 0)' && errorStyle.bg === 'rgb(247, 207, 206)', errorStyle);
    check('focus moves to the first invalid control',
      await visitor.evaluate(() => document.activeElement && document.activeElement.id === 'f_name'));
    await shot(visitor, 'wizard-02-step1-validation');

    await visitor.fill('#f_name', '小明');
    check('typing clears that field error only', (await visitor.locator('.pf-step-panel[data-step-index="0"] .pf-field.has-error').count()) === 1);
    await visitor.fill('#f_email', 'ming@example.com');
    check('errors cleared once both fields are filled',
      (await visitor.locator('.pf-step-panel[data-step-index="0"] .pf-field.has-error').count()) === 0
        && (await visitor.locator('.pf-step-panel[data-step-index="0"] .pf-error').count()) === 0
        && (await visitor.getAttribute('#f_name', 'aria-invalid')) === 'false');

    // ---------- 6. Continue / Back between steps ----------
    await visitor.click('.pf-step-panel[data-step-index="0"] [data-wizard-next]');
    check('continue shows step 2 and hides step 1', await panelVisible(visitor, 1) && !(await panelVisible(visitor, 0)));
    const sectionTitleStyle = await visitor.evaluate(() => {
      const cs = getComputedStyle(document.querySelector('.pf-step-panel[data-step-index="1"] .pf-section-title'));
      return { size: cs.fontSize, color: cs.color, line: cs.textDecorationLine, paddingBottom: cs.paddingBottom };
    });
    check('section captions match the example underlined 14px #333 heading',
      sectionTitleStyle.size === '14px' && sectionTitleStyle.color === 'rgb(51, 51, 51)'
        && sectionTitleStyle.line === 'underline' && sectionTitleStyle.paddingBottom === '7px',
      sectionTitleStyle);
    const completeTab = await visitor.locator('.pf-steps-nav .pf-step[data-step-index="0"]').evaluate(li => {
      const cs = getComputedStyle(li);
      const after = getComputedStyle(li, '::after');
      const before = getComputedStyle(li, '::before');
      return {
        cls: li.className,
        num: li.querySelector('.pf-step-num').textContent,
        label: li.querySelector('.pf-step-label').textContent,
        bg: cs.backgroundColor,
        stripe: cs.borderBottomWidth + ' ' + cs.borderBottomColor,
        color: cs.color,
        paddingRight: cs.paddingRight,
        cursor: cs.cursor,
        tabindex: li.getAttribute('tabindex'),
        underline: getComputedStyle(li.querySelector('.pf-step-label')).textDecorationLine,
        tickBg: after.backgroundColor,
        tickGrad: after.backgroundImage,
        tickRadius: after.borderRadius,
        tickW: after.width,
        tickH: after.height,
        tickRight: after.right,
        tickCheck: before.borderRightWidth
      };
    });
    check('completed step keeps its number and turns into the example grey tab with the 14px glossy tick',
      completeTab.cls === 'pf-step is-complete'
        && completeTab.num === '1' && completeTab.label === '参会信息'
        && completeTab.bg === 'rgb(118, 118, 118)'
        && completeTab.stripe === '5px rgb(71, 71, 71)'
        && completeTab.color === 'rgb(255, 255, 255)'
        && completeTab.paddingRight === '28px'
        && completeTab.cursor === 'pointer' && completeTab.tabindex === '0'
        && completeTab.underline === 'underline'
        && completeTab.tickBg === 'rgba(0, 0, 0, 0)'
        && completeTab.tickGrad.indexOf('radial-gradient') === 0
        && completeTab.tickRadius === '50%'
        && completeTab.tickW === '14px' && completeTab.tickH === '14px' && completeTab.tickRight === '7px'
        && completeTab.tickCheck === '2px',
      completeTab);
    check('step 2 indicator is current', (await visitor.getAttribute('.pf-steps-nav .pf-step[data-step-index="1"]', 'aria-current')) === 'step');
    const step2Actions = await visitor.evaluate(() => {
      const panel = document.querySelector('.pf-step-panel[data-step-index="1"]');
      const title = panel.querySelector('.pf-step-title').getBoundingClientRect();
      const back = panel.querySelector('[data-wizard-back]').getBoundingClientRect();
      const next = panel.querySelector('[data-wizard-next]').getBoundingClientRect();
      return {
        gap: Math.round(next.left - back.right),
        sameRow: Math.abs(next.top - back.top) < 1,
        backOffset: Math.round(back.left - title.left)
      };
    });
    check('back and continue block is indented 168px like the example with a 10px gap',
      step2Actions.sameRow && step2Actions.gap >= 6 && step2Actions.gap <= 14
        && Math.abs(step2Actions.backOffset - 168) <= 2, step2Actions);
    check('focus moves to the step 2 heading',
      await visitor.evaluate(() => document.activeElement && document.activeElement.id === 'pf_step_1'));
    await shot(visitor, 'wizard-03-step2');

    const step1Indicator = visitor.locator('.pf-steps-nav .pf-step[data-step-index="0"]');
    await step1Indicator.hover();
    await visitor.waitForTimeout(150);
    const hoverStyle = await step1Indicator.evaluate(li => {
      const cs = getComputedStyle(li);
      return {
        bg: cs.backgroundColor,
        stripe: cs.borderBottomWidth + ' ' + cs.borderBottomColor,
        color: cs.color
      };
    });
    check('hovering a completed step previews the example pink tint with #464749 text',
      hoverStyle.bg === 'rgb(247, 207, 206)' && hoverStyle.stripe === '5px rgb(71, 71, 71)'
        && hoverStyle.color === 'rgb(70, 71, 73)', hoverStyle);
    await step1Indicator.click();
    check('clicking a completed step returns to it with values kept',
      await panelVisible(visitor, 0) && !(await panelVisible(visitor, 1))
        && (await visitor.locator('.pf-steps-nav .pf-step.is-current .pf-step-label').textContent()) === '参会信息'
        && (await visitor.locator('.pf-steps-nav .pf-step.is-complete').count()) === 0
        && (await visitor.inputValue('#f_name')) === '小明');
    await visitor.click('.pf-step-panel[data-step-index="0"] [data-wizard-next]');
    await step1Indicator.focus();
    await visitor.keyboard.press('Enter');
    check('keyboard Enter on a completed step goes back too', await panelVisible(visitor, 0)
      && (await visitor.locator('.pf-steps-nav .pf-step.is-current .pf-step-label').textContent()) === '参会信息');
    await visitor.click('.pf-step-panel[data-step-index="0"] [data-wizard-next]');

    await visitor.click('.pf-step-panel[data-step-index="1"] [data-wizard-back]');
    check('back returns to step 1 with values kept', await panelVisible(visitor, 0)
      && (await visitor.inputValue('#f_name')) === '小明' && (await visitor.inputValue('#f_email')) === 'ming@example.com');
    check('back resets indicators and numbers',
      (await visitor.locator('.pf-steps-nav .pf-step.is-current .pf-step-label').textContent()) === '参会信息'
        && (await visitor.locator('.pf-steps-nav .pf-step.is-complete').count()) === 0
        && (await visitor.locator('.pf-steps-nav .pf-step[tabindex]').count()) === 0
        && (await visitor.locator('.pf-steps-nav .pf-step[data-step-index="0"]').getAttribute('tabindex')) === null
        && (await visitor.locator('.pf-steps-nav .pf-step .pf-step-num').allTextContents()).join('|') === '1|2|3|4');

    await visitor.click('.pf-step-panel[data-step-index="0"] [data-wizard-next]');
    await visitor.click('.pf-step-panel[data-step-index="1"] [data-wizard-next]');
    check('empty step 2 stays on step 2', await panelVisible(visitor, 1) && !(await panelVisible(visitor, 2)));
    check('step 2 required fields flagged', (await visitor.locator('.pf-step-panel[data-step-index="1"] .pf-field.has-error').count()) === 3
      && (await visitor.locator('.pf-step-panel[data-step-index="1"] [aria-invalid="true"]').count()) === 5);
    await shot(visitor, 'wizard-04-step2-validation');

    await visitor.check('input[name="f_session"][value="上午场"]');
    await visitor.check('input[name="f_interests"][value="参观"]');
    await visitor.check('input[name="f_interests"][value="讲座"]');
    await visitor.check('#f_consent');
    check('errors clear as step 2 is completed', (await visitor.locator('.pf-step-panel[data-step-index="1"] .pf-field.has-error').count()) === 0);

    // ---------- 7. Review step ----------
    await visitor.click('.pf-step-panel[data-step-index="1"] [data-wizard-next]');
    check('continue opens the review step', await panelVisible(visitor, 2) && !(await panelVisible(visitor, 1)));
    check('review indicator is current with two completed steps',
      (await visitor.locator('.pf-steps-nav .pf-step.is-current .pf-step-label').textContent()) === '审核'
        && (await visitor.locator('.pf-steps-nav .pf-step.is-complete').count()) === 2);
    check('review groups answers per step',
      (await visitor.locator('#pf-review .pf-review-group').count()) === 2
        && (await visitor.locator('#pf-review .pf-review-title').allTextContents()).join('|') === '参会信息|参会选择');
    const rows = await visitor.locator('#pf-review .pf-review-row').evaluateAll(items => items.map(item => [
      item.querySelector('dt').textContent, item.querySelector('dd').textContent
    ]));
    check('review rows mirror the answers', JSON.stringify(rows) === JSON.stringify([
      ['姓名', '小明'],
      ['邮箱', 'ming@example.com'],
      ['参加场次', '上午场'],
      ['兴趣方向', '参观、讲座'],
      [consentLabel, '已同意']
    ]), rows);
    const reviewEvenClasses = await visitor.locator('#pf-review .pf-review-row')
      .evaluateAll(items => items.map(item => item.classList.contains('is-even')));
    check('review rows alternate striping like the example (first row striped) and empty hint is hidden',
      (await visitor.locator('#pf-review .pf-review-row.is-even').count()) === 3
        && JSON.stringify(reviewEvenClasses) === JSON.stringify([true, false, true, false, true])
        && (await visitor.locator('#pf-review-empty').isHidden()),
      reviewEvenClasses);
    const reviewStyle = await visitor.evaluate(() => {
      const row = document.querySelector('#pf-review .pf-review-row');
      const even = document.querySelector('#pf-review .pf-review-row.is-even');
      const title = document.querySelector('#pf-review .pf-review-title');
      const rowCs = getComputedStyle(row);
      const titleCs = getComputedStyle(title);
      return {
        evenBg: getComputedStyle(even).backgroundColor,
        dtWeight: getComputedStyle(row.querySelector('dt')).fontWeight,
        titleLine: titleCs.textDecorationLine,
        titleSize: titleCs.fontSize,
        titleColor: titleCs.color,
        columns: rowCs.gridTemplateColumns,
        border: rowCs.borderTopColor,
        padding: rowCs.paddingTop + ' ' + rowCs.paddingRight,
        fontSize: rowCs.fontSize
      };
    });
    check('review rows follow the example: 12px text, 220px bold label, #F3F3F3 rules, stripes and 14px underlined caption',
      reviewStyle.evenBg === 'rgb(247, 247, 247)' && Number(reviewStyle.dtWeight) >= 700
        && reviewStyle.titleLine === 'underline' && reviewStyle.columns.indexOf('220px') === 0
        && reviewStyle.border === 'rgb(243, 243, 243)' && reviewStyle.padding === '2px 3px'
        && reviewStyle.fontSize === '12px' && reviewStyle.titleSize === '14px'
        && reviewStyle.titleColor === 'rgb(51, 51, 51)',
      reviewStyle);
    check('review shows the configured submit label', (await text(visitor, '.pf-step-review button[type="submit"]')) === '提交报名');
    await shot(visitor, 'wizard-05-review');

    await visitor.click('.pf-step-review [data-wizard-back]');
    check('back from review returns to step 2', await panelVisible(visitor, 1));
    await visitor.click('.pf-step-panel[data-step-index="1"] [data-wizard-next]');
    check('review rebuilt after returning', (await visitor.locator('#pf-review .pf-review-row').count()) === 5);

    // ---------- 8. Submit and confirmation ----------
    await visitor.waitForTimeout(1800);
    await Promise.all([
      visitor.waitForURL(new RegExp('/f/' + slug + '/done\\?ref='), { timeout: 15000 }),
      visitor.click('.pf-step-review button[type="submit"]')
    ]);
    check('confirmation heading', (await text(visitor, 'h1')) === '提交成功', await text(visitor, 'h1'));
    check('confirmation success message', (await text(visitor, '.success-msg')) === successMessage);
    const reference = await text(visitor, '.ref-box code');
    check('confirmation shows reference', /^[A-Z0-9]{6,}$/.test(reference), reference);
    check('reference sits in done url', new URL(visitor.url()).searchParams.get('ref') === reference);
    check('confirmation step bar marks steps done and confirmation current',
      (await visitor.locator('.pf-steps-done .pf-step').count()) === 4
        && (await visitor.locator('.pf-steps-done .pf-step.is-complete').count()) === 3
        && (await visitor.locator('.pf-steps-done .pf-step.is-current .pf-step-label').textContent()) === '确认'
        && (await text(visitor, '.pf-steps-done .pf-step.is-current .pf-step-num')) === '4');
    const doneTabs = await visitor.locator('.pf-steps-done .pf-step.is-complete').evaluateAll(items => items.map(li => {
      const cs = getComputedStyle(li);
      return {
        num: li.querySelector('.pf-step-num').textContent,
        bg: cs.backgroundColor,
        stripe: cs.borderBottomWidth + ' ' + cs.borderBottomColor,
        color: cs.color,
        cursor: cs.cursor,
        tabindex: li.getAttribute('tabindex'),
        tickRadius: getComputedStyle(li, '::after').borderRadius,
        underline: getComputedStyle(li.querySelector('.pf-step-label')).textDecorationLine
      };
    }));
    check('completed confirmation steps keep numbers and show grey example tabs with ticks without click affordance',
      doneTabs.length === 3 && doneTabs.map(t => t.num).join('|') === '1|2|3'
        && doneTabs.every(t => t.tickRadius === '50%' && t.cursor === 'default'
          && t.tabindex === null && t.underline === 'none'
          && t.bg === 'rgb(118, 118, 118)' && t.stripe === '5px rgb(71, 71, 71)'
          && t.color === 'rgb(255, 255, 255)'),
      doneTabs);
    const doneCurrent = await visitor.locator('.pf-steps-done .pf-step.is-current').evaluate(li => {
      const cs = getComputedStyle(li);
      return {
        bg: cs.backgroundColor,
        stripe: cs.borderBottomWidth + ' ' + cs.borderBottomColor,
        color: cs.color
      };
    });
    check('confirmation current tab uses the example pink fill with the #CC0000 stripe',
      doneCurrent.bg === 'rgb(247, 207, 206)' && doneCurrent.stripe === '5px rgb(204, 0, 0)'
        && doneCurrent.color === 'rgb(0, 0, 0)', doneCurrent);
    check('confirmation print button calls window.print',
      await printWorks(visitor, '.done-actions [data-pf-print]'));
    await shot(visitor, 'wizard-06-confirmation');
    tracker.step('public wizard submitted', { reference });

    // ---------- 9. Admin submissions ----------
    const listResponse = await admin.goto(cfg.base + '/admin/forms/' + formId + '/submissions?lang=zh', { waitUntil: 'networkidle' });
    check('admin submissions list loads', listResponse && listResponse.status() === 200, listResponse && listResponse.status());
    check('admin submissions list contains the reference', (await text(admin, 'body')).includes(reference));
    check('admin submissions list shows one row', (await admin.locator('table.table tbody tr').count()) === 1);
    await admin.click('a[href*="/admin/submissions/"]');
    await admin.waitForURL(/\/admin\/submissions\/[0-9a-f-]{36}/, { timeout: 15000 });
    await admin.waitForLoadState('networkidle');
    const detailBody = await text(admin, 'body');
    check('admin detail shows the wizard answers',
      detailBody.includes(reference) && detailBody.includes('小明') && detailBody.includes('ming@example.com')
        && detailBody.includes('参加场次') && detailBody.includes('上午场')
        && detailBody.includes('兴趣方向') && detailBody.includes('参观') && detailBody.includes('讲座'));
    tracker.step('admin verified submission', { detailPath: new URL(admin.url()).pathname });

    // ---------- 10. Mobile layout ----------
    const mobileContext = await browser.newContext({ viewport: { width: 390, height: 844 }, ignoreHTTPSErrors: true });
    tracker.wire(mobileContext, 'mobile');
    const mobile = await mobileContext.newPage();
    mobile.setDefaultTimeout(15000);
    await mobile.goto(cfg.base + '/f/' + slug + '?lang=zh', { waitUntil: 'networkidle' });
    check('mobile: no horizontal overflow', await mobile.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth));
    const mobileBar = await mobile.evaluate(() => {
      const bar = document.querySelector('.pf-steps-nav .pf-steps').getBoundingClientRect();
      const items = Array.from(document.querySelectorAll('.pf-steps-nav .pf-step'));
      const rows = new Set(items.map(li => Math.round(li.getBoundingClientRect().top)));
      return {
        count: items.length,
        rows: rows.size,
        contained: items.every(li => {
          const rect = li.getBoundingClientRect();
          return rect.left >= bar.left - 1 && rect.right <= bar.right + 1;
        })
      };
    });
    check('mobile: step bar tabs wrap within the track without overflow',
      mobileBar.count === 4 && mobileBar.rows >= 1 && mobileBar.rows <= 2 && mobileBar.contained, mobileBar);
    await mobile.fill('#f_name', '手机用户');
    await mobile.fill('#f_email', 'mobile@example.com');
    await mobile.click('.pf-step-panel[data-step-index="0"] [data-wizard-next]');
    check('mobile: step 2 visible without overflow', await panelVisible(mobile, 1)
      && await mobile.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth));
    const mobileBackOffset = await mobile.evaluate(() => {
      const panel = document.querySelector('.pf-step-panel[data-step-index="1"]');
      const title = panel.querySelector('.pf-step-title').getBoundingClientRect();
      const back = panel.querySelector('[data-wizard-back]').getBoundingClientRect();
      return Math.round(back.left - title.left);
    });
    check('mobile: action buttons reset to the content edge', Math.abs(mobileBackOffset) <= 1, mobileBackOffset);
    await shot(mobile, 'wizard-07-mobile-step2');
    await mobileContext.close();

    // ---------- 11. No-JS fallback ----------
    const noJsContext = await browser.newContext({ viewport: { width: 1280, height: 900 }, javaScriptEnabled: false, ignoreHTTPSErrors: true });
    tracker.wire(noJsContext, 'nojs');
    const noJs = await noJsContext.newPage();
    await noJs.goto(cfg.base + '/f/' + slug + '?lang=zh', { waitUntil: 'load' });
    check('no-JS: all step panels and the fallback submit are visible',
      await noJs.locator('.pf-step-panel[data-step-index="0"]').isVisible()
        && await noJs.locator('.pf-step-panel[data-step-index="1"]').isVisible()
        && await noJs.locator('.pf-actions-fallback').isVisible());
    check('no-JS: step bar, step buttons, review panel and print hidden',
      await noJs.locator('.pf-steps-nav').isHidden()
        && await noJs.locator('.pf-step-actions').first().isHidden()
        && await noJs.locator('.pf-step-review').isHidden()
        && await noJs.locator('.pf-print').first().isHidden());
    await noJs.fill('#f_name', '无脚本');
    await noJs.fill('#f_email', 'nojs@example.com');
    await noJs.check('input[name="f_session"][value="下午场"]');
    await noJs.check('input[name="f_interests"][value="讲座"]');
    await noJs.check('#f_consent');
    await noJs.waitForTimeout(1800);
    await Promise.all([
      noJs.waitForURL(new RegExp('/f/' + slug + '/done\\?ref='), { timeout: 15000 }),
      noJs.click('.pf-actions-fallback button[type="submit"]')
    ]);
    check('no-JS: fallback submit completes and confirmation shows the step bar',
      (await text(noJs, 'h1')) === '提交成功'
        && (await noJs.locator('.pf-steps-done .pf-step').count()) === 4
        && (await noJs.locator('.pf-steps-done .pf-step.is-current .pf-step-label').textContent()) === '确认');
    await shot(noJs, 'wizard-08-nojs-done');
    await noJsContext.close();
    tracker.step('no-JS fallback verified');

    tracker.result.checks = checks;
    tracker.result.artifact = { formId, slug, reference };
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
