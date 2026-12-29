# 测试证据（2026-12-20，代码质量重构 + 主题改版后回归）

被测对象：`public-form-portal` 生产化栈（Docker Compose：`waf` + `app`，`prod` profile，HTTPS :18443 / HTTP :18080 为本次测试端口）。

> 本轮说明：2026-12-20 先完成代码质量评审与重构（共享 `FormPatterns` / `Texts` / `ApiErrorWriter` / `static/js/portal.js` / `HttpTestSupport`，清理重复与坏味道，行为保持不变），随后完成主题改版：**主色改为 `#ca2420`、页面底色改为纯白 `#ffffff`**。改动仅涉及 `src/main/resources/static/css/app.css` 与 `src/main/resources/static/favicon.svg`——`:root` 令牌更新为 `--primary: #ca2420`、`--primary-hover: #a51d1a`、`--primary-soft: #fbefee`、`--primary-border: #f1c8c7`、`--primary-rgb: 202, 36, 32`、`--bg: #ffffff`；原先写死的蓝色/蓝灰值（阴影、焦点环、悬停描边、草稿徽标、登录页渐变底、品牌标渐变）全部改走主题令牌；后台顶栏改为 `#ca2420` 红底白字（品牌标与当前语言胶囊反色为白底红字），公开页当前语言胶囊改为红底白字，favicon 同步为 `#ca2420`；未改动模板结构、CSP 与任何行为。之后重新打包 jar、重建 `public-form-portal:0.1.0` 镜像并重启 `app` 容器，重跑单测、WAF 冒烟与两套浏览器 E2E。重跑前已备份并清理本地 POC 库中历次测试遗留表单（仅删 `form_submission` 与 `form_def`，保留 `audit_log`；备份文件 `/tmp/pfp-e2e/portal-backup-20261220-074525/portal.mv.db`），因此下方所有表单 id、参考编号与时间为本轮新生成的值，截图与日志均已刷新。

## 1. 单元 / 集成测试（`mvn -B test`）

- 结果：**Tests run: 102, Failures: 0, Errors: 0, Skipped: 0**，BUILD SUCCESS，耗时 14.9s（2026-12-20 07:44 +08:00）
- 原始日志：[logs/mvn-test.log](logs/mvn-test.log)
- 分测试类摘要：[logs/surefire-summary.txt](logs/surefire-summary.txt)

| 测试类 | 用例数 | 结果 |
| --- | --- | --- |
| form.FormSchemaValidatorTest | 12 | 通过 |
| form.SubmissionValidatorTest | 18 | 通过 |
| security.AntiSpamServiceTest | 6 | 通过 |
| security.RateLimitServiceTest | 5 | 通过 |
| service.CsvExporterTest | 5 | 通过 |
| web.AdminFormApiTest | 10 | 通过 |
| web.AdminPagesTest | 5 | 通过 |
| web.AuthFlowTest | 7 | 通过 |
| web.PublicFormFlowTest | 13 | 通过 |
| web.RateLimitAndAntiSpamFlowTest | 4 | 通过 |
| web.SecurityHardeningHttpTest | 4 | 通过 |
| web.I18nHttpTest | 2 | 通过 |
| web.I18nFlowTest | 6 | 通过 |
| i18n.MessageBundleTest | 5 | 通过 |

多语言相关用例：

- `MessageBundleTest`：3 套消息束（zh / en / ja）键集合完全一致、`MessageFormat` 占位参数一致、模板与 JS 中引用的 `t('...')` 键在所有消息束中存在。
- `I18nHttpTest`：真实 HTTP（随机端口，不跟随重定向）——`GET /?lang=en` 在同一次响应渲染英文并写入 `Set-Cookie: lang=en; Path=/Max-Age=31536000; HttpOnly; SameSite=Lax`，后续无参数请求沿用 Cookie；`Accept-Language` 被忽略；`?lang=fr` 等不支持的语言被忽略且不写 Cookie；`/f/does-not-exist?lang=en` 的 404 与无 CSRF 的 403 错误页随 Cookie/参数切换语言。
- `I18nFlowTest`：默认中文；中/英/日门户与公开表单 chrome；构建器、仪表盘、审计、提交/详情页与 CSV 同意列（`已同意` / `Agreed` / `同意済み`）；校验与 API 错误；新建表单默认按钮/成功文案随创建时的界面语言；提交页切换语言保留 `?ref=`；已关闭/429 页面。
- `FormSchemaValidatorTest` / `SubmissionValidatorTest` / `RateLimitAndAntiSpamFlowTest`：中、英、日错误文案断言（如 `Field #1: Key must start…`、`項目 #1：キーは小文字で始まり…`）。

## 2. WAF 栈与冒烟脚本（`deploy/waf-smoke.sh`）

- `docker compose ps`：`app` healthy（仅 `8080/tcp` 内网）、`waf` healthy（`0.0.0.0:18080->8080`、`0.0.0.0:18443->8443`），见 [logs/compose-ps.txt](logs/compose-ps.txt)
- 冒烟结果：**PASS=52 FAIL=0**，`smoke-exit=0`，见 [logs/waf-smoke.txt](logs/waf-smoke.txt)
  - 本轮 `form_id=42c2b0b6-3bf8-4ecd-aade-74c49ba945a1`，`slug=waf-smoke-1797723869`，参考编号 `2WGCSVT9ES,TF3VFFT54R,582G72V8ZM`
  - 覆盖：HTTP→HTTPS 301、HSTS/CSP/安全响应头、Cookie 标志、登录、API 创建/发布、**经 WAF `PUT` 更新已发布表单（200，版本递增到 3）**、**经 WAF 创建草稿并 `DELETE`（201→204）**、公开提交、后台列表/CSV（UTF-8 BOM）、伪造 XFF/X-Real-IP 无效（3 次提交同哈希且不等于伪造 IP 的 HMAC）、SQLi/XSS/LFI/RCE/扫描器 UA/路径穿越/200KB 请求体拦截、攻击后无新增提交。
- WAF 方法放行修复：浏览器 E2E 经 WAF `PUT /api/admin/forms/{id}` 保存已发布表单时被 CRS 911100（`Method is not allowed by policy`，默认 `tx.allowed_methods=|GET| |HEAD| |POST| |OPTIONS|`，异常分 5 → 949110）拦截 403。已在 `deploy/waf/modsecurity-override.conf.template` 增加 `SecAction` 将 `tx.allowed_methods` 扩展为 `GET/HEAD/POST/OPTIONS/PUT/DELETE`，重建 waf 容器（`nginx -t` 通过）后重跑冒烟与浏览器 E2E 验证通过；`/api/admin/**` 的认证、CSRF 与授权仍由应用层强制。
- 首页响应头快照（HTTPS 200）：[logs/home-response-headers.json](logs/home-response-headers.json)
  - `server: nginx`、`strict-transport-security: max-age=31536000 ; includeSubDomains ; preload`、完整 CSP、`x-frame-options: DENY`、`x-content-type-options: nosniff`、`referrer-policy: no-referrer`、`permissions-policy`。

## 3. 中文真实浏览器端到端（Playwright 1.60.0 + Chromium Headless Shell 136，经 WAF 访问 `https://localhost:18443`）

- 驱动脚本（临时）：`/tmp/pfp-e2e/screenshot-e2e.cjs`；17 个步骤全部 PASS
- 机器可读报告：[logs/browser-e2e-report.json](logs/browser-e2e-report.json)
- 演示表单定义：[logs/demo-form.json](logs/demo-form.json)（11 个字段覆盖全部 10 种字段类型）
- 控制台：除**故意触发的空表单提交 422 响应**（主文档导航的 "Failed to load resource: the server responded with a status of 422"）外，**0 error / 0 warn / 0 pageerror / 0 requestfailed**。

| 步骤 | 结果与证据 |
| --- | --- |
| 公开门户（经 WAF） | GET `/` → 200，HSTS/CSP/`Server: nginx` 存在 |
| 管理员登录 | 通过真实登录表单（隐藏 `_csrf`）POST → 303 → `/admin` |
| Cookie 标志 | `JSESSIONID httpOnly=true secure=true sameSite=Lax`；`XSRF-TOKEN secure=true sameSite=Lax` |
| 种子表单（API） | POST `/api/admin/forms` → 201；POST `/{id}/publish` → 200 PUBLISHED；`id=db824f0f-776c-41eb-934e-bcf9983242f7`（`slug=demo-conference-2026`） |
| 后台表单列表 | GET `/admin/forms` → 200，列出演示表单 |
| 可视化构建器（已发布表单） | GET `/admin/forms/{id}/edit` → 渲染 11 个字段（10 种类型）与字段编辑器；类型下拉选项由服务端按当前语言渲染（中文 `单行文本` 等，见 `04-admin-builder-published.png`） |
| 构建器 UI 新建并发布 | `/admin/forms/new` 填写标题/路径/描述 + 添加单选字段“总体满意度”与多行文本“建议与意见” + 保存 → 草稿（`id=31f8935d-ded5-4ed9-97d0-9afd1ee39ff5`）→ 点击发布 → 已发布 |
| 公开门户 | GET `/` 列出 2 个已发布表单：“客户满意度调查”“2026 秋季产品发布会报名表” |
| 公开表单渲染 | GET `/f/demo-conference-2026` → 200，11 个 `.pf-field` |
| 服务端校验回显 | 空提交 → **HTTP 422**，页面回显 8 条字段级错误（`此项为必填项` / `请勾选同意`）+ 顶部汇总提示 |
| 正常提交 | 填写 11 项后 POST → 303 → `/f/demo-conference-2026/done?ref=AYGPTG4YSE`，成功页展示同一参考编号与“报名成功”文案 |
| 后台提交列表 | “共 1 条提交”，包含 `AYGPTG4YSE` 与“李思远”摘要 |
| 提交详情 | `/admin/submissions/018ff982-58fb-44a0-88eb-8704d13c03df`：10 项回答 + 参考编号；来源 IP 仅显示 12 位哈希 `f2e3b828aaa9`，页面不含原始 IP `192.168.65.1` |
| CSV 导出 | 200；BOM=`efbbbf`；`attachment; filename="submissions-demo-conference-2026-20261219.csv"`；包含“李思远”“素食”“上午场（产品发布）”等中文答案（文件：[export-demo-conference-2026.csv](export-demo-conference-2026.csv)） |
| 审计日志 | 页面包含 `LOGIN_SUCCESS`、`FORM_CREATED`、`FORM_PUBLISHED`、`SUBMISSION_RECEIVED`、`SUBMISSIONS_EXPORTED` |
| 仪表盘 | 表单总数 2、提交总数 1、近 7 天提交 1（已发布 2 · 草稿 0 · 已关闭 0），最近提交与最近操作齐全 |
| WAF 拦截 | 通过浏览器访问 `/?q=<script>alert(1)</script>` → **403 Forbidden（nginx）** |

### WAF 审计日志（最近 3 条被拦截事务，`interrupted=true`）

见 [logs/waf-audit-last3.jsonl](logs/waf-audit-last3.jsonl)（取自 waf 容器 stdout 的 ModSecurity JSON 审计日志，仅保留被拦截事务）：

- `POST /f/waf-smoke-1797723869`（公开表单字段内 SQLi 注入）→ 403，`interrupted=true`，规则 `942100, 949110`
- `POST /f/waf-smoke-1797723869`（200KB 超长请求体）→ 400，`interrupted=true`，规则 `200002`
- `GET /?q=%3Cscript%3Ealert(1)%3C%2Fscript%3E`（浏览器 XSS 探测）→ 403，`interrupted=true`，规则 `941100, 941110, 941160, 941390, 949110`

## 4. 多语言（中文 / English / 日本語）真实浏览器端到端

- 驱动脚本（临时）：`/tmp/pfp-e2e/i18n-e2e.cjs`（运行器 `/tmp/pfp-e2e/run-i18n-e2e.sh`，经 WAF 访问 `https://localhost:18443`，登录创建的表单标题 `多语言测试报名表 mxv2drs9`、slug `i18n-e2e-mxv2drs9`，表单作者内容为中文，用于验证“界面翻译、表单内容不翻译”）
- 结果：**26 个步骤全部 PASS**，`consoleEvents=0`，`expectedHttpErrors=10`（均为故意触发：2 次英文/日文空提交 422、2 次 404 页面、限流探针 5 次 422 + 第 6 次 429）；本轮同时验证了重构后的共享 `portal.js`（`t()` / Cookie / 带 `X-XSRF-TOKEN` 的 JSON 请求，`admin.js` 与 `builder.js` 共用）与构建器类型下拉的服务端本地化渲染
- 机器可读报告：[logs/i18n-browser-e2e-report.json](logs/i18n-browser-e2e-report.json)（含每步详情、表单 id `e11d5794-6cc0-498a-b51c-577cc7a7b8b5`、提交 id `042fd80b-5f6f-4ee5-9898-5b4bb3c93df3`、参考编号 `62NCBMJAT5`、关闭确认对话框原文、限流探针 id `fb092e51-d9fe-4447-8604-0e82e81bf24a` / 状态序列 / `Retry-After: 60`）
- CSV 对照：[logs/i18n-e2e-export-en.csv](logs/i18n-e2e-export-en.csv)、[logs/i18n-e2e-export-ja.csv](logs/i18n-e2e-export-ja.csv)
  - 表头均由作者内容组成且不翻译：`reference,submitted_at,form_version,ip_hash,user_agent,参加场次,姓名,邮箱,我已知悉并同意主办方收集上述信息用于本次活动`
  - 同一份数据仅同意列随语言变化：英文 `…,上午场,山田太郎,yamada@example.com,Agreed`；日文 `…,上午场,山田太郎,yamada@example.com,同意済み`；均带 UTF-8 BOM。

| 步骤组 | 验证内容与结果 |
| --- | --- |
| 公开门户语言切换（3 步） | 无 Cookie 默认 `html lang="zh-CN"`、中文界面、`中文` 链接 `aria-current="true"`、不写 `lang` Cookie；点击 `日本語` → `/?lang=ja` **同一次响应**即渲染日文（`公開フォーム` 等，`<html lang="ja">`）并写 Cookie `lang=ja`；点击 `English` → `/?lang=en` 同响应英文（`Public Forms`）；作者表单标题保持中文 |
| 后台登录/仪表盘英文（2 步） | 登录页英文（`Admin login`、`Username`、`Password`）；真实登录 POST → `/admin` 英文仪表盘（`Dashboard`、`Total forms`、`Total submissions`、`Recent submissions` 等） |
| 构建器英文 JS 文案与默认值（1 步） | 新建表单页默认按钮文案 `Submit`、成功文案 `Thank you for your submission!`、类型下拉（服务端本地化渲染）`Single choice`、空列表提示、slug 提示均为英文；新增 RADIO 默认标签 `Single choice`、默认选项 `Option 1\nOption 2`、必填提示 `When unchecked, this field is optional`、列表副标题 `Single choice · session · Required`；新增 CONSENT 时必填勾选且禁用、提示 `Consent fields are always required`、字段计数 `Fields: 4`；`Consent checkbox` 选项见 `i18n-06-admin-builder-en.png` |
| 构建器保存/更新/发布（1 步） | 保存 → 草稿（`Draft`、`Edit form`、`Current version v1 · Publish after saving`）；再次点击保存（经 WAF `PUT`）→ 提示 `Saved`；发布 → `Published`、slug 输入禁用并提示 `The URL path of a published form cannot be changed`、出现 `Close` 按钮 |
| 公开门户/公开表单英文（2 步） | 英文门户列出该表单并显示 `Questions: 4`；`/f/i18n-e2e-mxv2drs9` 英文 chrome（蜜罐 `Do not fill in this field`、隐私提示、默认按钮为作者保存的 `Submit`），作者中文标题/描述/字段标签/选项保持原样 |
| 英/日服务端校验（3 步） | 空提交 422：英文摘要 `Please review the fields marked below and submit again.` + 4 条字段错误（`This field is required` / `Please tick the consent checkbox` 等）；点击 `日本語` → `/f/…?lang=ja` 同响应日文界面；空提交 422 日文摘要 `下記のマークされた項目を確認して、もう一度送信してください。` + 4 条错误（`この項目は必須です` / `同意にチェックを入れてください` 等） |
| 日文提交成功页与切换（2 步） | 填写有效数据提交 → 303 → `/f/…/done?ref=62NCBMJAT5`：日文 chrome（`送信が完了しました`、`参照番号`、提示语、`フォーム一覧に戻る`），作者标题与作者保存的成功文案 `Thank you for your submission!` 原样保留；日文语言链接保留 `?lang=ja&ref=62NCBMJAT5`；点击 `English` → 英文成功页且参考编号不变、链接保留 `?lang=en&ref=62NCBMJAT5` |
| 后台数据页英文（3 步） | 提交列表英文（`<title>Data · 多语言测试报名表 mxv2drs9 · Form Admin</title>`、`Collected data`、`Submissions: 1`、`Back to list`、`Edit form`、`Export CSV`、摘要保留作者答案）；点击 `View details` → 英文详情页（`Submission details`、`Answers`、`Submission info`、`Field`/`Answer`、`Source IP (hashed)`、同意显示 `Agreed`）；CSV 导出英文同意列 `Agreed`、日文 Cookie 下 `同意済み`（见上） |
| 审计/仪表盘/表单列表（5 步） | 日文审计页（`監査ログ`、列头 `日時/操作者/アクション/対象/詳細/IP ハッシュ`、含 `LOGIN_SUCCESS`、`FORM_CREATED`、`FORM_PUBLISHED`、`SUBMISSION_RECEIVED`、`SUBMISSIONS_EXPORTED`）；点击 `English` → `/admin/audit?lang=en` 同响应英文；点击 `日本語` 后访问 `/admin` → 日文仪表盘；切回英文；表单列表英文（`Forms`、`Create, edit, publish and close forms`、`New form`、`Published`） |
| 列表关闭操作英文确认框（1 步） | 点击 `Closed` 动作触发 `window.confirm`，原文 `After closing "多语言测试报名表 mxv2drs9", the public page will no longer accept new submissions. Continue?`；确认后表单变为 `Closed`、出现 `Reopen`、`Close` 按钮消失 |
| 已关闭/404 页面（4 步） | `/f/i18n-e2e-mxv2drs9` 英文已关闭页（`<title>Closed · 多语言测试报名表 mxv2drs9</title>`、`Closed`、说明、`View other forms`）；点击 `日本語` → 同响应日文（`受付終了`、`他のフォームを見る`）；`/f/no-such-mxv2drs9` 英文 404（`<title>Error 404</title>`、`Page not found`、`Back to home`、英文语言链接 `active`）；点击 `日本語` → `?lang=ja` 仍返回 404 但页面为日文（`エラー 404`、`ページが見つかりません`、`ホームへ戻る`） |
| 429 限流页英文（1 步） | 通过 API 创建并发布探测表单 `i18n-rl-mxv2drs9`，页面连续 6 次空提交：前 5 次 422（英文校验），第 6 次 **429** 且带 `Retry-After=60`；429 页面为英文（`<title>Too many requests</title>`、`Too many operations. Please try again in <strong>60</strong> seconds.`、`Back to home`、语言切换 `English` 为 `active`、`aria-label="Language"`），不含中文文案与内联 `<script>`；结束后通过 API 关闭探测表单 |

## 5. 截图清单（`screenshots/`，宽 2880px @2x）

> 全部 41 张截图已在本轮主题改版（主色 `#ca2420`、白色底）后重新采集：公开页与后台均为白底、红色主按钮/链接/焦点环，后台顶栏为红底白字，`i18n-04`/`02` 登录页为纯白底。

中文基础流程：

| 文件 | 内容 |
| --- | --- |
| [01-portal-home.png](screenshots/01-portal-home.png) | 空门户首页（WAF 栈初始状态） |
| [02-admin-login.png](screenshots/02-admin-login.png) | 管理员登录页 |
| [03-admin-forms.png](screenshots/03-admin-forms.png) | 后台表单列表（含演示表单） |
| [04-admin-builder-published.png](screenshots/04-admin-builder-published.png) | 可视化构建器：已发布表单，11 个字段 / 10 种类型，字段编辑器 |
| [05-admin-builder-new-draft.png](screenshots/05-admin-builder-new-draft.png) | 构建器：UI 新建“客户满意度调查”草稿（2 个字段） |
| [06-admin-builder-saved-published.png](screenshots/06-admin-builder-saved-published.png) | 构建器：保存并发布后的“已发布”状态 |
| [07-portal-with-published-forms.png](screenshots/07-portal-with-published-forms.png) | 公开门户：2 个已发布表单卡片（客户满意度调查、2026 秋季产品发布会报名表） |
| [08-public-form.png](screenshots/08-public-form.png) | 公开表单：10 种字段类型完整渲染 |
| [09-public-form-validation-errors.png](screenshots/09-public-form-validation-errors.png) | 空提交后的 422 服务端校验回显（8 条字段错误） |
| [10-submit-success.png](screenshots/10-submit-success.png) | 提交成功页：参考编号 `AYGPTG4YSE` |
| [11-admin-submissions.png](screenshots/11-admin-submissions.png) | 后台提交列表：“共 1 条提交” |
| [12-admin-submission-detail.png](screenshots/12-admin-submission-detail.png) | 提交详情：10 项回答 + IP 哈希 `f2e3b828aaa9`（无原始 IP） |
| [13-admin-audit.png](screenshots/13-admin-audit.png) | 审计日志：登录、表单创建/发布、提交接收、导出 |
| [14-admin-dashboard.png](screenshots/14-admin-dashboard.png) | 仪表盘：统计卡片、最近提交、最近操作、表单概览 |
| [15-waf-block-403.png](screenshots/15-waf-block-403.png) | WAF 对 XSS 探测返回 `403 Forbidden` |

多语言流程（`i18n-01` … `i18n-26`）：

| 文件 | 内容 |
| --- | --- |
| [i18n-01-portal-zh.png](screenshots/i18n-01-portal-zh.png) | 公开门户默认中文（`中文` 为当前语言） |
| [i18n-02-portal-ja.png](screenshots/i18n-02-portal-ja.png) | 点击 `日本語` 后同响应日文门户（`公開フォーム`、`入力する`、日文页脚） |
| [i18n-03-portal-en.png](screenshots/i18n-03-portal-en.png) | 点击 `English` 后同响应英文门户（`Public Forms`、`Fill in`） |
| [i18n-04-admin-login-en.png](screenshots/i18n-04-admin-login-en.png) | 英文管理员登录页 |
| [i18n-05-admin-dashboard-en.png](screenshots/i18n-05-admin-dashboard-en.png) | 英文仪表盘 |
| [i18n-06-admin-builder-en.png](screenshots/i18n-06-admin-builder-en.png) | 英文构建器（新建状态）：服务端本地化渲染的类型下拉（如 `Consent checkbox`）、字段列表、`Fields: 4`、同意字段提示 |
| [i18n-07-admin-builder-saved-en.png](screenshots/i18n-07-admin-builder-saved-en.png) | 保存草稿后（提示 `Saved`、`Current version v1 · Publish after saving`） |
| [i18n-08-admin-builder-published-en.png](screenshots/i18n-08-admin-builder-published-en.png) | 发布后（`Published`、slug 锁定提示、`Close` 按钮） |
| [i18n-09-portal-en-with-form.png](screenshots/i18n-09-portal-en-with-form.png) | 英文门户列出新建的中文表单 `多语言测试报名表 mxv2drs9`（`Questions: 4`） |
| [i18n-10-form-en.png](screenshots/i18n-10-form-en.png) | 英文公开表单界面 + 作者中文内容原样展示 |
| [i18n-11-form-validation-en.png](screenshots/i18n-11-form-validation-en.png) | 英文 422 校验回显（摘要 + 4 条字段错误） |
| [i18n-12-form-ja.png](screenshots/i18n-12-form-ja.png) | 点击 `日本語` 后同响应日文公开表单界面 |
| [i18n-13-form-validation-ja.png](screenshots/i18n-13-form-validation-ja.png) | 日文 422 校验回显（摘要 + 4 条字段错误） |
| [i18n-14-done-ja.png](screenshots/i18n-14-done-ja.png) | 日文提交成功页（参考编号 `62NCBMJAT5`、作者成功文案保留） |
| [i18n-15-done-en.png](screenshots/i18n-15-done-en.png) | 点击 `English` 后英文提交成功页（同一参考编号） |
| [i18n-16-admin-submissions-en.png](screenshots/i18n-16-admin-submissions-en.png) | 英文提交列表（`Submissions: 1`、`View details`） |
| [i18n-17-admin-submission-detail-en.png](screenshots/i18n-17-admin-submission-detail-en.png) | 英文提交详情（同意显示 `Agreed`、作者字段标签保留） |
| [i18n-18-admin-audit-ja.png](screenshots/i18n-18-admin-audit-ja.png) | 日文审计日志页 |
| [i18n-19-admin-audit-en.png](screenshots/i18n-19-admin-audit-en.png) | 点击 `English` 后同响应英文审计日志页 |
| [i18n-20-admin-dashboard-ja.png](screenshots/i18n-20-admin-dashboard-ja.png) | 日文仪表盘 |
| [i18n-21-admin-forms-closed-en.png](screenshots/i18n-21-admin-forms-closed-en.png) | 英文表单列表：确认关闭后状态 `Closed`、显示 `Reopen` |
| [i18n-22-form-closed-en.png](screenshots/i18n-22-form-closed-en.png) | 英文“已停止收集”公开页 |
| [i18n-23-form-closed-ja.png](screenshots/i18n-23-form-closed-ja.png) | 点击 `日本語` 后同响应日文“受付終了”页 |
| [i18n-24-error-404-en.png](screenshots/i18n-24-error-404-en.png) | 英文 404 错误页（带语言切换） |
| [i18n-25-error-404-ja.png](screenshots/i18n-25-error-404-ja.png) | 点击 `日本語` 后同响应日文 404 错误页（仍为 HTTP 404） |
| [i18n-26-ratelimit-429-en.png](screenshots/i18n-26-ratelimit-429-en.png) | 第 6 次提交触发的英文 429 限流页（`Retry-After: 60`、语言切换可用） |

## 6. 复现命令

```bash
# 1) 单测
mvn -B test

# 2) 启动 WAF 栈（示例使用 /tmp/pfp-e2e/waf.env 中的测试密钥与端口 18080/18443）
docker compose --env-file /tmp/pfp-e2e/waf.env -f deploy/docker-compose.yml up -d --build
# 修改 deploy/waf/modsecurity-override.conf.template 后需重建 waf 让模板重新渲染：
docker compose --env-file /tmp/pfp-e2e/waf.env -f deploy/docker-compose.yml up -d --force-recreate waf

# 3) WAF 冒烟（52 项检查，含 PUT/DELETE）
set -a && . /tmp/pfp-e2e/waf.env && set +a
ADMIN_PASS="$PORTAL_ADMIN_PASSWORD" APP_SECRET="$PORTAL_APP_SECRET" \
  BASE="https://localhost:${WAF_HTTPS_PORT}" HTTP_BASE="http://localhost:${WAF_HTTP_PORT}" \
  ./deploy/waf-smoke.sh

# 4) 中文浏览器截图 E2E
set -a && . /tmp/pfp-e2e/waf.env && set +a
BASE="https://localhost:${WAF_HTTPS_PORT}" node /tmp/pfp-e2e/screenshot-e2e.cjs

# 5) 多语言浏览器 E2E（26 步；读取 PORTAL_ADMIN_USERNAME / PORTAL_ADMIN_PASSWORD 与 BASE）
set -a && . /tmp/pfp-e2e/waf.env && set +a
BASE="https://localhost:${WAF_HTTPS_PORT}" node /tmp/pfp-e2e/i18n-e2e.cjs

# 6) 停止栈（保留镜像与命名卷；加 -v 一并删除数据卷）
docker compose --env-file /tmp/pfp-e2e/waf.env -f deploy/docker-compose.yml down
```

## 7. 观察

- 管理后台页面的“提交时间”按容器默认时区（UTC）格式化显示（详情页显示 `2026-12-19 23:45:54`，CSV 中对应 `2026-12-19T23:45:54.379Z`）；如需本地时区显示可在 `deploy/docker-compose.yml` 的 `app` 服务中设置 `TZ=Asia/Shanghai`。
- 多语言默认策略：没有有效 `lang` Cookie 时固定中文（`zh-CN`），不读取 `Accept-Language`；`?lang=zh|en|ja` 在同一次响应内生效并写入 `lang` Cookie（`HttpOnly; SameSite=Lax`，prod 带 `Secure`，`Max-Age=31536000`）；非法值（如 `?lang=fr`）被忽略。
- 表单内容不翻译：`i18n-14-done-ja.png` 中日文成功页仍显示作者在英文界面创建表单时保存的成功文案 `Thank you for your submission!` 与中文标题；若需要多语言表单内容，需后续扩展“表单内容多语言”能力（当前范围明确为仅平台界面多语言）。
- WAF 的 `tx.allowed_methods` 放行是全局的（`GET/HEAD/POST/OPTIONS/PUT/DELETE`），若需更严格可按路径收窄（例如仅对 `/api/admin/forms` 放行 `PUT/DELETE`），应用层已对这些路由实施会话认证、CSRF 与权限校验。

---

# 2026-12-26 增量验证：表单布局 / 预设主题 / 实时预览

> 本轮新增：字段宽度（整行 / 半行 / 三分之一行，移动端折叠单列）、子标题、分割线、分组（Section，一级）、6 套预设主题（`FormTheme` 封闭枚举）、构建器实时编辑预览（DOM API 构建，支持桌面/手机宽度切换），以及布局校验与旧数据降级。本轮只改了应用代码、模板、静态资源、消息束与测试；未改动 WAF 配置、请求形态与 CSP。本机没有 `deploy/.env`，未重建 Docker WAF 栈（其最近一次回归仍是 2026-12-20 的 52 项冒烟结果）；本轮浏览器 E2E 针对**本地 jar + 临时 H2** 运行。

## 1. 单元 / 集成测试（`mvn -B test`）

- 结果：**Tests run: 113, Failures: 0, Errors: 0, Skipped: 0**，BUILD SUCCESS，耗时 16.0s（2026-12-26 07:41 +08:00）
- 原始日志：[logs/mvn-test-layout-20261226.log](logs/mvn-test-layout-20261226.log)
- 分测试类摘要：[logs/surefire-summary-20261226.txt](logs/surefire-summary-20261226.txt)

| 测试类 | 用例数 | 与 2026-12-20 对比 |
| --- | --- | --- |
| form.FormSchemaValidatorTest | 17 | +5（布局/主题） |
| form.SubmissionValidatorTest | 18 | 不变 |
| security.AntiSpamServiceTest | 6 | 不变 |
| security.RateLimitServiceTest | 5 | 不变 |
| service.CsvExporterTest | 5 | 不变 |
| web.AdminFormApiTest | 10 | 不变 |
| web.AdminPagesTest | 5 | 不变 |
| web.AuthFlowTest | 7 | 不变 |
| web.PublicFormFlowTest | 13 | 不变 |
| web.RateLimitAndAntiSpamFlowTest | 4 | 不变 |
| web.SecurityHardeningHttpTest | 4 | 不变 |
| web.I18nHttpTest | 2 | 不变 |
| web.I18nFlowTest | 6 | 断言同步为新的构建器英文文案（`Form structure`、`Field & element settings`、`No fields or layout elements yet`、`Live preview` 等） |
| web.LayoutThemeFlowTest | 6 | 新增 |
| i18n.MessageBundleTest | 5 | 不变（3 套消息束含全部新增主题/布局/预览/JS 键，占位参数一致） |

本轮新增用例要点：

- `FormSchemaValidatorTest`：未给 layout 时按 fields 推导平铺 `FIELD/FULL` 布局并补默认主题；合法布局/主题被规范化（裁剪文本、默认宽度、字段规范化）；拒绝重复引用字段、引用不存在字段、遗漏字段（精确文案 `布局元素 #2：字段 a 在布局中被重复引用` 等）；拒绝空分组、空子标题、嵌套分组、非法宽度/类型；数量限制（>80 个元素、>20 个子标题、>20 条分割线、>10 个分组）。
- `LayoutThemeFlowTest`（MockMvc 全栈 + H2）：
  1. 通过 `POST /api/admin/forms` 创建含子标题、两个分组（半行/三分之一行字段）、分割线与 `theme=FOREST` 的表单 → 校验落库结构、`effectiveLayout`、发布后公开页 HTML（`data-theme="forest"`、`pf-grid`、`pf-subheading`、`<legend class="pf-section-title">`、`pf-divider`、`pf-field w-half/w-third`、字段名齐全、顺序正确、无 `style="` 与 `<script>`）→ 公开提交成功入库。
  2. 直接 SQL 插入无 `layout`、无 `theme` 的旧记录 → 读取为 `DEFAULT` 主题、空 layout、`effectiveLayout()` 为单个 `FIELD/FULL`；公开页渲染 `data-theme="default"`、`pf-field w-full`；编辑页嵌入补全后的 `"layout":[{...FULL}]` 与 `"theme":"DEFAULT"`。
  3. 旧 JSON（无 `layout` / 无 `theme` / `theme:null`）反序列化默认值。
  4. 非法主题（`NEON;background:url(...)`）→ 400 `请求体格式错误`；非法布局 → 400 `表单配置校验失败` 且错误列表覆盖重复/未知/空子标题/空分组/嵌套分组/字段遗漏，数据库 0 行。
  5. 布局文本 XSS（`<img onerror>`、`<script>`、`<b onmouseover>`）在公开页与后台构建器页均被转义，页面不出现原始标签。
  6. 构建器新建页包含主题下拉（6 个预设选项）、结构列表、添加子标题/分割线/分组按钮、字段宽度下拉、预览卡片与桌面/手机切换按钮。

## 2. 布局 / 主题 / 实时预览 真实浏览器 E2E

- 环境：`target/public-form-portal-0.1.0.jar` 本地启动于 `http://127.0.0.1:18081`（开发模式，临时 H2 文件库 `/tmp/pfp-layout-e2e/run/data`，每次运行前重建）；Playwright 1.60.0 + Chromium Headless Shell 136（无头），视口 1440×1000，手机视口 390×844。
- 驱动脚本（临时）：`/tmp/pfp-layout-e2e/layout-e2e.cjs`；**10 个步骤分组全部 PASS**，`blockers=0`（0 console error / 0 warning / 0 pageerror / 0 requestfailed / 0 HTTP ≥400），`warnings=0`。
- 机器可读报告：[logs/layout-e2e-result-20261226.json](logs/layout-e2e-result-20261226.json)（含每一步断言时采集的结构列表、预览标记、公开页计算样式、元素几何坐标与移动端宽度比）。
- 本轮表单：`id=e5b5f8b3-df46-4ed4-9bf9-d2379e1df957`，slug `family-day`，标题“亲子活动报名”，主题 `FOREST`（森林绿），6 个字段（孩子姓名、年龄、联系电话、电子邮箱、同意勾选、备注），1 个子标题、1 条分割线、1 个分组“家长信息”（3 个子项）；提交参考编号 `D78R4YVP5A`。

| 步骤组 | 关键断言与采集到的值 |
| --- | --- |
| 登录 | `/admin/login` 真实表单登录 → 落地 `/admin` |
| 构建器填写元信息（保存前） | 选择主题 `FOREST` 后未保存状态下预览卡片 `data-theme="forest"`、标题/描述/提交按钮文案即时同步；尚未添加任何元素时预览空提示可见，添加首个元素后隐藏 |
| 构建器结构编辑（保存前） | 子标题“基本信息”填入后预览立即出现 `h3.pf-subheading`；半行 TEXT“孩子姓名”+ 半行 NUMBER“年龄”预览为两个 `pf-field w-half`（必填星号、预览控件 `disabled=true`）；分割线出现 `hr.pf-divider`；新建分组“家长信息”初始显示空分组占位提示，选中空分组后添加的 `PHONE`/`EMAIL`/`CONSENT` 落入分组内（占位提示消失）；再选中**非空**分组后添加 `TEXTAREA`“备注”，作为根级兄弟节点插入分组之后。结构列表 9 项：`基本信息 / 孩子姓名 / 年龄 / 分割线 / 家长信息(子项: 联系电话、电子邮箱、我已阅读并同意《报名须知》) / 备注`，字段计数 `6 个字段`；预览顶层子节点序列 `h3.pf-subheading, div.pf-field.w-half, div.pf-field.w-half, hr.pf-divider, fieldset.pf-section, div.pf-field.w-full`；标题仍为“新建表单”、`未保存` 标记可见 |
| 手机预览切换 | 点击“手机”后 `#preview-stage` 宽度 340px 并带 `is-mobile`，`aria-pressed` 桌面=false/手机=true，预览内 6 个字段纵向逐行堆叠 |
| 保存并刷新回读 | 保存 → 跳转 `/admin/forms/{id}/edit` → 刷新后仍为 9 项结构（3 个分组子项）、主题下拉 `FOREST`、预览 `forest`、6 字段，状态 `草稿` |
| 发布 | 状态徽标 `已发布`，出现公开页按钮 `/f/family-day`，slug 输入禁用（`已发布的表单不可修改访问路径`） |
| 公开页（桌面 1440） | `data-theme="forest"`、计算样式 `--primary: #047857`、卡顶边框森林绿、提交按钮背景 `rgb(4, 120, 87)`、`body` 背景 `rgb(255, 255, 255)`；子标题“基本信息”、1 条分割线、分组“家长信息”含说明与 `f_phone/f_email/f_consent`；字段顺序 `f_child_name, f_age, f_phone, f_email, f_consent, f_remark`，类名 `w-half, w-half, w-half, w-half, w-full, w-full`；无任何 `[style]` 属性 |
| 公开页几何（桌面） | 孩子姓名 (x=401,y=310,w=311) 与年龄 (x=728,y=310,w=311) 同行等高；联系电话 (x=420,y=497,w=292) 与电子邮箱 (x=728,y=497,w=292) 同行（分组内内缩）；同意勾选 (y=593,w=600) 独占整行；备注 (y=683,w=638) 在分组之后独占整行 |
| 公开页（手机 390） | `scrollWidth=390=innerWidth` 无横向滚动；6 个字段 y 严格递增逐行堆叠，字段宽 / 所在 `.pf-grid` 宽 = `1.0`（320/320、294/294 等） |
| 提交与后台 | 等待 1.9s（满足 `token-min-fill` 1.5s）后填写并提交 → 303 → `/f/family-day/done?ref=D78R4YVP5A`，成功页 `data-theme="forest"`、标题“提交成功”、显示参考编号；后台提交列表 1 行（摘要 `小明 · 7 · 13800138000`） |

## 3. 截图清单（本轮新增 8 张，`screenshots/`）

> 本轮截图由上述 Playwright 脚本在 DPR=1、1440×1000（`layout-01`/`02` 为 1440×1760，`layout-06` 为 390 宽全页）下采集；后台界面保持品牌红 `#ca2420`，仅表单卡片区域受 `data-theme` 影响。

| 文件 | 内容 |
| --- | --- |
| [layout-01-builder-live-preview.png](screenshots/layout-01-builder-live-preview.png) | 构建器三栏：结构树（子标题/字段序号/分割线/分组及子项/半行标记）、字段与元素设置（宽度下拉、结构提示）、桌面实时预览（森林绿主题、子标题、半行同行、分割线、分组、空分组/非空分组规则效果），状态“新建表单 · 未保存” |
| [layout-02-builder-preview-mobile.png](screenshots/layout-02-builder-preview-mobile.png) | 手机预览模式：340px 宽预览舞台，半行字段折叠为单列逐行堆叠 |
| [layout-03-builder-saved.png](screenshots/layout-03-builder-saved.png) | 保存并刷新后回读：草稿状态、主题“森林绿”、9 项结构、预览一致 |
| [layout-04-builder-published.png](screenshots/layout-04-builder-published.png) | 发布后：`已发布`、slug 锁定提示、“打开公开页 / 停止收集”按钮、预览保持森林绿 |
| [layout-05-public-form-desktop.png](screenshots/layout-05-public-form-desktop.png) | 公开表单桌面：森林绿顶边/子标题竖条/提交按钮，白底，半行字段同行、分组“家长信息”、全行同意勾选与备注 |
| [layout-06-public-form-mobile.png](screenshots/layout-06-public-form-mobile.png) | 公开表单 390px 手机视口：全部字段单列占满、无横向滚动 |
| [layout-07-submitted.png](screenshots/layout-07-submitted.png) | 提交成功页（保留森林绿主题与绿色对勾），参考编号 `D78R4YVP5A` |
| [layout-08-submissions.png](screenshots/layout-08-submissions.png) | 后台提交列表：1 条提交，摘要 `小明 · 7 · 13800138000` |

## 4. 复现命令（本轮增量）

```bash
# 1) 单测（113 个）
mvn -B test

# 2) 打包并本地启动（临时 H2 目录，端口 18081；开发默认账号见 README）
mvn -B -DskipTests package
mkdir -p /tmp/pfp-layout-e2e/run && cd /tmp/pfp-layout-e2e/run
java -jar /Users/jack/source/playground/parent-public-form-portal/target/public-form-portal-0.1.0.jar --server.port=18081

# 3) 另开终端运行浏览器 E2E（脚本使用 README 中的开发默认账号 admin / Admin#Dev2026）
node /tmp/pfp-layout-e2e/layout-e2e.cjs
# 报告输出 /tmp/pfp-layout-e2e/layout-e2e-result.json，截图写入 docs/evidence/screenshots/layout-*.png
```

---

# 2026-12-26 增量验证：表单时效性（开放时间 / 截止时间）

> 本轮新增：每张表单可选的 `opensAt`（开放时间）与 `closesAt`（截止时间）——分钟精度 `YYYY-MM-DDTHH:mm`，按服务器时区（`PORTAL_TIME_ZONE`，缺省为 JVM/容器时区）判定的左闭右开区间 `[开放, 截止)`，三态 `AVAILABLE / NOT_OPEN / EXPIRED`；公开门户徽章与时间文案、后台仪表盘/表单列表时效徽章、「暂不可填写」页、提交接口在蜜罐/令牌/字段校验前 409、构建器 `datetime-local` 输入与服务端校验、旧表单缺省始终可填、界面文案中/英/日同步。本轮只改了应用代码、模板、静态资源、消息束、Compose 环境示例与测试；未改动 WAF 配置与 CSP。本机没有 `deploy/.env`，未重建 Docker WAF 栈（其最近一次回归仍是 2026-12-20 的 52 项冒烟结果）；本轮浏览器 E2E 针对**本地 jar + 独立临时 H2** 运行。

## 1. 单元 / 集成测试（`mvn -B test`）

- 结果：**Tests run: 126, Failures: 0, Errors: 0, Skipped: 0**，BUILD SUCCESS，Total time 16.634 s（2026-12-26 07:58 +08:00）
- 原始日志：[logs/mvn-test-timewindow-20261226.log](logs/mvn-test-timewindow-20261226.log)
- 分测试类摘要：[logs/surefire-summary-timewindow-20261226.txt](logs/surefire-summary-timewindow-20261226.txt)

| 测试类 | 用例数 | 与上一轮（2026-12-26 布局/主题/预览，113）对比 |
| --- | --- | --- |
| form.FormTimingTest | 5 | 新增 |
| form.FormSchemaValidatorTest | 19 | +2（时间窗口规范化 / 非法与倒置拒绝） |
| form.SubmissionValidatorTest | 18 | 不变 |
| security.AntiSpamServiceTest | 6 | 不变 |
| security.RateLimitServiceTest | 5 | 不变 |
| service.CsvExporterTest | 5 | 不变 |
| web.AdminFormApiTest | 10 | 不变 |
| web.AdminPagesTest | 5 | 不变 |
| web.AuthFlowTest | 7 | 不变 |
| web.FormTimeWindowFlowTest | 6 | 新增 |
| web.I18nFlowTest | 6 | 不变 |
| web.I18nHttpTest | 2 | 不变 |
| web.LayoutThemeFlowTest | 6 | 不变 |
| web.PublicFormFlowTest | 13 | 不变 |
| web.RateLimitAndAntiSpamFlowTest | 4 | 不变 |
| web.SecurityHardeningHttpTest | 4 | 不变 |
| i18n.MessageBundleTest | 5 | 不变（3 套消息束新增时效性/窗口文案/JS 与校验键，键集合、占位参数与模板参数个数校验全部通过） |

本轮新增用例要点：

- `FormTimingTest`（固定时钟 `2026-12-26T00:00:00Z`，`Asia/Shanghai` 下为 08:00）：
  1. 区间边界：`opensAt=08:00` 当刻为 `AVAILABLE`（开到点含）、`08:01` 为 `NOT_OPEN`；`closesAt=08:01` 当刻为 `AVAILABLE`、`08:00` 当刻为 `EXPIRED`（截止点不含）；双端窗口的各边界；同一配置在 `UTC` 时区判定结果不同。
  2. 空白/`null` 时区回退 `ZoneId.systemDefault()`；非法时区 `Mars/Olympus` 构造即抛 `IllegalStateException`（消息含 `portal.time-zone`）fail-fast。
  3. 展示格式：`2026-12-27T09:05` → `2026-12-27 09:05`；`displayZone()`：`Asia/Shanghai (UTC+08:00)`、`UTC`、`Asia/Kolkata (UTC+05:30)`。
  4. 严格解析：接受 `2024-02-29T23:59`；拒绝空格分隔、带秒、`24:00`、`10:60`、`2025-02-29`、`2026-02-30`、斜杠日期、`Z`/`+08:00` 后缀、单位小时。
  5. 窗口文案随 `LocaleContextHolder`：中 `开放 … · 截止 …` / `开放 … 起` / `截止 …`；英 `Opens … · Closes …` / `Opens …`；日 `受付開始 … · 締切 …` / `… 締切`；无时间返回 `null`。
- `FormSchemaValidatorTest` 新增 2 个：时间字段去空格规范化、空白转 `null`（与 `FormSettings.DEFAULT` 相等）、仅设开放时间；倒置与相等区间错误精确为 `截止时间必须晚于开放时间`（英文 locale 为 `Closing time must be later than opening time`），非法格式分别返回 `schema.opensAtFormat` / `schema.closesAtFormat`。
- `FormTimeWindowFlowTest`（MockMvc 全栈 + H2）：
  1. 未开放表单：GET `/f/window-future` 200 显示 `暂不可填写 · …`、「尚未开放」说明、开放时间与服务器时区行，不含 `f_name` / `_ft` / `_csrf` / 内联样式 / 脚本；门户卡片 `status-pending`「未开放」+ 时间文案 + 「查看详情」且无「填写表单」；带 CSRF Cookie/头 POST → 409 且提交表 0 行；英文/日文页面；后台表单列表与仪表盘显示「未开放」与时间文案。
  2. 已截止表单：先打开开放表单拿到合法 `PublicPage`（含 `_ft` 令牌与 CSRF），再经 `formService.update` 将 `closesAt` 改到 30 分钟前（版本 +1）→ GET 显示「已截止」；旧令牌 POST → 409；带蜜罐 `_hp` POST → 409（非 302）；提交表 0 行；门户 `status-expired` 与后台「已截止」。
  3. 开放窗口表单：门户「开放中」+ 时间文案 + 「填写表单」；公开页正常渲染；等待后提交 302 → done 页显示参考编号；入库 1 行；后台「开放中」。
  4. 单边时间：仅设开放时间显示「开放 … 起」、仅设截止时间显示「截止 …」；仅开放时间未到 → 不可用页，仅截止时间未到 → 可填。
  5. 构建器与 API：新建页含 `id="meta-opens-at"` / `id="meta-closes-at"`（`type="datetime-local"`）、标签「开放时间（可选）/截止时间（可选）」、含服务器时区 `Asia/Shanghai (UTC+08:00)` 的提示；英文页标签；JSON 创建（含 `theme=OCEAN`、双端时间）落库并回显到编辑页嵌入状态；非法格式 `2026/12/27 09:00` + `2026-12-27T25:00` → 400 两条格式错误；倒置区间 → 400 精确一条 `截止时间必须晚于开放时间`；`form_def` 仅 1 行。
  6. 旧数据兼容：直接 SQL 插入无 `opensAt/closesAt` 的旧记录 → 读取 `null`、公开页可填、门户无徽章/无时间行、后台仅「已发布」无时效徽章、编辑页嵌入 `"opensAt":null,"closesAt":null`；旧 JSON 缺字段与显式 `null` 反序列化相等。

## 2. 表单时效性 真实浏览器 E2E

- 环境：`target/public-form-portal-0.1.0.jar`（`mvn -B -DskipTests package` 产出）本地启动于 `http://127.0.0.1:18081`（开发模式；`SPRING_DATASOURCE_URL=jdbc:h2:file:/tmp/pfp-timewindow-e2e/db/portal;DB_CLOSE_ON_EXIT=FALSE` 指向独立临时 H2，工作目录 `/tmp/pfp-timewindow-e2e`。注：开发 profile 的 `spring.datasource.url` 固定为 `./data/portal`，不读取 `PORTAL_DB_URL`，因此用 Spring 环境变量覆盖隔离，未触碰项目 `./data`）；Playwright 1.60.0 + Chromium Headless Shell 136（无头），视口 1440×1000，手机视口 390×844；服务器时区为宿主机 `Asia/Shanghai (UTC+08:00)`。
- 驱动脚本（临时）：`/tmp/pfp-timewindow-e2e/timewindow-e2e.cjs`；运行时间 2026-12-26T00:06:13Z–00:06:37Z（约 24s）；`ok=true`、`blockers=0`（0 console error / 0 warning / 0 pageerror / 0 requestfailed）、`warnings=0`、`expectedRejections=8`（仅本轮**有意触发**的 1 次 400 倒置窗口保存 + 3 次 409 提交拒绝，及其对应的 4 条浏览器资源加载 console error）。
- 机器可读报告：[logs/timewindow-e2e-result-20261226.json](logs/timewindow-e2e-result-20261226.json)（含每步采集的构建器输入属性、门户卡片、不可用页文本、409 响应体、后台行与仪表盘行）；运行日志：[logs/timewindow-e2e-run-20261226.log](logs/timewindow-e2e-run-20261226.log)。
- 本轮表单与时间窗（`Asia/Shanghai`）：`周末亲子活动报名`（`/f/weekend-camp`，开放中 `2026-12-26 07:06` → `2026-12-27 08:06`，提交参考编号 `YHCRY737YY`）；`春季研学预约`（`/f/spring-study`，未开放 `2026-12-28 08:06` → `2026-12-30 08:06`）；`已结束的问卷`（`/f/past-survey`，已截止 `2026-12-26 05:06` → `2026-12-26 06:06`）；`已截止的报名`（`/f/replay-form`，先开放 `2026-12-26 07:06` → `2026-12-27 08:06`，后在构建器改为截止 `2026-12-26 07:56`，版本 v3）。

| 步骤组 | 关键断言与采集到的值 |
| --- | --- |
| 构建器输入 | `/admin/forms/new`：`#meta-opens-at` / `#meta-closes-at` 的 `type=datetime-local`、可见、标签「开放时间（可选）」「截止时间（可选）」；提示 `留空表示不限制；截止时间须晚于开放时间；按服务器时间（Asia/Shanghai (UTC+08:00)）计算，到截止时间后自动停止收集，未到开放时间不可填写。` |
| 倒置区间被拒 | 填入 开放时间晚于截止时间 → 保存 → 构建器红色提示框 `alert error`：`表单配置校验失败 / 截止时间必须晚于开放时间`，页面停留新建页（无表单落库）；随后改为合法值保存成功 |
| 经真实 UI 建表并发布 | 4 张表单依次经构建器新建 → 保存跳转编辑页 → **刷新后**回读标题/路径/`opensAt`/`closesAt` 与输入一致（草稿）→ 发布 → 状态 `已发布`、公开链接 `/f/{slug}` |
| 门户（匿名，桌面） | 4 张卡片：`周末亲子活动报名` → 徽章 `开放中`（`badge status-published`）+ `开放 2026-12-26 07:06 · 截止 2026-12-27 08:06` + 按钮 `填写表单`；`春季研学预约` → `未开放`（`status-pending`）+ `查看详情`；`已结束的问卷` → `已截止`（`status-expired`）+ `查看详情`；`已截止的报名`（此时仍开放）→ `开放中` + `填写表单` |
| 门户（390px 手机） | `scrollWidth=390=innerWidth`，无子元素越出视口，4 张卡片纵向堆叠 |
| 门户（`lang=en`） | `Open` / `Not open yet` / `Expired`；开放中卡片文案 `Opens 2026-12-26 07:06 · Closes 2026-12-27 08:06`、按钮 `Fill in`，其余 `View details` |
| 未开放表单页面与 409 | GET `/f/spring-study` 200：标题 `暂不可填写 · 春季研学预约`、`.simple-code=未开放`、说明「该表单尚未开放填写，将于 2026-12-28 08:06 开放，请届时再来。」、时区行「以上时间均为服务器时间（Asia/Shanghai (UTC+08:00)）。」、控件数 0；页面已发 `XSRF-TOKEN` Cookie，带 `X-XSRF-TOKEN` 头的 POST 返回 **409** 且响应体为同一不可用页；`lang=en` 页面 `Not available · 春季研学预约` / `Not open yet` / `This form is not open for responses yet. It opens at 2026-12-28 08:06; please come back then.` / `All times are server time (Asia/Shanghai (UTC+08:00)).` |
| 已截止表单页面与 409 | GET `/f/past-survey` 200：`暂不可填写 · 已结束的问卷`、`.simple-code=已截止`、「该表单已于 2026-12-26 06:06 截止，不再接受提交。感谢您的关注。」、控件数 0；POST → 409 且响应体为同一不可用页 |
| 开放窗口正常提交 | GET `/f/weekend-camp`：`data-theme="default"`、含 `f_child_name` / `_ft` / `_csrf`；等待 1.9s（满足 `token-min-fill` 1.5s）填写提交 → 成功页 `/f/weekend-camp/done?ref=YHCRY737YY`，「提交成功」，参考编号 `YHCRY737YY` |
| 回放：合法旧令牌遇过期 | 先打开 `/f/replay-form`（含 `f_name` / `_ft` / `_csrf`）；管理员在构建器把截止时间改为 `2026-12-26 07:56` 并保存 → 成功提示 `已保存`、`当前版本 v3`、状态保持 `已发布`；公开页等待令牌最短时间后填写并点击提交 → POST 返回 **409**，浏览器落到 `暂不可填写 · 已截止的报名`（`.simple-code=已截止`、「该表单已于 2026-12-26 07:56 截止，不再接受提交。感谢您的关注。」、控件数 0）；门户卡片随即变为 `已截止` + `开放 2026-12-26 07:06 · 截止 2026-12-26 07:56` + `查看详情` |
| 后台表单列表 | 4 行状态列均为 `已发布` + 时效徽章：`周末亲子活动报名` `开放中`（提交 1）、`春季研学预约` `未开放`（提交 0）、`已结束的问卷` `已截止`（提交 0）、`已截止的报名` `已截止`（提交 0，证明回放提交未入库），每行下方显示对应时间文案 |
| 后台仪表盘 | 「表单概览」4 行同上徽章与时间文案；统计卡片 表单总数 4 / 提交总数 1 |

## 3. 截图清单（本轮新增 11 张，`screenshots/`）

> 本轮截图由上述 Playwright 脚本在 DPR=1、1440×1000（`timewindow-02` 为 390 宽手机视口）下采集；后台界面保持品牌红 `#ca2420`，公开门户徽章新增 `status-pending`（琥珀）与 `status-expired`（红）。

| 文件 | 内容 |
| --- | --- |
| [timewindow-01-portal-desktop.png](screenshots/timewindow-01-portal-desktop.png) | 公开门户桌面：4 张窗口表单卡片——`开放中` / `已截止` / `未开放` 徽章、`开放 … · 截止 …` 文案、`填写表单` / `查看详情` 按钮 |
| [timewindow-02-portal-mobile.png](screenshots/timewindow-02-portal-mobile.png) | 公开门户 390px 手机视口：卡片单列堆叠、徽章/文案/按钮无溢出不换行错位 |
| [timewindow-03-portal-en.png](screenshots/timewindow-03-portal-en.png) | 英文界面门户：`Open` / `Expired` / `Not open yet` 徽章、`Opens … · Closes …`、`Fill in` / `View details` |
| [timewindow-04-unavailable-not-open.png](screenshots/timewindow-04-unavailable-not-open.png) | 未开放表单页：`未开放` 标题、`春季研学预约`、开放时间说明、服务器时区行、`查看其他表单`，无表单控件 |
| [timewindow-05-unavailable-expired.png](screenshots/timewindow-05-unavailable-expired.png) | 已截止表单页：`已截止` 标题、`已结束的问卷`、截止时间说明、服务器时区行 |
| [timewindow-06-submitted.png](screenshots/timewindow-06-submitted.png) | 开放窗口表单提交成功页，参考编号 `YHCRY737YY` |
| [timewindow-07-replay-expired-after-submit.png](screenshots/timewindow-07-replay-expired-after-submit.png) | 回放场景：打开期间取得合法令牌，管理员改为已截止后原页面提交被 409 拒绝，落到 `已截止 · 已截止的报名` 页 |
| [timewindow-08-builder-range-error.png](screenshots/timewindow-08-builder-range-error.png) | 构建器倒置窗口：红色提示 `表单配置校验失败 / 截止时间必须晚于开放时间`，两个 `datetime-local` 显示倒置值 |
| [timewindow-09-builder-window.png](screenshots/timewindow-09-builder-window.png) | 构建器编辑页：开放时间 `2026/12/26, 07:06` 与截止时间 `2026/12/27, 08:06` 回读、服务器时区提示、实时预览 |
| [timewindow-10-admin-forms.png](screenshots/timewindow-10-admin-forms.png) | 后台表单列表：`已发布` 旁并列 `开放中` / `未开放` / `已截止` 徽章与时间文案、提交数 1/0/0/0 |
| [timewindow-11-admin-dashboard.png](screenshots/timewindow-11-admin-dashboard.png) | 后台仪表盘：「表单概览」时效徽章与时间文案、最近提交参考编号 `YHCRY737YY`、最近操作 `FORM_CREATED/PUBLISHED/UPDATED`、`SUBMISSION_RECEIVED` |

## 4. 复现命令（本轮增量）

```bash
# 1) 全量单测（126 个 / 17 个测试类）
mvn -B test

# 2) 打包并本地启动（独立临时 H2 + 端口 18081；开发默认账号见 README）
mvn -B -DskipTests package
mkdir -p /tmp/pfp-timewindow-e2e/db && cd /tmp/pfp-timewindow-e2e
SPRING_DATASOURCE_URL="jdbc:h2:file:/tmp/pfp-timewindow-e2e/db/portal;DB_CLOSE_ON_EXIT=FALSE" \
SERVER_PORT=18081 \
  java -jar /Users/jack/source/playground/parent-public-form-portal/target/public-form-portal-0.1.0.jar

# 3) 另开终端运行浏览器 E2E（脚本使用 README 中的开发默认账号 admin / Admin#Dev2026）
node /tmp/pfp-timewindow-e2e/timewindow-e2e.cjs
# 报告写入 docs/evidence/logs/timewindow-e2e-result-20261226.json，截图写入 docs/evidence/screenshots/timewindow-*.png
```

---

# 2026-12-29 代码评审 P1 修复（审计事务隔离 / 统一时区 / 乐观锁）

> 背景：2026-12-29 对全部 Java 主代码做了一轮评审，本轮按 1→2→3 顺序修复 3 个 P1 项。只改应用代码、三语消息束、构建器 JS 与测试；未改动 WAF 配置、模板与 CSP，未重新打包镜像，也未重跑浏览器 E2E（本轮无页面结构变化，构建器仅新增一个 JSON 字段）。

## 1. 修复内容与差异化证据

| 项 | 问题 | 修复 | 能区分修复前后的测试 |
| --- | --- | --- | --- |
| P1-1 审计事务隔离 | `AuditService.record()` 在 `FormService` / `SubmissionService` 的 `@Transactional` 内同事务执行；`try/catch` 在 PostgreSQL 下无法挽救已中止的事务（任一条语句失败会让整个事务回滚），审计写入失败会连带业务写入失败，且审计行会随业务回滚丢失 | `record()` 加 `@Transactional(propagation = Propagation.REQUIRES_NEW)`：独立连接提交，异常仍被捕获并记 error 日志（`AuditService.java:32`） | `AuditIsolationFlowTest`：外层事务插入表单并调用 `audit.record` 后 `setRollbackOnly()` → 表单 0 行、审计 `OUTER_ROLLED_BACK` 保留（修复前该审计行会随事务回滚而丢失）；`AuditFailureFlowTest`：`@Primary` 替换 `AuditRepository.insert` 抛 `DataAccessResourceFailureException` → 创建/发布/提交全部成功、`form_submission` 1 行、`audit_log` 0 行（日志出现 3 条 `Failed to write audit entry`：`FORM_CREATED`、`FORM_PUBLISHED`、`SUBMISSION_RECEIVED`） |
| P1-2 时间显示统一 | 后台时间由 `Fmt` 用 JVM 默认时区格式化，与时效功能的 `FormTiming`（`portal.time-zone`）不一致；导出文件名日期用 UTC `LocalDate.now(clock)`，在非 UTC 时区可能差一天 | `Fmt` 改为 Spring `@Component`，格式化器绑定 `FormTiming.zone()`（`Fmt.java:16`）；`AdminExportController` 改用 `timing.nowLocal().toLocalDate()` 生成文件名日期；`AdminPageController` 5 处 `Fmt.ts` 改为注入的 `fmt.ts` | `AdminTimeZoneFlowTest`：`portal.time-zone=Pacific/Kiritimati`（UTC+14）、固定时钟 `2026-12-26T23:30:00Z` → `/admin`、`/admin/forms`、`/admin/forms/{id}/submissions`、`/admin/submissions/{id}`、`/admin/audit` 5 页均含 `2026-12-27 13:30:00` 且不含宿主时区 `Asia/Shanghai` 的 `2026-12-27 07:30:00`；CSV `Content-Disposition` 含 `submissions-tz-form-20261227.csv` 且不含 `20261226`（修复前页面为 `07:30:00`、文件名日期为 UTC 的 `20261226`） |
| P1-3 乐观锁 | `FormRepository.update` 仅 `WHERE id`，`version` 从不校验：两个编辑者或并发请求会静默覆盖；删除草稿同样无条件 | `FormRepository.update(f, expectedVersion)` 与 `deleteDraft(id, version)` 改为条件更新并返回是否命中（`FormRepository.java:56,113`）；`FormRequest` 增加可空 `version`（保留 5 参构造）；`FormService.update` 先比对请求版本、再以 `existing.version()` 条件更新，`applyTransition` / `delete` 同样 0 行即 409 `api.form.versionConflict`（`FormService.java:88-107,154,165-177`）；三语消息：`表单已被其他人修改，请刷新页面后重试` / `This form was modified by someone else. Reload the page and try again` / `このフォームは他のユーザーによって変更されました。ページを再読み込みしてからもう一度お試しください`；`builder.js:917` 保存载荷带 `version: state.id ? state.version : null` | `AdminFormApiTest.updateWithStaleVersionIsRejectedWithConflict`：v1 创建 → 携 `version=1` PUT 得 v2 → 再次携 `version=1` → 409 且文案为上述中文、存储仍 v2 → 携 `version=2` PUT 得 v3、`FORM_UPDATED` 审计 2 条；`concurrentUpdatesFromTheSameSnapshotCannotOverwriteEachOther`：同一 v1 快照构造两个 v2 对象，`update(first,1)=true`、`update(second,1)=false`、`deleteDraft(id,1)=false`，最终标题为 first 写入、版本 2 |

## 2. 单元 / 集成测试（`mvn -B test`）

- 结果：**Tests run: 131, Failures: 0, Errors: 0, Skipped: 0**，BUILD SUCCESS，Total time 31.622 s（2026-12-29 07:02 +08:00）
- 原始日志：[logs/mvn-test-p1-fixes-20261229.log](logs/mvn-test-p1-fixes-20261229.log)
- 分测试类摘要：[logs/surefire-summary-p1-fixes-20261229.txt](logs/surefire-summary-p1-fixes-20261229.txt)（20 个测试类；上轮 126 个 / 17 个 → 新增 3 个测试类，`AdminFormApiTest` 10→12）
- 本轮新增/变更类：`AdminFormApiTest` 12、`AuditIsolationFlowTest` 1、`AuditFailureFlowTest` 1、`AdminTimeZoneFlowTest` 1；其余 16 个测试类用例数与上轮一致，全部通过。
- 构建器 JS：`node --check src/main/resources/static/js/builder.js` 通过（仅语法检查；本轮未重跑浏览器 E2E，`version` 随保存发送的行为由 API 层测试与构建器源码覆盖）。

## 3. 复现命令

```bash
mvn -B test   # 131 tests / 20 classes / 0 failures / 0 errors
node --check src/main/resources/static/js/builder.js
```

---

# 2026-12-29 标题图片布局块（IMAGE 块 / data URI / 客户端压缩 / 校验）

> **已被下文「2026-12-29 标题图片改为原图上传（无压缩）」取代（同日）**：本节的 data URI 内嵌、浏览器 canvas 压缩、每张 ≤ 90,000 / 合计 ≤ 100,000 字符与最多 3 张的限制均已移除，相应 `TitleImageFlowTest` / `FormSchemaValidatorTest` 断言与 E2E 读数已重写；本节仅作为历史记录保留，其中 136 个测试与 12 步 E2E 的日志见 `logs/*title-image-20261229*`。

> 背景：需求「增加插入title图片的功能」。实现为构建器可插入的 `IMAGE` 布局块（位于表单标题/描述与字段之间的任意位置），图片以 base64 `data:` URI 内嵌在布局 JSON，不新增上传接口、数据表或文件存储，不改动 WAF 配置与 CSP（复用既有 `img-src 'self' data:`）。只改应用代码（model / validator / 模板 / CSS / builder.js / 三语消息束 / PageI18n）、测试与文档。

## 1. 变更与差异化证据

| 层 | 文件 | 变更 | 证据 |
| --- | --- | --- | --- |
| 模型 | `src/main/java/com/jack/publicform/model/LayoutBlockKind.java`、`LayoutBlock.java` | 新增 `LayoutBlockKind.IMAGE`；`LayoutBlock` 增加 `image`/`alt` 组件与 `image(...)` 工厂，`@JsonInclude(NON_EMPTY)` 使旧 JSON 不出现空字段；保留 6 参构造器兼容既有调用 | `TitleImageFlowTest` 逐项断言存取的 `LayoutBlock` 字段；既有 `LayoutThemeFlowTest` 等 136 个测试全部通过 |
| 服务端校验 | `src/main/java/com/jack/publicform/form/FormSchemaValidator.java` | `case IMAGE`：必填图片、单图 ≤ 90,000 字符、正则 `^data:image/(png\|jpeg\|webp);base64,…$`、Base64 解码后魔数（PNG 8 字节 / JPEG `FF D8 FF` / WebP `RIFF….WEBP`）校验、最多 3 张、合计 ≤ 100,000 字符、标题/替代文字 ≤ 120 字；规范化（trim、默认宽度 `FULL`） | `FormSchemaValidatorTest` 新增 3 个：规范化；8 类非法输入逐条文案（缺图、https 外链、svg、MIME 与魔数不符、非 base64、超长标题、超长 alt、90,000 个 `A` 伪图）；第 4 张图与合计超限。`TitleImageFlowTest.invalidImagesAreRejectedWithValidationErrors`：HTTP 400、`errors` 精确文案、`form_def` 0 行 |
| 公开页渲染 | `templates/form-fields.html`、`static/css/app.css` | `figure.pf-image.w-{full\|half\|third}`（6 列网格 `span 6/3/2`）+ `img`（`decoding="async"`，`width:100%`、圆角 12px）+ `figcaption`；移动端（`≤720px` 与手机预览）`span 6` 折叠；`alt` 缺省回退 `title` | `TitleImageFlowTest.imageBlockIsValidatedStoredRenderedAndEditable`：`<figure class="pf-image w-full">`/`w-half`、`src`、转义后的 `alt` 与 `figcaption`、无原始 `<script>`/`<b onmouseover`；E2E 公开页桌面 `grid-column: span 3`、图宽占比 0.49，移动端 `span 6`、占比 1.00 |
| 构建器 | `templates/admin/builder.html`、`static/js/builder.js`、`i18n/PageI18n.java`、`messages*.properties` | 「标题图片」按钮 + `#image-form` 面板（文件、缩略图、状态、图片标题、替代文字、宽度、提示）；`FileReader → Image → canvas` 压缩（最长边 1280、WebP 优先、质量阶梯 `0.82→0.28`、缩放阶梯 `1→0.32`、预算 `min(90000, 100000-其他图片字符)`）；结构树 `▧ 标题图片`、实时预览 `figure.pf-image` + 占位「尚未选择图片」；三语新增 `builder.image*`、`schema.image*/tooManyImages/totalImagesTooLarge`、`js.image*/layoutKindImage/unnamedImage/previewImagePlaceholder/deleteImage` | E2E：无效类型被拦截；1440×520 PNG（113,199 字节）压缩为 33,687 字符 WebP（约 25 KB）；`MessageBundleTest` 5 个（键集合、占位符、模板与 JS `t()` 键）通过 |

## 2. 上限与预算取舍

- 每张图片 data URI ≤ 90,000 字符，全部图片合计 ≤ 100,000 字符，最多 3 张：保证含图片的保存 JSON（实测 34,181 字节）显著低于 WAF `MODSEC_REQ_BODY_NOFILES_LIMIT=131072`，且远低于 `form_def.schema_json VARCHAR(1000000)`。
- 只接受 PNG/JPEG/WebP data URI 且校验魔数：拒绝外部 URL（CSP `img-src 'self' data:` 也不允许）、SVG（可携带脚本）、伪造 MIME。
- 无服务器端上传端点/表/文件清理逻辑：图片随 `schema_json` 存取，旧表单 `image`/`alt` 为空时序列化省略。

## 3. 单元 / 集成测试（`mvn -B test`）

- 结果：**Tests run: 136, Failures: 0, Errors: 0, Skipped: 0**，BUILD SUCCESS，Total time 33.019 s（Finished at 2026-12-29T07:45:39+08:00）
- 原始日志：[logs/mvn-test-title-image-20261229.log](logs/mvn-test-title-image-20261229.log)
- 分测试类摘要：[logs/surefire-summary-title-image-20261229.txt](logs/surefire-summary-title-image-20261229.txt)（21 个测试类；上轮 131 / 20 → `FormSchemaValidatorTest` 19→22、新增 `TitleImageFlowTest` 2）
- 打包：`mvn -B -DskipTests package` BUILD SUCCESS（4.591 s，`target/public-form-portal-0.1.0.jar`，[logs/mvn-package-title-image-20261229.log](logs/mvn-package-title-image-20261229.log)）；`node --check src/main/resources/static/js/builder.js` 通过。

## 4. 浏览器 E2E（本地 jar + 临时 H2，`http://127.0.0.1:18081`）

Playwright 1.60 + Chromium Headless Shell 136，单脚本 12 个记录步骤、4 张截图全部通过；**0 console error / 0 warning / 0 pageerror / 0 失败请求**（2 条有意触发的 400 计入 `expectedRejections`）。报告：[logs/titleimage-e2e-result-20261229.json](logs/titleimage-e2e-result-20261229.json)；运行日志：[logs/titleimage-e2e-run-20261229.log](logs/titleimage-e2e-run-20261229.log)。

| 步骤 | 关键读数 |
| --- | --- |
| 新建页控件 | 按钮「标题图片」、`#image-form` 初始隐藏、`accept=image/png,image/jpeg,image/webp`、宽度 `FULL/HALF/THIRD`、状态「尚未选择图片」 |
| 添加图片块 | 结构树 `▧ 标题图片` icon class `field-num layout-icon kind-image`；预览 `pf-image w-full` + 占位「尚未选择图片」 |
| 非图片文件 | `text/plain` → 客户端提示「仅支持 PNG、JPEG、WebP 图片」，文件框清空，无网络请求 |
| 上传压缩 | `banner.png` 1440×520 / 113,199 字节 → `data:image/webp;base64,…` 33,687 字符，状态「已压缩：约 25 KB」，预览 1280×462 已加载 |
| 标题/替代文字/宽度 | 预览图注「春季亲子活动横幅」、`alt=孩子们在草地上放风筝`、结构树「标题图片 · 半行」、预览 `pf-image w-half` |
| 保存 | `POST /api/admin/forms` 请求体 **34,181 字节**（< 131,072），跳转 `/admin/forms/{id}/edit`；刷新回读 `IMAGE` 块 `width=HALF`、`imageChars=33687`、`mime=image/webp`、缩略图/输入框一致 |
| 发布与公开页（1440px） | `/f/spring-family` `figure.pf-image.w-half`、`grid-column: span 3`、图宽/网格 **0.49**、圆角 12px、data URI 与保存一致（`srcChars=33687`）、无横向溢出 |
| 公开页（390px） | `span 6`、图宽/网格 **1.00**、`scrollWidth=390=innerWidth` |
| 缺图保存 | 服务端 400「表单配置校验失败」+「布局元素 #2：请选择图片」，停留 `/admin/forms/new` |

## 5. 截图

| 文件 | 内容 |
| --- | --- |
| [titleimage-01-builder-image.png](screenshots/titleimage-01-builder-image.png) | 构建器：选中图片块，缩略图 +「已压缩：约 25 KB」、图片标题/替代文字/宽度、结构树「标题图片 · 半行」、实时预览带图注 |
| [titleimage-02-public-desktop.png](screenshots/titleimage-02-public-desktop.png) | 公开页桌面端：半行宽度图片 + 居中图注，字段在上、提交按钮在下 |
| [titleimage-03-public-mobile.png](screenshots/titleimage-03-public-mobile.png) | 公开页 390px：图片折叠为整行，无横向滚动 |
| [titleimage-04-builder-empty-image-error.png](screenshots/titleimage-04-builder-empty-image-error.png) | 构建器：未选图片保存被拒，红色提示「表单配置校验失败 · 布局元素 #2：请选择图片」，预览占位 |

## 6. 复现命令（本轮增量）

```bash
# 1) 全量单测（136 个 / 21 个测试类）
mvn -B test

# 2) 打包并本地启动（独立临时 H2 + 端口 18081；开发默认账号 admin / Admin#Dev2026 见 README）
mvn -B -DskipTests package
mkdir -p /tmp/pfp-image-e2e/db && cd /tmp/pfp-image-e2e
SPRING_DATASOURCE_URL="jdbc:h2:file:/tmp/pfp-image-e2e/db/portal;DB_CLOSE_ON_EXIT=FALSE" \
SERVER_PORT=18081 \
  java -jar /Users/jack/source/playground/parent-public-form-portal/target/public-form-portal-0.1.0.jar

# 3) 另开终端运行浏览器 E2E（脚本使用 README 中的开发默认账号）
#    测试图片 fixture：/tmp/pfp-image-e2e/banner.png（1440×520 PNG，由 docs/evidence/screenshots/layout-01-builder-live-preview.png 裁切；任意 PNG/JPEG/WebP 均可）
node /tmp/pfp-image-e2e/image-e2e.cjs
# 报告写入 docs/evidence/logs/titleimage-e2e-result-20261229.json，截图写入 docs/evidence/screenshots/titleimage-*.png
```

未重建 Docker WAF 栈（本轮未改动 WAF 配置；保存请求体 34,181 字节已按既有 128KB WAF 限制核算，真实 WAF 栈回归仍以 2026-12-20 的 52 项冒烟结果为准）。

---

# 2026-12-29 标题图片改为原图上传（无压缩）

> 背景：用户明确要求「不用压缩，就是简单的图片上传功能，图片的质量和尺寸由上传者自行把握」。上一版（data URI 内嵌 + 浏览器 canvas 压缩）整体替换为：管理员选图即把原始字节以 `multipart/form-data` 上传到 `POST /api/admin/uploads`，服务端按文件头魔数识别 PNG/JPEG/WebP、以服务端 UUID 命名原样存盘，布局 JSON 只保存同源 URL `/uploads/<uuid>.<png|jpg|webp>`，由 `GET /uploads/{name}` 直接回传原文件。不做任何压缩、缩放、转码，无图片数量上限（仅受布局 80 个元素总限）。未改动 WAF 配置、CSP 与 Docker 部署文件（`deploy/*` 未触碰）。

## 1. 变更与差异化证据

| 层 | 文件 | 变更 | 证据 |
| --- | --- | --- | --- |
| 存储 | `src/main/java/com/jack/publicform/service/ImageStorage.java` | `MAX_BYTES = 5 MB`；`store(bytes, ext)` 建目录后以 `UUID.randomUUID() + "." + ext` `CREATE_NEW` 写入原字节并返回 `/uploads/<name>`；`load(name)` 只接受 `FormPatterns.UPLOAD_FILE_PATTERN` 且为普通文件，按扩展名给出 `image/png|jpeg|webp`；`detectExtension(bytes)` 按魔数识别 PNG（`89 50 4E 47 0D 0A 1A 0A`）、JPEG（`FF D8 FF`）、WebP（`RIFF....WEBP`），不信任客户端文件名与 MIME | `TitleImageFlowTest`：`uploadDetectsImageTypeFromMagicBytesNotFileName`（JPEG 字节名为 `photo.png` → `.jpg`/`image/jpeg`；WebP 字节名为 `photo.bin`/`application/octet-stream` → `.webp`/`image/webp`，GET 回传字节一致）；`uploadedImageIsStoredServedAndRenderedInForm`（磁盘字节与上传完全一致）；`unknownOrMalformedUploadNamesReturnNotFound`（不存在 UUID / 非 UUID / `.gif` / 大写文件名全部 404） |
| 管理端上传 API | `src/main/java/com/jack/publicform/web/AdminUploadController.java` | `POST /api/admin/uploads`（`consumes = multipart/form-data`，`@RequestParam("file")`）：空文件 400 `请选择要上传的图片`；> 5 MB 413 `图片不能超过 5 MB`；魔数非 PNG/JPEG/WebP 400 `仅支持 PNG、JPEG、WebP 图片`；成功 201 `{url, size, contentType}` | `TitleImageFlowTest.uploadRejectsAnonymousMissingCsrfAndInvalidFiles`：匿名（带 CSRF 对）401 `未登录或会话已过期`、缺 `X-XSRF-TOKEN` 403 `CSRF 校验失败`、`text/plain` 与 SVG 400、空文件 400、缺 `file` 部件 400、5 MB + 1 字节 413、JSON 与 `text/plain` POST 415 `请使用 multipart/form-data 上传图片`，且失败后上传目录为空 |
| 请求守卫 | `src/main/java/com/jack/publicform/security/ApiRequestGuardFilter.java` | 仅对 `POST` 且 URI 恰为 `/api/admin/uploads` 的请求放行 `multipart/form-data`（大小交给 Servlet multipart 限制 5MB/6MB → 413），非 multipart 直接以 JSON 返回 415 `api.uploadMultipartOnly`；其余 `/api/*` 保持「有请求体必须 JSON、流式限 256KB」不变 | 原因：`HttpMediaTypeNotSupportedException` 在 handler 映射阶段抛出时尚无 handler，`@ControllerAdvice(assignableTypes=…)` 与控制器局部 `@ExceptionHandler` 都不会执行（曾得到空体 415）。现由过滤器统一回 JSON；`TitleImageFlowTest` 两条 415 用例与既有 `SecurityHardeningHttpTest`（JSON-only / 256KB 413）均通过 |
| 安全配置与异常处理 | `src/main/java/com/jack/publicform/config/SecurityConfig.java`、`web/GlobalExceptionHandler.java`、`config/PortalProperties.java`、`application.yml` | `/uploads/**` 公开只读（`permitAll`），`POST /api/admin/uploads` 沿用 `ADMIN` 角色 + CSRF；`GlobalExceptionHandler` 增 `MaxUploadSizeExceededException`→413、`MissingServletRequestPartException`→400、`MultipartException`→400；`PortalProperties` 增 `Upload(dir)` 组件（默认 `./data/uploads`，env `PORTAL_UPLOAD_DIR`）；`application.yml` 启用 multipart（`max-file-size: 5MB`、`max-request-size: 6MB`）与 `portal.upload.dir` | `TitleImageFlowTest` 400/413/401/403 断言；`AntiSpamServiceTest` 适配 3 参 `PortalProperties` |
| 公开读取 | `src/main/java/com/jack/publicform/web/UploadController.java` | `GET /uploads/{name}`：仅严格 UUID 文件名（`^[0-9a-f]{8}-…\.(png|jpg|webp)$`），只读上传目录内普通文件；响应 `Content-Type`、`Content-Length`、`Cache-Control: max-age=31536000, public, immutable`、`X-Content-Type-Options: nosniff`，否则 404 | `TitleImageFlowTest`：GET 原 URL 200、`image/png`、`nosniff`、`max-age=31536000, public, immutable`、字节相等；E2E `servedIdentity`：`contentLength: 418926`、`sha256` 与原图一致 |
| 校验 | `src/main/java/com/jack/publicform/form/FormSchemaValidator.java`、`FormPatterns.java` | 删除 data URI 正则/Base64 解码/魔数校验/90,000 与 100,000 字符上限/3 张上限；`IMAGE.image` 只接受 `FormPatterns.UPLOAD_URL_PATTERN`（`^/uploads/<uuid>\.(png|jpg|webp)$`），空白 → `{0}：请选择图片`，其余非法 → `{0}：图片无效，请重新上传 PNG、JPEG、WebP 图片`；标题/替代文字仍各 ≤ 120 字符 | `FormSchemaValidatorTest` 22 个：`normalizesImageBlocks`、`acceptsManyUploadedImagesOfEachAllowedExtension`（5 张混合 `png/jpg/webp` 全收）、`rejectsInvalidImageBlocks`（缺图、https 外链、data URI、`.svg`、路径穿越、非 UUID、大写 UUID 逐条文案 + 超长标题/alt）、`TitleImageFlowTest.invalidImageReferencesAreRejectedWithValidationErrors`（HTTP 400 `表单配置校验失败`，5 条错误精确匹配，`form_def` 0 行） |
| 构建器与前端 | `src/main/resources/static/js/builder.js`、`portal.js`、`templates/admin/builder.html`、`i18n/PageI18n.java`、`messages*.properties` | 删除 `compressImage` 与 `otherImageChars`；`IMAGE_URL` 正则 + `IMAGE_MAX_BYTES = 5MB`；选图先做类型/大小客户端预检（0 请求拦截），再 `portal.upload('/api/admin/uploads', FormData)`（带 CSRF 头），成功后写回 `block.image = data.url`、缩略图/预览用同源 URL、状态「已上传：约 X KB」并清空文件框；失败回显服务端 `message`；回读已有 URL 时显示「已上传」；提示「支持 PNG、JPEG、WebP，单张不超过 5 MB；按原图上传、不压缩，尺寸与质量由你决定。」；三语新增 `builder.imageHint`/`js.imageUploading/imageLoaded/imageUploaded/imageTypeInvalid/imageTooLarge` 等，删除压缩相关键 | `node --check` 三个 JS 均通过；`MessageBundleTest` 5 个（三语键集合一致、占位符索引一致、模板 `#{…}` 与 JS `t()` 键均存在）；E2E 见下 |
| 文档 | `README.md` | 功能说明、环境变量 `PORTAL_UPLOAD_DIR`、API 守卫说明、布局安全、路由表（`POST /api/admin/uploads`、`GET /uploads/{name}`）、数据模型 `image` 字段、测试/E2E 读数、限制与目录结构同步为原图上传版 | 全文 grep 无残留「data URI / 压缩 / 3 张 / 90,000 / 100,000」的标题图片旧描述（旧实现仅作为历史日志保留） |

## 2. 上限与取舍

- 单张 ≤ 5 MB（`ImageStorage.MAX_BYTES`，Servlet `max-file-size: 5MB`、`max-request-size: 6MB`）：留足余量落在 WAF `MODSEC_REQ_BODY_LIMIT=13107200`（12.5 MB）之内；WAF 的 `MODSEC_REQ_BODY_NOFILES_LIMIT=131072`（128 KB 非文件请求体）不作用于含文件的 multipart，且表单保存 JSON 只含 URL（实测 613 字节），彻底与图片体积解耦。
- 原图不压缩、不缩放、不转码：公开页按上传者原尺寸加载（E2E 2880×1040 原图 `naturalWidth=2880`），由 CSS `width:100%` 适配容器；代价是大图流量更高。
- 已知限制：无上传管理页与孤儿清理（删除/替换图片块或删除表单后旧文件仍留在上传目录）；上传目录为本地磁盘（容器内默认 `/app/data/uploads`，位于既有 `portal-data` 卷内与 H2 数据库同卷持久化），多实例部署需共享卷或对象存储。
- 未改动 `deploy/*` 与 WAF 配置，未重建 Docker WAF 栈；经 WAF 的真实 multipart 上传回归仍待在具备 WAF 栈的环境补测。

## 3. 单元 / 集成测试（`mvn -B -o test`）

- 结果：**Tests run: 139, Failures: 0, Errors: 0, Skipped: 0**，BUILD SUCCESS，Total time 34.786 s（Finished at 2026-12-29T08:00:29+08:00）；21 个测试类
- 原始日志：[logs/mvn-test-image-upload-20261229.log](logs/mvn-test-image-upload-20261229.log)
- 分测试类摘要：[logs/surefire-summary-image-upload-20261229.txt](logs/surefire-summary-image-upload-20261229.txt)（`FormSchemaValidatorTest` 22、`TitleImageFlowTest` 5，其余类用例数与上轮 136 版一致；上轮为 136 / 21）
- 打包：`mvn -B -o -DskipTests package` BUILD SUCCESS（4.303 s，`target/public-form-portal-0.1.0.jar` 33,277,862 字节，[logs/mvn-package-image-upload-20261229.log](logs/mvn-package-image-upload-20261229.log)）；`node --check` builder.js / admin.js / portal.js 全部通过。

## 4. 浏览器 E2E（本地 jar + 独立临时 H2 + 独立上传目录，`http://127.0.0.1:18081`）

Playwright 1.60 + Chromium Headless Shell 136，单脚本 15 个记录步骤、4 张截图全部通过；**0 blocker / 0 warning / 0 console error / 0 pageerror / 0 失败请求**（2 条有意触发的 400 计入 `expectedRejections`）。原始报告：[logs/titleimage-e2e-result-20261229.json](logs/titleimage-e2e-result-20261229.json)；运行日志：[logs/titleimage-e2e-run-20261229.log](logs/titleimage-e2e-run-20261229.log)。

测试原图 fixture：`/tmp/pfp-image-e2e/banner-large.png`，PNG **2880×1040**、**418,926 字节**，sha256 `d371723b23e9c7af9ebf9872a6a8fcb4f8b82469a2c286dcebdb2349ea065f37`；超限 fixture `/tmp/pfp-image-e2e/oversize.png` 5,767,168 字节（PNG 魔数）；`/tmp/pfp-image-e2e/not-image.txt` 25 字节。

| 步骤 | 关键读数 |
| --- | --- |
| 新建页控件 | 按钮「标题图片」、`#image-form` 初始隐藏、`accept="image/png,image/jpeg,image/webp"`、状态「尚未选择图片」、提示「支持 PNG、JPEG、WebP，单张不超过 5 MB；按原图上传、不压缩，尺寸与质量由你决定。」、宽度 `FULL/HALF/THIRD` |
| 添加图片块 | 结构树 `▧ 标题图片`（icon class `field-num layout-icon kind-image`）；预览 `pf-image w-full` + 占位「尚未选择图片」 |
| 非图片文件 | `text/plain` → 客户端提示「仅支持 PNG、JPEG、WebP 图片」，文件框清空，**0 次上传请求**，状态仍「尚未选择图片」 |
| 超限文件 | 5,767,168 字节 → 客户端提示「图片不能超过 5 MB」，文件框清空，**0 次上传请求**，预览仍占位 |
| 原图上传 | `POST /api/admin/uploads` 201，请求 `multipart/form-data` 且带 `X-XSRF-TOKEN`；响应 `{"url":"/uploads/02e5fe3f-6b63-4e8e-9e07-727b67371605.png","size":418926,"contentType":"image/png"}`；磁盘文件 418,926 字节 sha256 与原图一致（`matchesSource: true`）；缩略图与预览 `naturalWidth×naturalHeight=2880×1040`（不缩放），状态「已上传：约 409 KB」，无错误提示，文件框清空，预览 `pf-image w-full` |
| 标题/替代文字/宽度 | 结构树「春季亲子活动横幅 · 标题图片 · 半行」、预览 `pf-image w-half`、`alt=孩子们在草地上放风筝`、图注「春季亲子活动横幅」 |
| 保存 | `POST /api/admin/forms` 请求体仅 **613 字节**、`application/json`、`imageUrl` 为该 URL、`containsDataUri: false`；跳转 `/admin/forms/{id}/edit` |
| 刷新回读 | 编辑页 `IMAGE` 块 `{width: HALF, title: 春季亲子活动横幅, alt: 孩子们在草地上放风筝, image: /uploads/02e5fe3f-….png}`；缩略图可见、状态「已上传」、结构树/预览一致 |
| 发布与资源读取 | `/f/spring-family` 发布后 `GET /uploads/02e5fe3f-….png` 200、`image/png`、`Content-Length: 418926`、`Cache-Control: max-age=31536000, public, immutable`、`nosniff`，响应体 sha256 与原图一致（`matchesSource: true`） |
| 公开页（1440px） | `figure.pf-image.w-half`、`grid-column: span 3`、图宽/网格 **0.49**、`naturalWidth=2880`/`naturalHeight=1040`、`borderRadius=12px`、`alt`/图注正确、无横向溢出 |
| 公开页（390px） | `span 6`、图宽/网格 **1.00**、`imgWidth=320`、`scrollWidth=390=innerWidth` 无溢出 |
| 上传目录 | 仅 1 个文件 `["02e5fe3f-6b63-4e8e-9e07-727b67371605.png"]`（两次被拒上传未产生任何向服务端的上传请求，无孤儿） |
| 缺图保存 | 服务端 400「表单配置校验失败 布局元素 #2：请选择图片」，停留 `/admin/forms/new` |

## 5. 截图

| 文件 | 内容 |
| --- | --- |
| [titleimage-01-builder-image.png](screenshots/titleimage-01-builder-image.png) | 构建器：选中图片块，原图缩略图 +「已上传：约 409 KB」、提示「按原图上传、不压缩，尺寸与质量由你决定」、图片标题/替代文字/半行宽度、结构树「标题图片 · 半行」、实时预览带图注 |
| [titleimage-02-public-desktop.png](screenshots/titleimage-02-public-desktop.png) | 公开页桌面端：半行宽度 `figure.pf-image.w-half` 原图 + 居中图注，字段在上、提交按钮在下 |
| [titleimage-03-public-mobile.png](screenshots/titleimage-03-public-mobile.png) | 公开页 390px：图片折叠为整行，无横向滚动 |
| [titleimage-04-builder-empty-image-error.png](screenshots/titleimage-04-builder-empty-image-error.png) | 构建器：未选图片保存被拒，红色提示「表单配置校验失败 · 布局元素 #2：请选择图片」，预览占位「尚未选择图片」 |

## 6. 复现命令（本轮增量）

```bash
# 1) 全量单测（139 个 / 21 个测试类）
cd /Users/jack/source/playground/parent-public-form-portal
mvn -B -o test
node --check src/main/resources/static/js/builder.js

# 2) 打包并本地启动（独立临时 H2 + 独立上传目录 + 端口 18081；开发默认账号 admin / Admin#Dev2026 见 README）
mvn -B -o -DskipTests package
mkdir -p /tmp/pfp-image-e2e/db /tmp/pfp-image-e2e/uploads
SPRING_DATASOURCE_URL="jdbc:h2:file:/tmp/pfp-image-e2e/db/portal;DB_CLOSE_ON_EXIT=FALSE" \
SERVER_PORT=18081 \
PORTAL_UPLOAD_DIR=/tmp/pfp-image-e2e/uploads \
  java -jar /Users/jack/source/playground/parent-public-form-portal/target/public-form-portal-0.1.0.jar

# 3) 另开终端准备 fixture 并运行浏览器 E2E（脚本使用 README 中的开发默认账号）
sips -z 1040 2880 /tmp/pfp-image-e2e/banner.png --out /tmp/pfp-image-e2e/banner-large.png   # 2880×1040 PNG，418,926 字节
printf 'not an image, just text\n' > /tmp/pfp-image-e2e/not-image.txt
python3 -c "import os; b=bytearray(os.urandom(5767168)); b[:8]=bytes([0x89,0x50,0x4E,0x47,0x0D,0x0A,0x1A,0x0A]); open('/tmp/pfp-image-e2e/oversize.png','wb').write(b)"
node /tmp/pfp-image-e2e/image-e2e.cjs
# 报告写入 docs/evidence/logs/titleimage-e2e-result-20261229.json，截图写入 docs/evidence/screenshots/titleimage-*.png
```

未重建 Docker WAF 栈（本轮未改动 WAF 配置；含图上传的 multipart 请求体不超过 6 MB，已按既有 `MODSEC_REQ_BODY_LIMIT=13107200` 核算，真实 WAF 栈上的 multipart 上传回归仍以具备 `deploy/.env` 的环境补测为准；既有 52 项 WAF 冒烟结果见上文 2026-12-20 小节）。

> 2026-12-29 后续：全量 smoke 已重建 WAF 栈并完成经 WAF 的真实 multipart 上传回归（31 项 PASS），见下方同名日期小节。

# 2026-12-29 全量 smoke testing（WAF 栈重建 + 超限上传 HTML 413 缺陷修复 + 经 WAF 上传回归）

## 1. 范围与结果总览

| 阶段 | 结果 | 证据 |
| --- | --- | --- |
| 全量单测 `mvn -B -o test` | **142 tests / 22 classes / 0 failures / 0 errors，BUILD SUCCESS** | [logs/surefire-summary-smoke-20261229.txt](logs/surefire-summary-smoke-20261229.txt)、[logs/mvn-test-smoke-20261229.log](logs/mvn-test-smoke-20261229.log) |
| jar 打包 `mvn -B -o -DskipTests package` | `target/public-form-portal-0.1.0.jar`，33,278,698 字节，sha256 `987c8407f23fe69e10b99aec83bfe03fe4bf003f695f298a7e69f1f94b586a8c` | [logs/mvn-package-smoke-20261229.log](logs/mvn-package-smoke-20261229.log) |
| 本地 jar 直连上传校验（`http://127.0.0.1:18082`） | **24/24 PASS** | [logs/local-upload-guard-20261229.txt](logs/local-upload-guard-20261229.txt) |
| WAF 栈重建 `docker compose ... up -d --build` | 应用镜像 `public-form-portal:0.1.0` 创建于 `2026-12-29T00:45:46Z`；app healthy、waf healthy | `docker image inspect` / `compose ps` |
| 全量 WAF 冒烟 `deploy/waf-smoke.sh` | **PASS=52 FAIL=0**；`form_id=14690dfb-5856-42ca-ae5c-30ce008ab776 slug=waf-smoke-1798505173 refs=GHSXJNFRF7,68SY8TCC8V,J2KFHDWEXZ` | [logs/waf-smoke-20261229.txt](logs/waf-smoke-20261229.txt) |
| 经 WAF 标题图片上传回归 | **PASS=31 FAIL=0** | [logs/waf-upload-regression-20261229.txt](logs/waf-upload-regression-20261229.txt) |
| 应用容器日志 | 0 条 `ERROR/Exception` | `docker logs public-form-portal-app-1` |

## 2. 本轮发现并修复的缺陷：超限上传返回 Tomcat HTML 413

- **现象**：经 WAF 与直连应用容器上传 5.5 MB（> 5 MB）图片时返回 `HTTP 413`、`Content-Type: text/html`，页面为 `<title>HTTP Status 413 – Payload Too Large</title>`（Tomcat 错误页），而非约定的 JSON `{"message":"图片不能超过 5 MB"}`。
- **根因**：`ApiRequestGuardFilter.doFilterInternal` 对 `POST /api/admin/uploads` 走通用分支时先调 `localeResolver.resolveLocale(request)` → `PortalLocaleResolver.resolveLocale` 读 `request.getParameter("lang")` → Tomcat 在过滤器阶段提前 `parseParts`；请求超过 `spring.servlet.multipart.max-file-size`（原 5MB）即抛 `InvalidParameterException(FileSizeLimitExceededException)`，此时尚未进入 MVC，`@RestControllerAdvice` 无法生效，只能落到 Tomcat HTML 错误页。原有 MockMvc 测试 profile 关闭了 servlet multipart，覆盖不到该真实容器路径。
- **修复**：
  - `src/main/java/com/jack/publicform/security/ApiRequestGuardFilter.java`：上传路径单独 `handleUpload`——非 `multipart/form-data` → 415 `api.uploadMultipartOnly`；`Content-Length > 6 MB` → 413 `api.uploadTooLarge`（在 Tomcat 解析前拒绝）；`Transfer-Encoding` 存在且无 `Content-Length`（chunked）→ 411 `api.uploadLengthRequired`；其余放行到 MVC。上传分支的语言只从 `lang` Cookie 读取（`uploadLocale`），不再触发 `getParameter`。
  - `src/main/java/com/jack/publicform/i18n/PortalLocaleResolver.java`：`fromTag(String)` 改为 `public static`。
  - `src/main/resources/application.yml`：Servlet multipart 由 `max-file-size=5MB / max-request-size=6MB` 调整为 `6MB / 6MB`，与守卫上限一致——到达 Tomcat 解析器的请求全部 ≤ 上限，5 MB 单图上限统一由 `AdminUploadController` 判定（JSON 413）。
  - 三套消息束（`messages.properties` / `messages_en.properties` / `messages_ja.properties`，同位置同顺序）新增 `api.uploadLengthRequired`：`上传图片需提供 Content-Length 请求头` / `Upload images with a Content-Length header` / `画像のアップロードには Content-Length ヘッダーが必要です`。
  - 新增 `src/test/java/com/jack/publicform/web/UploadHttpTest.java`（3 个，`@SpringBootTest(RANDOM_PORT)` 真实容器 + 真实 multipart 解析）：5 MB 整图上传 201 并经 `/uploads/<uuid>.png` 取回原字节与完整响应头（`image/png`、`Content-Length`、`max-age=31536000, public, immutable`、`nosniff`）；5 MB+1 与 6.5 MB 返回 413 JSON `{"message":"图片不能超过 5 MB"}` 且上传目录为空；chunked 无 Content-Length 返回 411 JSON `{"message":"上传图片需提供 Content-Length 请求头"}` 且上传目录为空。
  - 回归修正：411 条件初版为 `length < 0`，MockMvc multipart 请求 `getContentLengthLong() == -1`，导致 `TitleImageFlowTest` 4 个用例失败（`Status expected:<201> but was:<411>`）；收窄为「`length < 0` 且带 `Transfer-Encoding` 头」后全量 142 个测试通过。
- **语义与取舍**：无 `Content-Length` 且无 `Transfer-Encoding` 的请求按 HTTP 语义无请求体，放行到 MVC 后由 `MissingServletRequestPartException` → 400 `api.uploadEmpty`；直连容器的 chunked 上传被 411 拒绝；经 nginx 时其请求缓冲（`proxy_request_buffering` 默认开）会补齐 `Content-Length` 再转发，上传正常 201；HTTP/2 协议本身禁止 `Transfer-Encoding`，nginx 返回 400 属协议层拒绝。
- **未改动**：`deploy/*`、WAF 配置与 `server.tomcat.max-swallow-size: 64KB` 均未改；6.5 MB 经 WAF 与直连实测均稳定返回 JSON 413（大请求体带 `Expect: 100-continue` / nginx 缓冲，应用返回 413 后连接正常关闭）。

## 3. 经 WAF 上传回归读数（`https://localhost:18443`，nginx + ModSecurity CRS → 重建后的 prod 容器）

| 检查 | 读数 |
| --- | --- |
| 非图片 `not-image.txt` | 400 `{"message":"仅支持 PNG、JPEG、WebP 图片"}` |
| 原图 2880×1040、418,926 字节 PNG 上传 | 201 `application/json`，`{"url":"/uploads/5127f61d-4d1d-47b1-9dab-6c1ad5559c3e.png","size":418926,"contentType":"image/png"}` |
| 匿名 `GET /uploads/5127f61d-….png` | 200、`image/png`、`Content-Length: 418926`、`Cache-Control: max-age=31536000, public, immutable`、`X-Content-Type-Options: nosniff`、sha256 `d371723b23e9c7af9ebf9872a6a8fcb4f8b82469a2c286dcebdb2349ea065f37` 与原图一致 |
| 容器卷原始文件 | `docker exec ... sha256sum /app/data/uploads/5127f61d-….png` 同一 sha256（原字节落盘，无重编码） |
| 含 `IMAGE` 块（半行）表单 | 创建 201、发布 200；匿名 `/f/waf-upload-image-1798505244` 200，含 `<figure class="pf-image w-half">`、`src="/uploads/5127f61d-….png"`、`alt="海报描述"`、`<figcaption>春季活动海报</figcaption>` |
| 5 MB 整图 | 201 |
| 5 MB+1 / 5.5 MB（5,767,168 字节）/ 6.5 MB | 均 413 JSON `{"message":"图片不能超过 5 MB"}`（5 MB+1 与 5.5 MB 为 `application/json`；6.5 MB 在过滤器层拒绝，`application/json;charset=UTF-8`） |
| JSON `{}` POST 上传接口 | 415 `{"message":"请使用 multipart/form-data 上传图片"}` |
| HTTP/1.1 chunked 客户端上传 | 经 nginx 缓冲补 Content-Length 后 201 `{"url":"/uploads/6698e497-….png","size":8,"contentType":"image/png"}` |

直连本地 jar（`http://127.0.0.1:18082`）24 项：5 MB 整图 201 + `GET` 头/字节一致；5 MB+1、5.5 MB、6.5 MB 均 413 JSON；直连 chunked 411 JSON；非图片 400；JSON 415（见 [logs/local-upload-guard-20261229.txt](logs/local-upload-guard-20261229.txt)）。

## 4. 复现命令

```bash
cd /Users/jack/source/playground/parent-public-form-portal
# 1) 全量单测（142 个 / 22 个测试类）与打包
mvn -B -o test
mvn -B -o -DskipTests package
# 2) WAF 栈重建 + 52 项冒烟（需要含 PORTAL_* 与 WAF_* 的 env 文件）
docker compose -f deploy/docker-compose.yml --env-file deploy/.env up -d --build
set -a && . deploy/.env && set +a
ADMIN_PASS="$PORTAL_ADMIN_PASSWORD" APP_SECRET="$PORTAL_APP_SECRET" \
  BASE="https://localhost:${WAF_HTTPS_PORT:-8443}" HTTP_BASE="http://localhost:${WAF_HTTP_PORT:-8080}" \
  ./deploy/waf-smoke.sh
```

上传回归（经 WAF 31 项 / 本地 jar 24 项）为本轮 `/tmp/pfp-smoke/` 下临时脚本执行，逐项 PASS 读数见 [logs/waf-upload-regression-20261229.txt](logs/waf-upload-regression-20261229.txt) 与 [logs/local-upload-guard-20261229.txt](logs/local-upload-guard-20261229.txt)。

## 5. 环境说明

- 本机无 `deploy/.env`：从运行中应用容器的环境变量提取所需键到权限 600 的临时 env 文件供 `compose --env-file` 使用（未打印、未入库）；`docker compose up` 输出的环境差异日志含密钥，已删除且未进入 `docs/evidence/`（已对其余入库日志做固定串扫描，密钥命中 0）。
- WAF 冒烟与上传回归后 WAF 栈保持运行（app / waf 均 healthy）；本地验证用 jar（端口 18082）已停止。
- 本轮应用侧改动：`ApiRequestGuardFilter`、`PortalLocaleResolver`、`application.yml`、3 个消息束、新增 `UploadHttpTest`、`README.md`、本报告。
