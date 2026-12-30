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

# 2026-12-29 生产化（P0–P4）

被测对象：`public-form-portal` 1.0.0（生产栈 `docker compose -f deploy/docker-compose.yml --env-file <waf.env>`：`waf` + `app` + `db`，`SPRING_PROFILES_ACTIVE=prod`，HTTPS :18443 / HTTP :18080 / PostgreSQL 15）。范围：按「productionize 全部代码，采用高质量标准」批准的 5 项取舍执行 P0–P4——① 允许新增依赖（Actuator/Micrometer Prometheus、Flyway、spring-boot-starter-data-redis、JaCoCo、SpotBugs、Testcontainers、ESLint/Playwright/axe-core）；② PostgreSQL 为生产第一目标（H2 仅 dev/test）；③ `deploy/` 与 CI 门禁（`mvn verify` 内建 JaCoCo/SpotBugs/Testcontainers）纳入；④ 限流可插拔（默认内存，Redis 可选）+ 孤儿图片清理定时任务 + RBAC 不做；⑤ 运行时零构建手写 JS，只加 ESLint + 模块拆分 + E2E 脚本入库。文档同步：`README.md`（1.0.0）、新建 [docs/RUNBOOK.md](../RUNBOOK.md)、本章节。

## 1. P0 质量门禁（JaCoCo + SpotBugs）

| 步骤 | 读数 | 日志 |
| --- | --- | --- |
| 基线 `mvn -B -o verify` | Tests run: **142**, Failures: 0, Errors: 0, Skipped: 0；SpotBugs **BugInstance size is 39**；**BUILD FAILURE**（01:17 min） | [logs/mvn-verify-baseline-p0-20261229.log](logs/mvn-verify-baseline-p0-20261229.log) |
| 排除 2 个 Medium 后 `mvn -B -o spotbugs:check` | **BugInstance size is 0**；BUILD SUCCESS | [logs/mvn-spotbugs-after-p0-20261229.log](logs/mvn-spotbugs-after-p0-20261229.log) |

- JaCoCo 0.8.16 挂 `verify`：`prepare-agent` + `report` + `check`（`LINE ≥ 0.90`、`BRANCH ≥ 0.75`）。
- SpotBugs 4.10.5.0 挂 `verify`：`effort Max`、`threshold Low`、`failOnError=true`、`excludeFilterFile=config/spotbugs-exclude.xml`。
- 两处排除/修复：`RedisRateLimitStore` 构造器保存外部 `StringRedisTemplate`（`EI_EXPOSE_REP2`，记录在 `config/spotbugs-exclude.xml`）；`UploadCleanupService` 对 `DirectoryStream` 迭代路径 `getFileName()` 可能为 null（改为 `Objects.requireNonNull(file.getFileName(), "directory entry")`，未加排除）。

## 2. P1 数据层（Flyway + PostgreSQL 生产默认 + Testcontainers）

- 新增 `spring-boot-starter-flyway` + `flyway-database-postgresql` 12.11.0 与 `spring-boot-starter-data-redis`；删除 `schema.sql`，改为 `src/main/resources/db/migration/V1__baseline.sql`（`admin_user` / `form_def` / `form_submission` / `audit_log` 四表及索引，H2 与 PostgreSQL 通用 DDL）；`spring.flyway.locations=classpath:db/migration`。
- `application-prod.yml`：数据源 `${PORTAL_DB_URL:jdbc:postgresql://localhost:5432/portal}` / `${PORTAL_DB_USERNAME:portal}` / `${PORTAL_DB_PASSWORD}`；`SecurityStartupValidator` 新增「生产模式要求使用 PostgreSQL（PORTAL_DB_URL 需以 jdbc:postgresql: 开头）」。
- `deploy/docker-compose.yml` 新增 `db` 服务（`postgres:15@sha256:868b5ee219026c0f34c99d696d4494ccb3705cf1a18bed1e0b9de64d9c011ccd`，卷 `pgdata`，`pg_isready` 健康检查，仅 `backend` 内网）；`app` 依赖 `db: condition: service_healthy`，`PORTAL_DB_URL` 默认 `jdbc:postgresql://db:5432/${PORTAL_DB_NAME:-portal}`。
- 新增测试：`PostgresIntegrationTest`（Testcontainers `postgres:15`，2 个：`flywayMigratedHttpLifecycleWorksOnPostgres` 在真实 PG 上经 Flyway 迁移后跑完整 HTTP 生命周期，`duplicateReferenceRetryWorksWithinSavepointOnPostgres` 验证参考编号冲突在 savepoint 内重试；`@Testcontainers(disabledWithoutDocker = true)`）；`RedisRateLimitIntegrationTest` 4 个（Testcontainers `redis:7-alpine`：`allowsUpToLimitThenDeniesWithRetryAfter`、`retryAfterReflectsOldestEntryInWindow`、`keysAreIndependentAndResetClearsState`、`entriesExpireOneByOneInSlidingWindow`——Lua 滑动窗口、键前缀 `portal:ratelimit:`、过期与重置）。
- `mvn -B -o verify`：Tests run: **149**, Failures: 0, Errors: 0；JaCoCo `All coverage checks have been met.`；SpotBugs 0；BUILD SUCCESS（01:26 min）——[logs/mvn-verify-p1-20261229.log](logs/mvn-verify-p1-20261229.log)。

## 3. P2 可观测性

- 新增 `spring-boot-starter-actuator` + `micrometer-registry-prometheus`；`management.endpoints.web.exposure.include: health,prometheus`；`endpoint.health.show-details: never`、`probes.enabled: true`；`management.health.redis.enabled: false`（可选 Redis 不参与聚合健康）。
- 安全路由：`.requestMatchers("/actuator/health", "/actuator/health/**").permitAll()`；`/actuator/**` 归入 `hasRole("ADMIN")`（`/actuator/prometheus` 匿名 303 → `/admin/login`，管理员会话 200）。
- 新增 `UploadStorageHealthIndicator`（`/actuator/health` 的 `uploadStorage` 探测上传目录可创建且可写，只读/满卷时 DOWN）与 `UploadStorageHealthIndicatorTest` 2 个。
- `RequestIdFilter`：校验入站 `X-Request-Id`（`[A-Za-z0-9._-]{8,64}`，否则生成 32 位 hex），写入 MDC `requestId`、回显响应头；`logging.pattern.correlation: "[%X{requestId:-}] "`。
- `application-prod.yml`：`logging.structured.format.console: ecs`（ECS JSON，`service.name=public-form-portal`、`service.version=1.0.0`，MDC `requestId` 作为顶层字段如 `"requestId":"06cf8ef8…"` 出现在请求日志行）；`server.tomcat.accesslog`（`directory: /dev`、`prefix: stdout`、pattern `'%{X-Request-Id}i %a %t "%r" %s %b %Dus'`）。
- `ActuatorObservabilityHttpTest` 2 个：`healthProbesArePublicWithoutDetailsAndPrometheusNeedsAdmin`（health/探针公开且不泄露细节/组件、prometheus 匿名不可读而管理员可读）、`requestIdIsEchoedOrGeneratedOnEveryResponse`（合法入站 `X-Request-Id` 原样回显，非法/缺失时生成新 ID）。
- 实测（prod 栈，见 [logs/observability-prod-20261229.txt](logs/observability-prod-20261229.txt)）：经 WAF `GET /actuator/health` → HTTP/2 200 `{"groups":["liveness","readiness"],"status":"UP"}`（响应带 `x-request-id`、`x-content-type-options: nosniff`、HSTS、CSP、`X-Frame-Options: DENY`、`Server: nginx`）；匿名 `GET /actuator/prometheus` → 303 `/admin/login`；管理员会话 → 200 `text/plain;version=0.0.4;charset=utf-8`，**476 行**，含 `hikaricp_connections_active{pool="HikariPool-1"} 0.0`、`http_server_requests_seconds_count{…uri="/"} 5`、`jvm_memory_used_bytes{area="heap",id="Eden Space"} 1.4603024E7`；`X-Request-Id: audit-req-0001` 回显并在 access log 首列出现：`audit-req-0001 172.22.0.4 [29/Dec/2026:09:33:42 +0000] "GET / HTTP/1.1" 200 1741 681762us`；app 日志 29 条 ECS JSON 行，示例 `{"@timestamp":"2026-12-29T09:32:41.871439428Z","log":{"level":"INFO","logger":"com.jack.publicform.PublicFormPortalApplication"},"process":{"pid":1,"thread":{"name":"main"}},"service":{"name":"public-form-portal","version":"1.0.0"},"message":"Starting PublicFormPortalApplication v1.0.0 using Java 25.0.5.1 with PID 1 (/app/app.jar started by portal in /app)","tags":["COMMONS-LOGGING"],"ecs":{"version":"8.11"}}`。

## 4. P3 安全补强

- **限流存储可插拔**：`RateLimitStore` 接口 + `InMemoryRateLimitStore`（默认，原行为不变）+ `RedisRateLimitStore`（ZSET 滑动窗口 Lua 脚本，`portal:ratelimit:` 前缀，服务端原子执行，时钟由调用方注入）；`portal.security.rate-limit-store=${PORTAL_RATE_LIMIT_STORE:memory}`，`SecurityConfig` 按值选择，`redis` 模式缺少可用连接配置时启动失败，非法值报错。`RateLimitFilter`/`RateLimitService` 上层接口不变。
- **孤儿上传清理**：`UploadCleanupService`（`@Scheduled(cron = "${portal.upload.cleanup-cron:0 30 3 * * *}")`）扫描 `portal.upload.dir`，仅删除命名匹配 `FormPatterns.UPLOAD_FILE_PATTERN`、未被任何表单 `schema_json` 引用、`mtime` 早于 `orphan-retention`（默认 24h）的普通文件；`cleanup-enabled` 开关；删除数 >0 时 INFO 日志。`UploadCleanupServiceTest` 3 个：`deletesOnlyOldUnreferencedUploads`（只删旧且未被引用的上传文件）、`scheduledCleanupDelegatesToTheSameLogic`（定时入口走同一逻辑）、`disabledCleanupAndMissingDirectoryAreNoOps`（关闭开关或目录不存在时安全返回 0）。
- **管理员密码轮换**：`AdminAccountInitializer` 启动时比较 `PORTAL_ADMIN_PASSWORD`/显示名，不一致即重新 BCrypt 并更新同一账号（幂等、不重复建号）；`AdminPasswordRotationTest` 1 个。
- `PasswordPolicyTest` 3 个、`SecurityStartupValidatorTest` 4 个（覆盖 prod 要求 PostgreSQL、密钥/密码/CSRF 严格项）。
- P3 首跑 `mvn -B -o test`：**Tests run: 168, Failures: 3, Errors: 0**（`ActuatorObservabilityHttpTest.healthProbesArePublicWithoutDetailsAndPrometheusNeedsAdmin` 1 个——探针端点期望 200 的实际状态不符；`UploadCleanupServiceTest.scheduledCleanupDelegatesToTheSameLogic` 与 `deletesOnlyOldUnreferencedUploads` 2 个——文件时间/清理计数断言不符；修正测试夹具与配置后重跑全绿），过程记录 [logs/mvn-test-p3-first-run-20261229.log](logs/mvn-test-p3-first-run-20261229.log)；修复后 `mvn -B -o verify`：Tests run: **168**, Failures: 0, Errors: 0；JaCoCo met；SpotBugs 0；BUILD SUCCESS（01:46 min）——[logs/mvn-verify-p3-20261229.log](logs/mvn-verify-p3-20261229.log)。

## 5. P4 结构与收尾

### 5.1 后端拆分与前端 ES 模块

- `FormSchemaValidator` 拆分为 `FormSchemaValidator`（入口与整体编排）+ `SchemaTexts`（文本长度/空白校验与文案）+ `FieldValidator`（字段定义）+ `LayoutValidator`（布局引用/结构/数量限制），校验异常仍为 `SchemaValidationException`；`FormSchemaValidatorTest` 22 个行为与文案保持不变。
- 前端运行时零构建：`static/js/builder.js` 拆为原生 ES 模块 `static/js/builder/{main,actions,views,model,labels,store,i18n}.js`（`import`/`export`），`portal.js`（共享 `t()`/Cookie/XSRF 请求）与 `admin.js` 保留；`MessageBundleTest` 递归扫描 `static/js/**` 校验 `t('…')` 键存在（三语键集合/占位符一致不变）。
- 新增 ESLint 10 flat config（`eslint.config.mjs`，浏览器 + ES modules globals）；`npm run lint` → 0 error / 0 warning（[logs/eslint-20261229.log](logs/eslint-20261229.log)）。

### 5.2 可访问性（axe-core）修复

脚本 `scripts/e2e/a11y-audit.cjs`（`@axe-core/playwright`，tags `wcag2a, wcag2aa, wcag21a, wcag21aa, best-practice`，critical/serious 即失败）与 `scripts/e2e/lib.cjs` 入库（`npm run e2e:a11y` / `npm run e2e:flow`）。审计 20 个页面：公开门户（zh/en）、公开表单（zh/en/ja）、提交成功页、已关闭页、404 页、登录页（zh/en/ja）、后台仪表盘/表单列表/新建构建器/编辑构建器/提交列表/提交详情/审计（zh，另表单列表 en、审计 ja）。

| 指标 | 修复前（基线） | 修复后（本地 + 经 WAF） |
| --- | --- | --- |
| 页面数 | 20 | 20 |
| 违规规则 | 17 | **0** |
| 违规节点 | 39 | **0** |
| critical+serious 规则 | 12 | **0** |
| blockers（脚本追踪） | 2（404 预期拒绝未标记） | **0** |
| 退出码 | 非零 | 0 |

基线明细（[logs/a11y-baseline-before-fix-20261229.json](logs/a11y-baseline-before-fix-20261229.json)）：`heading-order` moderate 4 节点（预览子标题 `h3` 紧跟在 `h1` 后）；`color-contrast` serious 10（后台导航激活项白字在 `--primary` `#ca2420` 上、`--muted #667085` 在 `#fbefee` 上等）；`aria-allowed-role` minor 18（`li[role=button]`）；`label` critical 4（预览控件无关联 label）；`select-name` critical 1（预览 select 无名称）；`list` serious 2（`ul` 直接含 `div`/结构异常）。

修复内容：
- `builder/views.js` + `app.css`：结构树项由 `li[role=button][tabindex]` 改为 `li.layout-item > button.layout-item-btn`（`aria-current="true"` 标记选中；SECTION 的子列表 `ul.layout-children` 嵌套在父 `li` 内，`li.layout-child` 递归）；`.layout-item` 恢复为纯卡片容器，`.layout-item-btn` 全宽透明按钮、`:focus-visible` 2px 主色轮廓。
- `builder/views.js`：预览字段 `id="pv_<n>"`（模块级 `previewSeq`，每次 `renderPreview` 归零）并与 `label[for]` 关联（TEXT/TEXTAREA/SELECT 及单值 input；RADIO/CHECKBOX/CONSENT 组不设 `for`，沿用 `role="radiogroup"`/`role="group"` `aria-label`）；预览子标题 `h3` → `h2`（`form-fields.html` 同步改为 `<h2 class="pf-subheading">`，`LayoutThemeFlowTest` 断言同步更新）。
- `app.css`：`.admin-nav a.active` 背景改 `var(--primary-hover)`（`#a51d1a`，白字对比度 7.56:1）；`--muted` 由 `#667085` 改为 `#5b6472`（在 `--primary-soft #fbefee` 上 5.33:1）。
- `a11y-audit.cjs`：`/f/no-such-form-a11y` 404 预期拒绝在审计前设置 `tracker.expectRejection = true`（审计后 250ms 复位）。

修复后实测：本地（`http://127.0.0.1:18081`，新 H2 库）与经 WAF（prod 栈 `https://localhost:18443`，seeded form `2dd6b4fd-91c4-4f19-967e-45823de90e03`、提交参考编号 `KFJMQJ379E`、详情 `cc9fab14-6d7c-4325-b4b6-3ef95ba59327`）均 `{"pages":20,"violationRules":0,"violationNodes":0,"blockingRules":0,"byRule":{}}`、0 blockers、exit 0——[logs/a11y-audit-20261229.json](logs/a11y-audit-20261229.json)、[logs/a11y-audit-20261229.log](logs/a11y-audit-20261229.log)。

### 5.3 浏览器黄金路径 E2E（`flow-e2e.cjs`）

`scripts/e2e/flow-e2e.cjs`（`npm run e2e:flow`，slug `flow-<base36 时间戳+随机>` 可重复执行）单脚本跑通：管理员登录 → `/admin/forms/new` 建表（标题「春季亲子运动会报名」、slug、描述、提交按钮、成功文案、主题 FOREST；子标题「基本信息」；TEXT `child_name` 必填、EMAIL `parent_email` 必填、SELECT `grade` 选项 幼儿园/小学/初中 必填；分隔线；图片块真实 multipart 上传 201，预览 `src` 匹配 `^/uploads/[0-9a-f-]+\.png$`；分组「补充信息」+ 说明，内含 TEXTAREA `notes`；重选分组后加顶层 CONSENT `consent`）→ 结构树断言（8 个顶层 `li.layout-item`、9 个 `button.layout-item-btn`、1 个 `ul.layout-children > li.layout-child`、字段计数 5、预览 1 个 `h2.pf-subheading`、分组内 1 个 `.pf-field`、4 个 `label.pf-label[for]`、1 个 `figure.pf-image img`；手机/桌面预览切换 `#preview-stage.is-mobile`）→ 保存草稿（跳转 `/admin/forms/<uuid>/edit`，状态「草稿」，slug 保留，`#btn-publish` 可见、`#btn-public` 隐藏、`#btn-submissions` 可见，刷新后 8 顶层/1 子项保持）→ 发布（「已发布」，`#btn-public` href `/f/<slug>`，`#btn-close` 可见）→ 匿名 390×844 视口打开 `?lang=zh`（200；`h1`=标题；`article.form-card[data-theme="forest"]`；`h2.pf-subheading`；`img[alt="孩子们在操场上参加运动会"]`；填写 王小明 / parent@example.com / 小学 / 希望参加下午场次。 / 勾选 consent，等待 1800ms 提交）→ 成功页 `/f/<slug>/done?ref=`（`h1`=提交成功、`.success-msg`、`.ref-box code` 匹配 `^[A-Z0-9]{6,}$` 且与 URL `ref` 一致）→ 后台提交列表（200、含参考编号、1 行）→ 提交详情（含参考编号/王小明/parent@example.com/小学/备注/「孩子姓名」标签）→ `GET /admin/forms/<id>/export.csv`（200、`text/csv`、374 字节、含参考编号与答案）→ 关闭（确认对话框，状态「已关闭」，公开页 200 含「该表单已停止收集」且无 `#f_child_name`）→ 重新开放（「已发布」，公开页恢复 `#f_child_name`）。

| 运行 | 结果 | 读数 |
| --- | --- | --- |
| 经 WAF（prod 栈 `https://localhost:18443`） | **checks 54 / passed 54 / blockers 0 / warnings 0**，exit 0 | slug `flow-my8ifbptwyj8`、formId `b38bf0a8-275a-4f73-873c-1e8197e9e5a4`、reference `CJTD66BRS4`、detail `657f46b6-9d66-4328-b3d0-8eab1d32f536`、csvBytes 374——[logs/flow-e2e-20261229.json](logs/flow-e2e-20261229.json)、[logs/flow-e2e-20261229.log](logs/flow-e2e-20261229.log) |
| 本地 jar（`http://127.0.0.1:18081`，临时 H2） | 全通过（54/54，0 blockers） | slug `flow-my8i62uuqw89`、reference `BT6D43Y8VW` |

（首跑失败一次：CONSENT 由 `addField` 未显式填 `#f-key` 时自动生成 `consent_5`，脚本改为显式填写 `consent` 后 54/54 通过。）

### 5.4 Docker 加固与 prod 栈

- `deploy/Dockerfile` 改为多阶段：`ARG JRE_IMAGE=eclipse-temurin:25-jre@sha256:4ed132f6832e9804b123e89a849a7b4502756ae64a4ee08ebab939d9d5d0a9fa`；`java -Djarmode=tools -jar app.jar extract --layers` 提取分层后分别 `COPY --chown=portal:portal` `dependencies/`、`spring-boot-loader/`、`snapshot-dependencies/`、`application/`；非 root 用户 `10001:10001`、`/app/data` 归属 portal；OCI labels（title / description / version 1.0.0）；`EXPOSE 8080`；`ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -Djava.io.tmpdir=/tmp"`；`ENTRYPOINT ["java", "-jar", "app.jar"]`。
- 排障记录：首次重建后 app 反复 unhealthy，日志 `Could not find or load main class org.springframework.boot.loader.launch.JarLauncher`。根因：Spring Boot 4.2 `tools extract --layers` 产物是 thin 布局（`application/<name>.jar` 带 `Main-Class: com.jack.publicform.PublicFormPortalApplication` 与指向 `lib/…` 的 `Class-Path` 清单；`dependencies/lib/` 共 101 个 jar；`spring-boot-loader/`、`snapshot-dependencies/` 为空，不存在 loader 类）。本地 `/tmp/pfp-thin`（`app.jar` + 软链 `lib/`）用 `java -jar app.jar --server.port=18099` 验证 `/actuator/health` UP 后，将 ENTRYPOINT 改为 `["java","-jar","app.jar"]` 并加注释；重建后 db/app/waf 全部 healthy。
- `.dockerignore` 追加 `docs/`、`scripts/`；`pom.xml` 版本 0.1.0 → **1.0.0**（jar 52,305,602 字节）。
- `docker compose ... ps`（[logs/compose-prod-20261229.txt](logs/compose-prod-20261229.txt)）：`public-form-portal-app-1` `public-form-portal:1.0.0` `"java -jar app.jar"` **healthy**（`ReadonlyRootfs=true`、`Tmpfs={"/tmp":"rw,noexec,nosuid,size=128m"}`、`User=10001:10001`、`Memory=805306368`、`NanoCpus=1500000000`、`RestartPolicy=unless-stopped`、`LogConfig=json-file {"max-file":"3","max-size":"10m"}`；镜像 597MB；labels `org.opencontainers.image.title=public-form-portal`、`version=1.0.0`）；`public-form-portal-db-1` `postgres:15@sha256:868b5ee…1ccd` **healthy**；`public-form-portal-waf-1` `docker.1ms.run/owasp/modsecurity-crs:nginx@sha256:b27e1333…f81f` **healthy**（`0.0.0.0:18080->8080`、`0.0.0.0:18443->8443`）。
- Flyway（prod 启动日志）：`Migrating schema "public" to version "1 - baseline"`、`Successfully applied 1 migration`；PostgreSQL 表 `admin_user audit_log flyway_schema_history form_def form_submission`。
- 同一 prod 栈 WAF 冒烟 `./deploy/waf-smoke.sh`（经 `https://localhost:18443`）：**PASS=52 FAIL=0**，exit 0；form_id `cafdfe1f-1108-4eee-a1c5-fcfecc16103d`、slug `waf-smoke-1798536828`、refs `F3SHPN2C3Y,BRKS3FQJJN,Q8AGN4XV7X`——[logs/waf-smoke-prod-20261229.txt](logs/waf-smoke-prod-20261229.txt)。

### 5.5 文档与证据

- `README.md` 全面同步 1.0.0（技术栈、三服务架构、PostgreSQL/Flyway、Docker 加固、环境变量表、可观测性/限流/孤儿清理安全设计、路由表、数据模型、168 测试基线、a11y、flow-e2e、prod 读数、已知限制、目录结构）。
- 新建 `docs/RUNBOOK.md`：拓扑与数据位置、首次部署与升级、密钥/密码轮换（管理员密码、应用密钥、DB 口令 `ALTER USER`、TLS）、备份恢复（`pg_dump -Fc` + `portal-data` 卷 tar）、Flyway 规范、可观测性（health/prometheus/ECS/access log/X-Request-Id、抓取注意）、限流与反自动化（memory/redis、Redis 故障 fail-closed）、上传与孤儿清理、受信代理与真实 IP、WAF 运维、故障排查表、E2E 用法。
- 归档日志至 `docs/evidence/logs/*20261229*`（见下表）；`package.json` 增加 `e2e:a11y` / `e2e:flow` scripts。

## 6. 最终回归读数（2026-12-29）

| 验证 | 命令 | 读数 | 证据 |
| --- | --- | --- | --- |
| 后端全量 | `mvn -B -o clean verify` | Tests run: **168**, Failures: 0, Errors: 0, Skipped: 0（32 类）；`All coverage checks have been met.`；`BugInstance size is 0`；`BUILD SUCCESS`（01:52 min） | [logs/mvn-verify-p4-20261229.log](logs/mvn-verify-p4-20261229.log)、[logs/surefire-summary-p4-20261229.txt](logs/surefire-summary-p4-20261229.txt) |
| 前端 lint | `npm run lint` | 0 error / 0 warning（exit 0） | [logs/eslint-20261229.log](logs/eslint-20261229.log) |
| WAF 冒烟（PG prod 栈） | `./deploy/waf-smoke.sh`（BASE=https://localhost:18443） | PASS=52 FAIL=0（exit 0） | [logs/waf-smoke-prod-20261229.txt](logs/waf-smoke-prod-20261229.txt) |
| axe 可访问性（经 WAF） | `BASE=https://localhost:18443 OUT=… npm run e2e:a11y` | 20 页，violationRules 0，violationNodes 0，blockingRules 0，blockers 0（exit 0）；修复前基线 17 规则/39 节点/12 blocking | [logs/a11y-audit-20261229.json](logs/a11y-audit-20261229.json)、[logs/a11y-audit-20261229.log](logs/a11y-audit-20261229.log)、[logs/a11y-baseline-before-fix-20261229.json](logs/a11y-baseline-before-fix-20261229.json) |
| 黄金路径 E2E（经 WAF） | `BASE=https://localhost:18443 OUT=… npm run e2e:flow` | checks 54 / passed 54 / blockers 0 / warnings 0（exit 0），csvBytes 374 | [logs/flow-e2e-20261229.json](logs/flow-e2e-20261229.json)、[logs/flow-e2e-20261229.log](logs/flow-e2e-20261229.log) |
| prod 栈状态 | `docker compose ... ps` + `docker inspect` | app / db / waf 三服务 healthy，加固项与 OCI labels 见 5.4 | [logs/compose-prod-20261229.txt](logs/compose-prod-20261229.txt) |
| 可观测性实测 | 经 WAF curl health/prometheus + request-id | health 200 `status UP`；匿名 prometheus 303，管理员 476 行；request-id 贯穿响应头/access log；ECS JSON 含顶层 requestId | [logs/observability-prod-20261229.txt](logs/observability-prod-20261229.txt) |

各阶段构建日志：[logs/mvn-verify-baseline-p0-20261229.log](logs/mvn-verify-baseline-p0-20261229.log)（142 tests + 39 BugInstance + BUILD FAILURE）、[logs/mvn-spotbugs-after-p0-20261229.log](logs/mvn-spotbugs-after-p0-20261229.log)（0）、[logs/mvn-verify-p1-20261229.log](logs/mvn-verify-p1-20261229.log)（149 tests）、[logs/mvn-test-p3-first-run-20261229.log](logs/mvn-test-p3-first-run-20261229.log)（168 tests / 3 failures）、[logs/mvn-verify-p3-20261229.log](logs/mvn-verify-p3-20261229.log)（168 tests）、[logs/mvn-verify-p4-20261229.log](logs/mvn-verify-p4-20261229.log)（168 tests）。

## 7. 复现命令

```bash
cd /Users/jack/source/playground/parent-public-form-portal

# 1) 全量门禁（测试 + JaCoCo + SpotBugs）与镜像
mvn -B -o clean verify

# 2) 生产栈（需要含 PORTAL_* 与 WAF_* 的 env 文件；本机使用 /tmp/pfp-smoke/waf.env，权限 600，值不打印）
docker compose -f deploy/docker-compose.yml --env-file <waf.env> up -d --build
docker compose -f deploy/docker-compose.yml --env-file <waf.env> ps

# 3) WAF 冒烟（52 项）
set -a && . <waf.env> && set +a
ADMIN_PASS="$PORTAL_ADMIN_PASSWORD" APP_SECRET="$PORTAL_APP_SECRET" \
  BASE="https://localhost:${WAF_HTTPS_PORT:-8443}" HTTP_BASE="http://localhost:${WAF_HTTP_PORT:-8080}" \
  ./deploy/waf-smoke.sh

# 4) 前端 lint 与浏览器 E2E（脚本读取 BASE / ADMIN_USER / ADMIN_PASS / OUT / 可选 CHROMIUM_EXEC）
npm run lint
set -a && . <waf.env> && set +a
BASE="https://localhost:${WAF_HTTPS_PORT}" ADMIN_USER="$PORTAL_ADMIN_USERNAME" ADMIN_PASS="$PORTAL_ADMIN_PASSWORD" \
  OUT=docs/evidence/logs/a11y-audit-$(date +%Y%m%d).json npm run e2e:a11y    # 固定 slug，重跑需新库
BASE="https://localhost:${WAF_HTTPS_PORT}" ADMIN_USER="$PORTAL_ADMIN_USERNAME" ADMIN_PASS="$PORTAL_ADMIN_PASSWORD" \
  OUT=docs/evidence/logs/flow-e2e-$(date +%Y%m%d).json npm run e2e:flow     # 随机 slug，可重复
```

## 8. 环境说明与限制

- 本机无 `deploy/.env`：使用权限 600 的临时 env 文件（含 `PORTAL_*`、`WAF_*`，值为非默认强随机串；未打印、未入库）经 `--env-file` 传入；监听 `18443/18080` 的 prod 栈在本轮结束后保持运行；本地验证用临时 jar（18081，`/tmp/pfp-p4` 与 `/tmp/pfp-p4-fix`）已停止。
- 本机 Playwright 1.60 期望的 Chromium 版本与缓存（1169）不一致，E2E 通过 `CHROMIUM_EXEC=/Users/jack/Library/Caches/ms-playwright/chromium_headless_shell-1169/chrome-mac/headless_shell` 运行；`a11y-audit.cjs` 对同一数据库非幂等，重跑需新的 H2/PostgreSQL 库；`flow-e2e.cjs` 可重复执行。
- 旧 POC 的 H2 数据不迁移到 PostgreSQL，也不提供迁移工具（若原 `portal-data` 卷仍在，其中的 `portal.mv.db` 不再被 pg 模式使用）；`public-form-portal:0.1.0` 旧镜像保留未删。
- `RedisRateLimitStore` 的 `EI_EXPOSE_REP2` 通过 `config/spotbugs-exclude.xml` 排除（Spring 注入的共享 `StringRedisTemplate` bean 属预期持有），其余 SpotBugs 发现全部在代码层修复。
- 多实例（水平扩展）不在本轮验证范围：代码支持 `PORTAL_RATE_LIMIT_STORE=redis`（含 Redis 不可用 fail-closed）与共享上传卷，但未在 compose 中实测多副本。

# 2026-12-30 分步表单（向导）功能

## 1. 范围与结果总览

| 阶段 | 结果 | 证据 |
| --- | --- | --- |
| 全量门禁 `mvn -B -o clean verify` | **173 tests / 33 classes / 0 failures / 0 errors / 6 skipped**（2 个 Testcontainers 测试类无 Docker 自动跳过）；JaCoCo `All coverage checks have been met.`；SpotBugs 0 BugInstance / 0 error；`BUILD SUCCESS`；jar `target/public-form-portal-1.0.0.jar` 52,313,401 字节 sha256 `83d8898c3d6d072c25e6ea346d99f160a7c54985335801a44102c2eaa802d02e` | [logs/surefire-summary-steps-20261230.txt](logs/surefire-summary-steps-20261230.txt)、[logs/mvn-verify-steps-20261230.log](logs/mvn-verify-steps-20261230.log) |
| ESLint `npm run lint` | 0 error / 0 warning（`EXIT=0`）；`node --check src/main/resources/static/js/form.js` 通过 | [logs/eslint-20261230.log](logs/eslint-20261230.log) |
| 分步表单浏览器 E2E `scripts/e2e/wizard-e2e.cjs` | **76/76 checks / 0 blockers / 0 warnings** | [logs/wizard-e2e-result-20261230.json](logs/wizard-e2e-result-20261230.json)、[logs/wizard-e2e-run-20261230.log](logs/wizard-e2e-run-20261230.log)、截图 `screenshots/wizard-01…08` |
| 黄金路径回归 `scripts/e2e/flow-e2e.cjs` | **54/54 checks / 0 blockers / 0 warnings** | [logs/flow-e2e-20261230.json](logs/flow-e2e-20261230.json)、[logs/flow-e2e-20261230.log](logs/flow-e2e-20261230.log) |
| 可访问性审计 `scripts/e2e/a11y-audit.cjs`（20 → 25 页） | **25 页 0 违规规则 / 0 节点 / 0 blocking**，exit 0；预期拒绝 2 = 不存在表单 404 页请求 1 + 其浏览器 console 404 提示 1 | [logs/a11y-audit-20261230.json](logs/a11y-audit-20261230.json)、[logs/a11y-audit-20261230.log](logs/a11y-audit-20261230.log) |
| 本地 jar 运行日志 | 0 条 `ERROR`/`Exception`（`/tmp/pfp-wizard-e2e/app.log`，临时目录；运行后本地 jar 已停止） | — |

需求来源：两张 Nomura 活动页（nomura-tech-ski-summit-questionnaire、gbn-wilg-panel-event）的多步骤报名/问卷向导。本轮实现：带编号的步骤条（当前/已完成/确认状态）、每步「下一步：<下一步标题>」/「上一步」、逐步必填校验与错误高亮、审核步汇总、确认步、打印页面、无 JS 降级与打印样式；并与门户现有主题/三段语言/构建器实时预览保持一致。

## 2. 实现摘要

- **模型与校验**：`LayoutBlockKind` 新增 `STEP`；`LayoutBlock` 增加 `title` / `description` / `blocks`（步骤内可放 FIELD、SECTION、SUBHEADING、DIVIDER、IMAGE）；`FormSchema.stepped()`（首个有效块为 STEP）；`LayoutValidator` 处理 STEP（只能顶层、递归计数、分组不嵌套分组、步骤内不可再嵌套步骤、至少 1 个元素、标题 ≤ 60 / 说明 ≤ 300、每表单 ≤ 6 步）；`FormSchemaValidator` 顶层 STEP 与其他元素混用报 `schema.stepsMixed`（「分步表单的顶层只能包含步骤，不能与其他布局元素混用」），步骤数计入 80 个布局元素总限。
- **公开表单模板**（`templates/form.html`、`form-fields.html`）：`<form class="pf-form pf-wizard">`；`nav.pf-steps-nav > ol.pf-steps > li.pf-step[data-step-index]`（步骤 0..N-1，审核指示项 `li.pf-step.pf-ind-review` 索引 N，确认指示项 `li.pf-step.pf-ind-confirm` 索引 N+1，首项 `is-current` + `aria-current="step"`）；`section.pf-step-panel[data-step-index][aria-labelledby]` 内含 `h2.pf-step-title[id=pf_step_i][tabindex=-1]`、可选 `.pf-step-desc`、`.pf-grid`、`.pf-step-actions`（back `data-wizard-back` / next `data-wizard-next`，文案「下一步：<下一步标题>」/「下一步：审核」）；审核面板 `section.pf-step-panel.pf-step-review[data-step-index=N] hidden`（`#pf_step_review`、`#pf-review`、`#pf-review-empty`、上一步 + 提交按钮）；兜底 `.pf-actions.pf-actions-fallback`；页头「打印页面」`.pf-print[data-pf-print]`；`data-i18n` 含 `fieldRequired`/`listSeparator`/`consented`；加载 `/js/form.js`（`defer`）；无内联样式/脚本。
- **确认页**（`templates/submitted.html`）：仅分步表单渲染 `nav.pf-steps-nav > ol.pf-steps.pf-steps-done`（各步与审核 `is-complete` + ✓，确认 `is-current aria-current="step"` 编号 N+2）；`.done-actions` 增加「打印页面」。
- **前端向导**（`static/js/form.js`，零依赖 IIFE）：为 `<html>` 加 `js` 类；全局绑定 `[data-pf-print]` → `window.print()`；取 `form.pf-wizard`、`.pf-step-panel.pf-step-review`（`reviewIndex < 1` 直接返回）；初始步骤为首个含 `.pf-field.has-error` 的服务端回显步骤，否则 0；`setIndicator` 切换 `is-complete`（数字变 ✓）/`is-current`/`aria-current="step"` 并复位编号；`show(index, focus)` 切换 `panel.hidden` 并聚焦当前步骤标题；`validatePanel` 按 `data-field-type` 校验 `data-required="true"` 字段（RADIO/CHECKBOX 任一选中、CONSENT 勾选、SELECT 非空、其余 trim 非空），`markInvalid` 加 `.has-error`、所有控件 `aria-invalid="true"`、追加 `p.pf-error[data-client-error]`（`t('fieldRequired')`）并聚焦首个错误控件，`input`/`change` 时清除该字段错误；点击 `data-wizard-next`/`data-wizard-back` 前进/后退，`submit` 在非审核步被拦截并尝试前进；`buildReview` 用 DOM API + `textContent` 按步骤分组生成 `section.pf-review-group > h3.pf-review-title + dl.pf-review-list > div.pf-review-row(.is-even) > dt + dd`（CHECKBOX 以 `t('listSeparator')` 连接，CONSENT 显示 `t('consented')`，空步骤跳过，`#pf-review-empty` 相应隐藏）。
- **构建器**（`static/js/builder/{main,actions,views,model,labels}.js`）：新增「步骤」按钮 `#btn-add-step` 与步骤编辑表单 `#step-form`（`#step-title` maxlength 60、`#step-desc`）；`appendBlock` 将新字段放入选中的步骤或最后一个步骤、在选中步骤后插入新步骤、顶层已有非步骤元素时 `addStep` 以 `#builder-alert` 提示 `stepNeedsEmptyLayout`；结构树步骤行 `▤ 步骤 · N 项内容`、删除确认 `confirmDeleteStep`、预览渲染 `section.pf-step-panel > h2.pf-step-title` + 说明 + `.pf-grid`（空步骤占位 `.preview-step-empty`）；`toApiLayout` 输出 SECTION/STEP 嵌套 JSON。
- **样式**（`static/css/app.css`）：步骤条（`.pf-steps`、`.pf-step`、`.pf-step-num`、`.pf-step-label`、`.is-current`、`.is-complete`、`.pf-steps-done`）、面板标题（`.pf-step-title::before` 竖条、`:focus-visible` 轮廓）、`.pf-step-actions`（默认隐藏，`html.js` 下 flex，主按钮右对齐）、`html:not(.js) .pf-steps-nav, html:not(.js) .pf-step-review{display:none!important}`、`html.js .pf-wizard .pf-actions-fallback{display:none}`、审核分组/列表/条纹行（`.pf-review-row.is-even` `--surface-2`）、`.pf-print` 默认隐藏/`html.js` 显示、≤720px 步骤条 `flex: 1 1 calc(50% - 3px)` 两行排布、`@media print` 隐藏步骤条/分步按钮/兜底按钮/审核面板并强制 `.pf-step-panel[hidden]{display:block!important}`。
- **文案**：`messages.properties` / `messages_en.properties` / `messages_ja.properties` 与 `PageI18n` `JS_KEYS` 新增 `form.stepsLabel / stepReview / stepConfirm / back / continueTo / reviewHint / reviewEmpty / printPage`（en：Form steps / Review / Confirmation / Back / Continue to: {0} / Print page 等）与 `js.fieldRequired / listSeparator / consented / childCount / layoutKindStep / unnamedStep / deleteStep / stepNeedsEmptyLayout / confirmDeleteStep / defaultStep`；`MessageBundleTest` 三语键与占位符一致通过。
- **测试**：`FormSchemaValidatorTest` +2（共 24）；新增 `SteppedFormFlowTest` 3 个（向导存储与渲染、普通表单不渲染向导、步骤文本 XSS 转义与构建器步骤控件）；`a11y-audit.cjs` 新增分步表单（种子 `a11y-stepped-form`）与分步构建器审计页共 5 页（20 → 25）。

## 3. 浏览器 E2E 捕获的缺陷与修复（指标项类名冲突）

- **现象**：wizard E2E 首轮构建器部分全部通过；进入已发布的分步公开页后步骤条渲染正常，但「仅第一个面板可见」检查失败——面板 1 仍可见，且页面无任何 console error / pageerror，`html.js` 已添加、`form.js` 200 且与源码一致。
- **根因**：`form.html` 步骤条「审核」指示项 `<li class="pf-step pf-step-review" data-step-index="N">` 与审核面板 `<section class="pf-step-panel pf-step-review">` 共用类名 `pf-step-review`。在 `form.pf-wizard` 内文档顺序上指示项 `<li>` 先于审核面板，`form.js` 的 `form.querySelector('.pf-step-review')` 命中的是 `<li>`，`panels.indexOf(li) === -1` → `reviewIndex < 1` → 向导初始化提前返回（单测只断言静态标记中存在 `hidden` 审核面板与 `data-wizard-next` 等，不执行 JS，故未捕获）。
- **修复**：
  - `src/main/resources/templates/form.html`：指示项纯标记类改为 `pf-ind-review` / `pf-ind-confirm`（原类名未被 CSS/JS 使用；`html:not(.js) .pf-step-review` 与打印规则继续只作用于审核面板）。
  - `src/main/resources/static/js/form.js`：`var reviewPanel = form.querySelector('.pf-step-panel.pf-step-review');`。
  - `src/test/java/com/jack/publicform/web/SteppedFormFlowTest.java`：新增断言——公开页包含 `class="pf-step pf-ind-review"`、`class="pf-step pf-ind-confirm"`，且不含 `pf-step pf-step-review` / `pf-step pf-step-confirm`。
- **复测**：`mvn -B -o clean verify` → 173 tests 全绿（[logs/mvn-verify-steps-20261230.log](logs/mvn-verify-steps-20261230.log)）；wizard-e2e **76/76**；flow-e2e **54/54**；a11y **25 页 0 违规规则**。

## 4. 浏览器 E2E 读数（wizard-e2e，2026-12-30）

- 环境：`target/public-form-portal-1.0.0.jar` 本地启动于 `http://127.0.0.1:18081`，`SPRING_DATASOURCE_URL=jdbc:h2:file:/tmp/pfp-wizard-e2e/db/portal;DB_CLOSE_ON_EXIT=FALSE`（新库）、`PORTAL_UPLOAD_DIR=/tmp/pfp-wizard-e2e/uploads`；Playwright 1.60 + Chromium Headless Shell 136（无头），桌面视口 1440×1000，手机视口 390×844，另建 `javaScriptEnabled:false` 上下文；开发默认账号见 README。
- 产物：`formId=20ae8075-937d-492b-a821-d6a152e4ace1`、`slug=wizard-my9jcobphmv7`、`reference=8XT3NBVZZH`、提交详情 `/admin/submissions/c3039254-8c9b-4790-8fea-80f891c5d399`。
- 关键读数（76 项检查全部通过）：
  - 构建器：`#btn-add-step` 守卫拦截顶层混用（`#builder-alert` 含「分步表单的顶层只能包含步骤」，结构树不变）；步骤行 `["步骤 · 2 项内容","步骤 · 2 项内容"]`；`#field-count`「5 个字段」；结构树 2 个顶层步骤 / 6 个 `li.layout-child`（步骤直接子项 4）；删除临时步骤确认框文案 `确定删除步骤“临时步骤”及其内部所有内容吗？`；保存后刷新回读 2 步 + 6 子项、步骤标题/说明保留；发布状态「已发布」、公开链接 `/f/wizard-my9jcobphmv7`。
  - 公开向导（桌面）：步骤条 4 项 `参会信息|参会选择|审核|确认` 编号 `1|2|3|4`；首项 `is-current` + `aria-current="step"`；仅面板 0 可见；按钮文案「下一步：参会选择」「下一步：审核」；兜底提交隐藏；页头打印按钮点击调用 `window.print()` 1 次。
  - 步骤校验：步骤 1 空提交停留面板 0，`.pf-field.has-error` 2、`p.pf-error[data-client-error]` 文本 `此项为必填项|此项为必填项`、`#f_name`/`#f_email` `aria-invalid="true"`、焦点 `#f_name`；逐步填完后错误清零且 `aria-invalid="false"`。步骤 2 空提交停留面板 1，`has-error` 3、`[aria-invalid="true"]` 5（2 单选 + 2 复选 + 1 同意勾选）；勾选后清零。
  - 切步与回退：前进后步骤 1 指示项 `is-complete` 且编号变 ✓、步骤 2 `aria-current="step"`、焦点 `#pf_step_1`；后退回步骤 1 值保留（`小明` / `ming@example.com`）、指示项复位 `1|2|3|4`、`is-complete` 0。
  - 审核步：2 个 `.pf-review-group` 标题 `参会信息|参会选择`；5 行答案 `[姓名=小明, 邮箱=ming@example.com, 参加场次=上午场, 兴趣方向=参观、讲座, 我已知悉并同意以上信息仅用于本次活动报名=已同意]`；`is-even` 2 行；`#pf-review-empty` 隐藏；提交按钮「提交报名」；从审核返回步骤 2 再前进后审核重建 5 行。
  - 提交与确认页：URL `/f/wizard-my9jcobphmv7/done?ref=8XT3NBVZZH`；`h1`「提交成功」、`.success-msg`「报名成功，感谢您的参与！」；`.pf-steps-done .pf-step` 4 项、`is-complete` 3、当前项「确认」编号 `4`、已完成项编号均为 ✓；确认页打印按钮调用 `window.print()` 1 次。
  - 后台：提交列表 1 行含参考编号；详情含参考编号、小明、ming@example.com、参加场次、上午场、兴趣方向、参观、讲座。
  - 手机（390×844）：无横向溢出；步骤条 4 项分为 2 行（每行 2 项）；进入步骤 2 后仍无溢出。
  - 无 JS：全部步骤面板与 `.pf-actions-fallback` 可见，`.pf-steps-nav`、`.pf-step-actions`、`.pf-step-review`、`.pf-print` 均隐藏；经兜底提交成功到确认页，步骤条 4 项且「确认」为当前。
- 截图（`docs/evidence/screenshots/`）：

| 文件 | 内容 |
| --- | --- |
| `wizard-01-builder-steps.png` | 构建器：结构树两个步骤（含嵌套分组）、步骤编辑器（步骤标题/说明）、实时预览两步向导 |
| `wizard-02-step1-validation.png` | 公开向导步骤 1 必填校验（两个字段 `has-error` 与「此项为必填项」） |
| `wizard-03-step2.png` | 步骤 2：步骤 1 指示项 ✓，分组「场次与兴趣」与同意勾选 |
| `wizard-04-step2-validation.png` | 步骤 2 空提交校验（3 个字段高亮） |
| `wizard-05-review.png` | 审核步：步骤条前 2 项 ✓、「审核」当前，两组共 5 行答案 |
| `wizard-06-confirmation.png` | 确认页：步骤条前 3 项 ✓、「确认」当前，提交成功 + 参考编号 + 打印页面 |
| `wizard-07-mobile-step2.png` | 390×844 手机步骤 2（步骤条 2×2 换行） |
| `wizard-08-nojs-done.png` | 无 JS 兜底提交后的确认页 |

## 5. 复现命令

```bash
cd /Users/jack/source/playground/parent-public-form-portal

# 1) 全量门禁（测试 + JaCoCo + SpotBugs）与 lint
mvn -B -o clean verify
npm run lint

# 2) 打包并本地启动（独立临时 H2 + 独立上传目录 + 端口 18081；开发默认账号 admin / Admin#Dev2026 见 README）
mvn -B -o -DskipTests package
rm -rf /tmp/pfp-wizard-e2e && mkdir -p /tmp/pfp-wizard-e2e/db /tmp/pfp-wizard-e2e/uploads
SPRING_DATASOURCE_URL="jdbc:h2:file:/tmp/pfp-wizard-e2e/db/portal;DB_CLOSE_ON_EXIT=FALSE" \
SERVER_PORT=18081 \
PORTAL_UPLOAD_DIR=/tmp/pfp-wizard-e2e/uploads \
  java -jar target/public-form-portal-1.0.0.jar

# 3) 另开终端运行浏览器 E2E（a11y-audit 固定 slug，对同一数据库不幂等，重跑需新库）
export CHROMIUM_EXEC=/Users/jack/Library/Caches/ms-playwright/chromium_headless_shell-1169/chrome-mac/headless_shell
BASE=http://127.0.0.1:18081 OUT=docs/evidence/logs/wizard-e2e-result-$(date +%Y%m%d).json npm run e2e:wizard
BASE=http://127.0.0.1:18081 OUT=docs/evidence/logs/flow-e2e-$(date +%Y%m%d).json npm run e2e:flow
BASE=http://127.0.0.1:18081 OUT=docs/evidence/logs/a11y-audit-$(date +%Y%m%d).json npm run e2e:a11y
```

## 6. 限制与不在范围

- 未实现（参考的 Nomura 活动页中不属于通用表单构建器的部分）：活动页头元信息（日期/地点/讲者等预先写死的活动抬头）、`.ics` 加入日历、Welcome/Registration 标签页落地页、可重复的「Spouse's Details」同行代填（repeatable group）。
- 步骤条仅展示进度，不可点击跳转；向导为线性「上一步/下一步」，不支持条件跳转、分支或按答案显隐；审核步只读汇总，修改需返回对应步骤。
- 步骤最多 6 个、只能位于顶层且独占顶层（不能与字段/分组等其他顶层元素混用）、每步至少 1 个元素、步骤内不再嵌套步骤；分组仍不支持嵌套分组。
- 分步表单未在 Docker WAF 栈上重跑（2026-12-30 未改动 WAF 配置、接口或请求体；公开提交仍为原有 `POST /f/{slug}`）；WAF 栈上的 52 项冒烟与经 WAF E2E 仍为 2026-12-29 结果。
- 本地验证用 jar（18081）与临时库 `/tmp/pfp-wizard-e2e` 在验证结束后停止/保留为临时目录；仓库改动未提交。

# 2026-12-30 分步表单样式对齐（Nomura 活动向导示例）

反馈：「form 的样式根据截图来看没有完全和示例对齐」。本轮只调整分步向导的视觉样式与指示项交互（不改接口、不改模型/校验），以两张 Nomura 示例页（nomura-tech-ski-summit-questionnaire、gbn-wilg-panel-event，实机 DOM/CSS/JS 读数 + 截图对照）为基准，配色改为门户主题变量并保持 WCAG AA / axe 0。

## 1. 结果总览

| 阶段 | 结果 | 证据 |
| --- | --- | --- |
| 全量门禁 `mvn -B -o clean verify` | **173 tests / 33 classes / 0 failures / 0 errors / 6 skipped**；JaCoCo `All coverage checks have been met.`；SpotBugs 0 BugInstance；`BUILD SUCCESS`（01:56）；jar 52,314,163 字节 sha256 `30f7bca2e25386210e4f42ed74827de6971abb62c003aad16ba5f36d6988d54d` | [logs/mvn-verify-steps-style-20261230.log](logs/mvn-verify-steps-style-20261230.log)、[logs/surefire-summary-steps-style-20261230.txt](logs/surefire-summary-steps-style-20261230.txt) |
| ESLint `npm run lint` | 0 error / 0 warning，`EXIT=0` | [logs/eslint-20261230.log](logs/eslint-20261230.log) |
| 分步表单 E2E `wizard-e2e.cjs` | **85/85 checks / 0 blockers / 0 warnings**（0 console error / 0 warning / 0 pageerror / 0 失败请求） | [logs/wizard-e2e-result-20261230.json](logs/wizard-e2e-result-20261230.json)、[logs/wizard-e2e-run-20261230.log](logs/wizard-e2e-run-20261230.log)、截图 `screenshots/wizard-01…08` |
| 黄金路径回归 `flow-e2e.cjs` | **54/54 checks / 0 blockers / 0 warnings** | [logs/flow-e2e-20261230.json](logs/flow-e2e-20261230.json)、[logs/flow-e2e-20261230.log](logs/flow-e2e-20261230.log) |
| 可访问性审计 `a11y-audit.cjs` | **25 页 0 违规规则 / 0 节点 / 0 blocking**，exit 0 | [logs/a11y-audit-20261230.json](logs/a11y-audit-20261230.json)、[logs/a11y-audit-20261230.log](logs/a11y-audit-20261230.log) |

## 2. 对齐内容（示例读数 → 门户实现）

| 部位 | 示例（Nomura） | 本轮实现（配色改为主题变量 + AA 安全色） |
| --- | --- | --- |
| 步骤条容器 | 浅灰底 `#eeeeee`，扁平标签页逐项相邻 | `.pf-steps` flex、1px 间隙、轨道 `#eef1f4` |
| 步骤项 | 无圆角、底部 5px 色条、大号序号 `strong` 26px + 12px 粗体标签 | `.pf-step` 无圆角、`padding:4px 12px 4px 10px`、`border-bottom:5px solid`、`.pf-step-num` 1.625rem/700 |
| 当前项 | 浅粉底 `#f7cfce` + 红条 `#cc0000` + 黑字 | `--primary-soft`（默认 `#fbefee`）+ `--primary` 条（默认 `#ca2420`）+ `--text`（`#101828`，15.79:1）；其余主题自动随 `data-theme` |
| 已完成项 | 深灰底 `#848484` + 深条 `#474747` + 浅色下划线标签 + 绿圆白勾，可点击返回，悬停变浅粉 | 底 `#5f6b7a`（白字 5.43:1）+ 条 `#38424f` + 白色下划线标签 + CSS 绘制的勾选圆标（`::after` 绿圆 `#1a7f37` 白环、`::before` 2px 白勾；CSP `img-src 'self'` 不能用 data: 图片，故不用雪碧图）；悬停 `--primary-soft` + `--text` |
| 未完成项 | 灰底灰字 | 透明底 + 灰蓝条 `#8a94a3` + `#475467`（在轨道上 6.78:1） |
| 序号与勾选 | 完成后序号仍在，勾为叠加图标（非替换文字） | 序号 1..N 始终保留（JS 不再改 `textContent`，确认页同样 1..4 + 勾选圆标）；`SteppedFormFlowTest` 断言页面不含字符 ✓ |
| 已完成项交互 | `.complete` 带 `cursor:pointer`，点击回到该步，`:gt(idx)` 状态清空 | 仅 `is-complete` 且在前面的指示项可点击；`tabindex="0"` + Enter/空格（不设 `role="button"`，避免 axe `aria-required-children`）；返回后 `is-complete`/`tabindex` 复位 |
| 确认页 `.final` | 同为完成样式但无下划线、无指针 | `.pf-steps-done`：无下划线、`cursor:default`、无 `tabindex` |
| 「上一步 / 下一步」 | 相邻靠左（`input padding:3px 8px`） | `.pf-step-actions` flex、gap 10px、去掉顶部分隔线与主按钮右对齐（「下一步」左缘与步骤标题对齐 ±1px） |
| 打印入口 | 右上角红色小字链 + 打印机图标 | `.pf-print` 纯文字链（主色、14px 图标、透明底 0 边框），JS 才显示；无 JS 隐藏 |
| 步骤内标题/分组 | `.formStep h4` 下划线、无色块 | 向导内 `.pf-section` 去卡片/边框，`.pf-section-title` 下划线（`.pf-wizard` 作用域，不影响普通表单与预览） |
| 审核行 | `label` 220px 粗体 + 值，`.even` 底 `#F7F7F7`，上边框 | `.pf-review-row` grid `220px minmax(0,1fr)`、`dt` 700 `#1d2939`（在 `#f7f7f7` 上 13.72:1）、`is-even` `#f7f7f7`；分组标题下划线 |
| 移动端 | — | ≤720px 步骤项紧凑（序号 1.3rem、标签 .72rem、勾选内缩），390px 下 4 项单行在轨道内不溢出 |

## 3. 改动文件

- `src/main/resources/static/css/app.css`：上述向导样式块重写（步骤条、完成态勾选圆标、`pf-step-actions`、`pf-print`、向导内分组标题、审核行、`.done-actions`、移动端步进条）。
- `src/main/resources/templates/form.html`、`templates/submitted.html`：打印按钮改为 `.pf-print` + 内联 SVG 图标 + 「打印页面」文字；确认页步骤编号以 `it.count` / `layout.size()+1` / `layout.size()+2` 渲染；确认页 `.done-actions` 保留返回按钮 + 打印文字链。
- `src/main/resources/static/js/form.js`：`setIndicator` 不再改序号文字，改为切换 `is-complete` / `is-current` / `aria-current` / `tabindex="0"`（仅已完成的前置项）；新增 `goBackTo(li)` 与指示项 click / keydown（Enter、Space）返回该步。
- `scripts/e2e/wizard-e2e.cjs`：新增/改写样式与交互检查（步骤条计算样式、按钮位置、打印链接样式、完成态与勾选圆标几何、悬停、点击/键盘返回、审核行样式、确认页完成标签、手机单行轨道），检查总数 76 → 85。
- `src/test/java/com/jack/publicform/web/SteppedFormFlowTest.java`：确认页断言完成项序号为 `<span class="pf-step-num">1..4</span>` 且不含 `✓`、无内联样式/脚本。

## 4. E2E 读数（最终一轮，2026-12-30）

- 环境：`target/public-form-portal-1.0.0.jar`（新构建）本地启动于 `http://127.0.0.1:18081`，`SPRING_DATASOURCE_URL=jdbc:h2:file:/tmp/pfp-wizard-e2e/portal;DB_CLOSE_ON_EXIT=FALSE`（全新空库）、`PORTAL_UPLOAD_DIR=/tmp/pfp-wizard-e2e/uploads`、`SERVER_PORT=18081`；Playwright 1.60 + Chromium Headless Shell 136 无头，桌面 1440×1000、手机 390×844、另建 `javaScriptEnabled:false` 上下文；运行结束后 jar 已停止。
- 产物：`formId=92b02b16-08ba-491a-bebb-091858b1a8b2`、`slug=wizard-my9kol48oz1a`、`reference=2ERE9F2K6D`。
- 样式读数（全部来自 `getComputedStyle` / `getBoundingClientRect`）：
  - 步骤条：轨道 `rgb(238, 241, 244)`；当前项底 `rgb(251, 239, 238)`、条 `5px rgb(202, 36, 32)`、圆角 `0px`、字号 `26px`、字色 `rgb(16, 24, 40)`；未完成项底 `rgba(0, 0, 0, 0)`、条 `5px rgb(138, 148, 163)`、字色 `rgb(71, 84, 103)`。
  - 按钮与打印：步骤 1「下一步」左缘 401 = 标题左缘 401；步骤 2「上一步/下一步」同行、间距 10px；打印控件 `display:flex`（页头 flex 容器对 `inline-flex` 的块化）、色 `rgb(202, 36, 32)`、底透明、边框 0、含 SVG 图标、文本「打印页面」。
  - 完成项（步骤 1）：`class="pf-step is-complete"`、序号 `1`、标签 `参会信息`、底 `rgb(95, 107, 122)`、条 `5px rgb(56, 66, 79)`、`cursor:pointer`、`tabindex="0"`、标签 `underline`、`::after` 底 `rgb(26, 127, 55)` 半径 `50%`、`::before` 右边框 `2px`；悬停 150ms 后底 `rgb(251, 239, 238)`；点击/回车后回到步骤 1 且 `#f_name` 仍为「小明」；返回后无 `tabindex` 且序号仍 `1|2|3|4`。
  - 审核行：`is-even` 底 `rgb(247, 247, 247)`、`dt` 字重 700、分组标题 `underline`、grid 列 `220px 398px`。
  - 确认页完成项：3 项序号 `1|2|3`、勾选圆半径 `50%`、`cursor:default`、`tabindex` 为 null、无下划线。
  - 手机 390px：步骤条 4 项 `rows:1`、均在轨道矩形内、无横向溢出。
- 缺陷/修正记录：本轮首跑两处失败均为 E2E 断言期望写错而非页面缺陷——`--primary-soft` 实为 `#fbefee`（rgb(251, 239, 238)），以及 `.form-head-top` 为 flex 容器使 `inline-flex` 计算值为 `flex`；修正后 85/85。

## 5. 截图（`docs/evidence/screenshots/`）

| 文件 | 内容 |
| --- | --- |
| `wizard-01-builder-steps.png` | 构建器：结构树两个步骤（含嵌套分组）、步骤编辑器（步骤标题/说明）、实时预览两步向导 |
| `wizard-02-step1-validation.png` | 公开向导步骤 1 必填校验（两个字段 `has-error` 与「此项为必填项」） |
| `wizard-03-step2.png` | 步骤 2：步骤 1 为深灰完成态（序号 1 + 绿色勾选圆标，可点击返回）、当前项「2 参会选择」浅底红条，按钮靠左并排 |
| `wizard-04-step2-validation.png` | 步骤 2 空提交校验（3 个字段高亮） |
| `wizard-05-review.png` | 审核步：前 2 项为完成态（序号 1、2 + 绿勾），「3 审核」当前；两组共 5 行答案，220px 粗体标签列 + 隔行条纹 |
| `wizard-06-confirmation.png` | 确认页：步骤条 1|2|3 完成态（绿勾）+「4 确认」当前，提交成功 + 参考编号 + 「返回表单列表」与主题红「打印页面」文字链 |
| `wizard-07-mobile-step2.png` | 390×844 手机步骤 2（步骤条 4 项紧凑单行在轨道内） |
| `wizard-08-nojs-done.png` | 无 JS 兜底提交后的确认页（步骤条显示，打印链接隐藏） |

## 6. 复现命令

```bash
cd /Users/jack/source/playground/parent-public-form-portal

# 1) 全量门禁（测试 + JaCoCo + SpotBugs）与 lint
mvn -B -o clean verify
npm run lint

# 2) 本地启动（独立临时 H2 + 独立上传目录 + 端口 18081；开发默认账号 admin / Admin#Dev2026 见 README）
rm -rf /tmp/pfp-wizard-e2e && mkdir -p /tmp/pfp-wizard-e2e/uploads
SPRING_DATASOURCE_URL="jdbc:h2:file:/tmp/pfp-wizard-e2e/portal;DB_CLOSE_ON_EXIT=FALSE" \
PORTAL_UPLOAD_DIR=/tmp/pfp-wizard-e2e/uploads SERVER_PORT=18081 \
  java -jar target/public-form-portal-1.0.0.jar

# 3) 另开终端运行浏览器 E2E（a11y-audit 固定 slug，对同一数据库不幂等，重跑需新库）
export CHROMIUM_EXEC=/Users/jack/Library/Caches/ms-playwright/chromium_headless_shell-1169/chrome-mac/headless_shell
BASE=http://127.0.0.1:18081 OUT=docs/evidence/logs/wizard-e2e-result-$(date +%Y%m%d).json npm run e2e:wizard
BASE=http://127.0.0.1:18081 OUT=docs/evidence/logs/flow-e2e-$(date +%Y%m%d).json npm run e2e:flow
BASE=http://127.0.0.1:18081 OUT=docs/evidence/logs/a11y-audit-$(date +%Y%m%d).json npm run e2e:a11y
```

## 7. 说明与限制

- 本节取代上文「步骤条仅展示进度，不可点击跳转」的旧描述：现在**已完成**的步骤指示项可点击/键盘（Enter、空格）返回该步，未完成/未来步骤仍不可点击；向导仍为线性，不支持条件跳转或按答案显隐。
- 对照示例时在参考站点读取了 DOM/CSS/JS 与截图；调研中用自动化点击过示例问卷的「Submit Registration」，向 Nomura 公开演示问卷提交了一条演示数据（Demo Answer / demo@example.com），此为调研误操作，之后未再向示例站提交任何表单。
- 视觉仍是门户主题化实现（6 套预设主题、无自定义 CSS；勾选圆标用 CSS 伪元素绘制以符合 `img-src 'self'` CSP），不复刻示例站的活动页头、`.ics` 等不在范围内容；未在 Docker WAF 栈上重跑（本轮无接口/请求体变更），WAF 相关读数仍为 2026-12-29。
- 本地验证用 jar（18081）已停止；`/tmp/pfp-wizard-e2e` 为临时目录；仓库改动未提交。

# 2026-12-30 分步表单样式二次对齐（色号与细节按 Nomura 示例）

反馈：「色号，以及部分样式没有完全对齐，尤其是tab的颜色」。上一节样式对齐仍保留了门户近似的灰/主题色（轨道 `#eef1f4`、当前项 `#fbefee/#ca2420`、完成项 `#5f6b7a/#38424f` 等），本轮对照两张 Nomura 示例页（nomura-tech-ski-summit-questionnaire、gbn-wilg-panel-event）的实机 CSS/JS/DOM 原值逐项改到示例色号与几何，只在示例色号不满足 WCAG AA 时做最小偏差；门户 6 套主题仍可用，CSP（无内联样式、无 `data:` 图片）与 axe 0 不变。本节取代上一节的配色表。

## 1. 结果总览

| 阶段 | 结果 | 证据 |
| --- | --- | --- |
| 全量门禁 `mvn -B -o clean verify` | **173 tests / 33 classes / 0 failures / 0 errors / 6 skipped**；JaCoCo `All coverage checks have been met.`；SpotBugs 0 BugInstance；`BUILD SUCCESS`（01:13）；jar 52,314,636 字节 sha256 `6d603bbc1ab5d20528e1214ff0f082c724d6f8980011e7b4d388f8b4f0858146` | [logs/mvn-verify-steps-style2-20261230.log](logs/mvn-verify-steps-style2-20261230.log)、[logs/surefire-summary-steps-style2-20261230.txt](logs/surefire-summary-steps-style2-20261230.txt) |
| ESLint `npm run lint` | 0 error / 0 warning，`EXIT=0`；`wizard-e2e.cjs` lint `EXIT=0` | [logs/eslint-style2-20261230.log](logs/eslint-style2-20261230.log) |
| 分步表单 E2E `wizard-e2e.cjs` | **89/89 checks / 0 blockers / 0 warnings**（0 console error / 0 warning / 0 pageerror / 0 失败请求） | [logs/wizard-e2e-result-style2-20261230.json](logs/wizard-e2e-result-style2-20261230.json)、[logs/wizard-e2e-run-style2-20261230.log](logs/wizard-e2e-run-style2-20261230.log)、截图 `screenshots/wizard-01…08` |
| 黄金路径回归 `flow-e2e.cjs` | **54/54 checks / 0 blockers / 0 warnings** | [logs/flow-e2e-style2-20261230.json](logs/flow-e2e-style2-20261230.json)、[logs/flow-e2e-style2-20261230.log](logs/flow-e2e-style2-20261230.log) |
| 可访问性审计 `a11y-audit.cjs` | **25 页 0 违规规则 / 0 节点 / 0 blocking**，exit 0（含海洋蓝主题的分步表单 zh/en 起始页、审核步、成功页与构建器页） | [logs/a11y-audit-style2-20261230.json](logs/a11y-audit-style2-20261230.json)、[logs/a11y-audit-style2-20261230.log](logs/a11y-audit-style2-20261230.log) |

## 2. 色号对照（示例原值 → 本轮实现）

| 部位 | 示例（Nomura CSS/DOM） | 本轮实现 | 与示例关系 / 对比度 |
| --- | --- | --- | --- |
| 步骤条轨道与未完成项底 | `#eeeeee` | `--step-track: #eeeeee`、`--step-upcoming-bg: #eeeeee` | 原值完全一致 |
| 未完成项底部条 | 5px `#848484` | `--step-upcoming-stripe: #848484`，`border-bottom: 5px solid` | 原值完全一致 |
| 未完成项序号（26px 粗体） | `#848484` | `--step-upcoming-num: #848484` | 原值一致；在 `#eeeeee` 上 3.22:1，26px 粗体满足大字号 AA（≥3:1） |
| 未完成项标签（12px 粗体） | `#848484` | `--step-upcoming-label: #6b6b6b` | **偏差**：`#848484` 在 `#eeeeee` 上仅 3.22:1 不达正文字号 AA，压暗到 `#6b6b6b`（4.59:1） |
| 当前项 | 底 `#f7cfce`、条 `#cc0000`、字 `#000000` | `--step-current-bg: #f7cfce`、`--step-current-stripe: #cc0000`、`--step-current-text: #000000` | 原值完全一致；黑字在浅粉上 14.77:1 |
| 已完成项 | 底 `#848484`、条 `#474747`、字 `#cbcbcb`、标签下划线 | 底 `#767676`、条 `#474747`（原值）、字 `#ffffff`、标签下划线 | **偏差**：示例 `#cbcbcb` 在 `#848484` 上仅 2.31:1 不达 AA；取最接近且过 AA 的浅灰组合 `#ffffff`/`#767676`（4.54:1；`#f2f2f2` 在 `#767676` 上仅 4.06:1 已否决），条 `#474747` 保持原值 |
| 已完成项悬停 | 底 `#f7cfce`、条 `#474747`、字 `#464749`、下划线 | `--step-hover-bg: #f7cfce`、`--step-hover-stripe: #474747`、`--step-hover-text: #464749` | 原值完全一致；`#464749` 在 `#f7cfce` 上 6.54:1 |
| 勾选圆标与几何 | 雪碧图 14×15 位于右侧 7px、顶部约 2px；光泽绿圆 + 白勾；JS 设 `paddingRight: 28px` | `padding-right: 28px`；`::after` 14×14 圆、`right: 7px`、垂直居中，`radial-gradient(circle at 40% 30%, #9ee2a7, #4fd45f 35%, #2fc242 65%, #159927)`（按示例雪碧图像素取色）；`::before` 2px 白勾 | 尺寸/位置一致；因 CSP `img-src 'self'` 不能用雪碧图/`data:`，用 CSS 渐变圆绘制 |
| 校验错误控件（`.showError`） | 底 `#f7cfce`、边 `#cc0000` | `.pf-wizard .pf-field.has-error .pf-input/.pf-option/.pf-consent` 边框 `#cc0000`、底 `#f7cfce` | 原值完全一致 |
| 分组小标题 / 审核小标题 | `.formStep h4` `#333333` 14px、下划线、`padding: 0 0 7px 2px` | `.pf-wizard .pf-section-title` 14px `#333333`、下划线、`padding: 0 0 7px 2px`；`.pf-review-title` 14px 700 `#333333`、下划线 | 色号/字号/下划线一致 |
| 步骤标题 | `#333333` | `.pf-wizard .pf-step-title` 1.05rem `#333333` | 色号一致，字号沿用门户层级 |
| 审核行 | `.formRow` `padding: 2px 3px`、顶边 1px `#F3F3F3`、`.even` 底 `#F7F7F7`、`label` 宽 220px 粗体 12px；JS 从首行起 0 基隔行 | `.pf-review-row` grid `220px minmax(0,1fr)`、`padding: 2px 3px`、`border-top: 1px solid #f3f3f3`、12px、`dt` 700 `#1d2939`、`is-even` `#f7f7f7`；`buildReview()` 全局行计数从首行起隔行 | 数值/间距一致；`#1d2939` 在 `#f7f7f7` 上 13.72:1（示例为浅灰字） |
| 打印入口 | `#CC0000`、11px/20px、带打印机图标 | 默认主题 `--print-color: #cc0000`，`font-size: 11px`、`line-height: 20px`、内联 SVG 图标；非默认主题回退 `var(--primary)` | 默认主题色号/字号完全一致 |
| 上一步 / 下一步定位 | `.formBack` `margin-left: 168px`、`.continue` 左缘 237px（168+69） | JS 下 `.pf-step-actions` `padding-left: 168px`，首步唯一下一步按钮 `margin-left: 69px`；手机端复位 0 | 实测「下一步」偏移 237px、「上一步」偏移 168px，同排间距 10px |
| 步骤条几何 | `.registrationSteps li` `padding: 2px 10px`、`margin-right: 1px`、无圆角、`strong` 26px `margin-right: 5px`、`span` 12px 粗体 | `.pf-step` `padding: 2px 10px`、间隙 1px、无圆角、`.pf-step-num` 26px/700、`.pf-step-label` 12px/700、gap 5px | 实测高 40px、圆角 0、序号 26px、标签 12px |

## 3. 主题行为

- `:root` 默认主题使用上表示例色板；未完成/完成等中性标签（轨道、`#848484` 条与序号、`#767676` 完成底、`#474747` 条、悬停 `#474747` 条）在所有主题下保持一致。
- 非默认主题（ocean/forest/amber/violet/graphite）的 `.form-card[data-theme=…]` 块追加 `--step-current-bg: var(--primary-soft)`、`--step-current-stripe: var(--primary)`、`--step-current-text: var(--text)`、`--step-hover-bg: var(--primary-soft)`、`--step-hover-text: var(--text)`，当前项/悬停跟随各自主题主色；`--print-color` 只在 default 主题定义 `#cc0000`，其余主题回退 `var(--primary)`。
- axe 审计中的分步表单公开页使用海洋蓝主题（OCEAN），25 页 0 违规确认非默认主题下仍满足 AA。

## 4. 改动文件

- `src/main/resources/static/css/app.css`：`:root` 新增 `--step-*` 14 个色板变量（带 AA 偏差注释）；default 主题 `--print-color: #cc0000`、5 个非默认主题覆盖当前/悬停变量；新增 `.pf-wizard .pf-field.has-error .pf-input/.pf-option/.pf-consent` 粉底红边；`.pf-print` 改为 11px/700/20px；步骤条整块重写（轨道、1px 间隙、2px 10px 内边距、5px 状态条、26px 序号、12px 标签、已完成 `padding-right: 28px` + 径向渐变 14px 圆 `right: 7px` + 2px 白勾、悬停）；`.pf-wizard .pf-step-title` `#333333`；`.pf-wizard .pf-section-title` 14px `#333333` 下划线 `padding: 0 0 7px 2px`；`html.js .pf-step-actions` `padding-left: 168px` 与首步 `.pf-step-next:first-child` `margin-left: 69px`；`.pf-review-title` / `.pf-review-row` 重写（14px `#333333` 下划线标题、12px、`220px` 列、`2px 3px`、`#f3f3f3` 顶边、`is-even` `#f7f7f7`）；≤720px 紧凑标签与勾选内缩、按钮偏移归零。
- `src/main/resources/static/js/form.js`：`buildReview()` 增加跨分组全局行计数 `rowCount`，首行起 `is-even`（0 基隔行，与示例 JS 一致）。
- `scripts/e2e/wizard-e2e.cjs`：新增/改写检查（步骤条示例色板读数、首步 237px / 次步 168px 偏移、打印红字 11px/20px + 图标、校验后粉底红边（等待 200ms 让 150ms 过渡结束）、分组标题 14px `#333333` 下划线、完成态示例灰底 + 渐变圆 14px/`right: 7px` + 2px 白勾、悬停粉底 `#464749`、审核行首行起隔行 `[true,false,true,false,true]` 与 `#f3f3f3` 顶边/`2px 3px`/12px/14px 标题、确认页完成项灰底与当前项粉底红条、手机端按钮偏移 0），检查总数 85 → 89。
- `README.md`：第 13 行向导描述改为第二次对齐后的示例色板与 AA 偏差说明；证据条目（210–215 行）与脚本树（296 行）同步为 89 项检查并链接 style2 日志。

## 5. E2E 读数（最终一轮，2026-12-30）

- 环境：`target/public-form-portal-1.0.0.jar`（13:19 重构建，sha256 见上）本地启动于 `http://127.0.0.1:18081`，`SPRING_DATASOURCE_URL=jdbc:h2:file:/tmp/pfp-wizard-e2e/portal;DB_CLOSE_ON_EXIT=FALSE`（全新空库）、`PORTAL_UPLOAD_DIR=/tmp/pfp-wizard-e2e/uploads`；Playwright 1.60 + Chromium Headless Shell 136 无头，桌面 1440×1000、手机 390×844，另建禁 JS 上下文；运行于 05:20:08Z–05:20:24Z。
- 产物：`formId=531fc35a-8236-4e82-ae17-978c24feb562`、`slug=wizard-my9orqw3qqb9`、`reference=M6GQQKNT8H`。
- 样式读数（全部来自 `getComputedStyle` / `getBoundingClientRect`）：
  - 步骤条：轨道 `rgb(238, 238, 238)`、间隙 1px；当前项底 `rgb(247, 207, 206)`、条 `5px rgb(204, 0, 0)`、字 `rgb(0, 0, 0)`、圆角 `0px`、序号 `26px`、标签 `12px`、高 `40px`；未完成项底 `rgb(238, 238, 238)`、条 `5px rgb(132, 132, 132)`、序号 `rgb(132, 132, 132)`、标签 `rgb(107, 107, 107)`、高 `40px`。
  - 按钮与打印：首步「下一步」左缘 638 = 标题左缘 401 + 237；步骤 2「上一步」偏移 168px、与「下一步」同排间距 10px；打印控件 `display:flex`、色 `rgb(204, 0, 0)`、底透明、边框 0、11px/20px、含图标、文本「打印页面」。
  - 校验与标题：必填校验后无效控件边框 `rgb(204, 0, 0)`、底 `rgb(247, 207, 206)`；步骤 2 分组标题 `14px`、`rgb(51, 51, 51)`、`underline`、`padding-bottom: 7px`。
  - 完成项（步骤 1）：`class="pf-step is-complete"`、序号 `1`、底 `rgb(118, 118, 118)`、条 `5px rgb(71, 71, 71)`、字 `rgb(255, 255, 255)`、`padding-right: 28px`、`cursor:pointer`、`tabindex="0"`、下划线；`::after` 背景 `radial-gradient(circle at 40% 30%, rgb(158, 226, 167) 0%, rgb(79, 212, 95) 35%, rgb(47, 194, 66) 65%, rgb(21, 153, 39) 100%)`、14px×14px、`right: 7px`、半径 50%；`::before` 白勾边框 `2px`；悬停后底 `rgb(247, 207, 206)`、条 `5px rgb(71, 71, 71)`、字 `rgb(70, 71, 73)`。
  - 审核行：`is-even` 底 `rgb(247, 247, 247)`、顶边 `rgb(243, 243, 243)`、`padding: 2px 3px`、12px、列 `220px 400px`、`dt` 700、标题 `14px`/`rgb(51, 51, 51)`/`underline`；5 行条纹 `[true,false,true,false,true]`（首行起隔行，跨两组全局计数）。
  - 确认页：完成项 3 个序号 `1|2|3`，底 `rgb(118, 118, 118)`、条 `5px rgb(71, 71, 71)`、白字、`cursor:default`、无 `tabindex`、无下划线、半径 50% 渐变圆；当前项「4 确认」底 `rgb(247, 207, 206)`、条 `5px rgb(204, 0, 0)`、黑字。
  - 手机 390px：步骤条 4 项 `rows:1`、均在轨道内、无横向溢出；操作按钮偏移复位为 0。
- 缺陷/修正记录：本轮首跑在新增的校验粉底读数处失败，计算边框为 `rgb(205, 55, 57)`——`.pf-input` 有 `border-color .15s` 过渡，聚焦触发校验后立即采样尚未到终值；在采样前加 `await visitor.waitForTimeout(200)`（过渡 150ms）后重跑 89/89。属 E2E 采样时机问题，非页面缺陷。

## 6. 截图（`docs/evidence/screenshots/`，13:20 全部按二次对齐样式覆盖）

| 文件 | 内容 |
| --- | --- |
| `wizard-01-builder-steps.png` | 构建器：结构树两个步骤、步骤编辑器、实时预览两步向导（新色板） |
| `wizard-02-step1-validation.png` | 公开向导步骤 1 必填校验：无效控件 `#f7cfce` 粉底 + `#cc0000` 边框 |
| `wizard-03-step2.png` | 步骤 2：步骤 1 完成项为 `#767676` 灰底 + `#474747` 条 + 白字下划线 + 14px 光泽绿勾；当前项「2 参会选择」`#f7cfce` 底 + `#cc0000` 条；「上一步/下一步」缩进 168px 并排 |
| `wizard-04-step2-validation.png` | 步骤 2 空提交校验（3 个字段粉底红边） |
| `wizard-05-review.png` | 审核步：完成项 1、2 灰底带勾，「3 审核」当前为粉底红条；两组 5 行答案，220px 粗体标签、`#f3f3f3` 分隔线、首行起隔行条纹、14px `#333` 下划线小标题 |
| `wizard-06-confirmation.png` | 确认页：步骤条 `1|2|3` 完成态（灰底 + 绿勾）+「4 确认」粉底红条当前；提交成功 + 参考编号 + 主题红 11px「打印页面」文字链 |
| `wizard-07-mobile-step2.png` | 390×844 手机步骤 2（步骤条 4 项紧凑单行在轨道内、按钮复位到内容左缘） |
| `wizard-08-nojs-done.png` | 无 JS 兜底提交后的确认页（步骤条显示完成/当前色板，打印链接隐藏） |

## 7. 复现命令

```bash
cd /Users/jack/source/playground/parent-public-form-portal

# 1) 全量门禁（测试 + JaCoCo + SpotBugs）与 lint
mvn -B -o clean verify
npm run lint

# 2) 本地启动（独立临时 H2 + 独立上传目录 + 端口 18081；开发默认账号 admin / Admin#Dev2026 见 README）
rm -rf /tmp/pfp-wizard-e2e && mkdir -p /tmp/pfp-wizard-e2e/uploads
SPRING_DATASOURCE_URL="jdbc:h2:file:/tmp/pfp-wizard-e2e/portal;DB_CLOSE_ON_EXIT=FALSE" \
PORTAL_UPLOAD_DIR=/tmp/pfp-wizard-e2e/uploads SERVER_PORT=18081 \
  java -jar target/public-form-portal-1.0.0.jar

# 3) 另开终端运行浏览器 E2E（a11y-audit 固定 slug，对同一数据库不幂等，重跑需新库）
export CHROMIUM_EXEC=/Users/jack/Library/Caches/ms-playwright/chromium_headless_shell-1169/chrome-mac/headless_shell
BASE=http://127.0.0.1:18081 OUT=docs/evidence/logs/wizard-e2e-result-style2-$(date +%Y%m%d).json npm run e2e:wizard
BASE=http://127.0.0.1:18081 OUT=docs/evidence/logs/flow-e2e-style2-$(date +%Y%m%d).json npm run e2e:flow
BASE=http://127.0.0.1:18081 OUT=docs/evidence/logs/a11y-audit-style2-$(date +%Y%m%d).json npm run e2e:a11y
```

## 8. 说明与限制

- 本节取代上一节的配色表（轨道 `#eef1f4`、当前项 `#fbefee/#ca2420`、完成项 `#5f6b7a/#38424f`、未完成 `#8a94a3/#475467` 等）；上一节实现的交互（已完成步骤可点击/键盘返回、确认页只读完成态、无 JS 兜底、线性向导）保持不变。
- AA 偏差仅两处且已实测对比度：已完成项 `#cbcbcb` on `#848484` = 2.31:1 不达 AA → `#ffffff` on `#767676` = 4.54:1（备选 `#f2f2f2` on `#767676` = 4.06:1 不达）；未完成 12px 标签 `#848484` on `#eeeeee` = 3.22:1 不达正文 AA → `#6b6b6b` on `#eeeeee` = 4.59:1；26px 粗体序号保持示例 `#848484`（3.22:1，满足大字号 ≥3:1）。
- 视觉仍是门户主题化实现（6 套预设主题、无自定义 CSS）；勾选圆标用 CSS 径向渐变伪元素绘制以符合 `img-src 'self'` CSP（无内联样式、无 `data:` 图片）。
- 仅改动 CSS/JS 样式与 E2E/README/证据文档，未改接口、模型与校验；未在 Docker WAF 栈上重跑（WAF 相关读数仍为 2026-12-29）。
- 对照示例时在参考站点读取了 DOM/CSS/JS 与截图；调研中用自动化点击过示例问卷的「Submit Registration」，向 Nomura 公开演示问卷提交了一条演示数据（Demo Answer / demo@example.com），此为调研误操作，之后未再向示例站提交任何表单。
- 本地验证用 jar（18081）已停止，端口无监听；临时目录 `/tmp/pfp-wizard-e2e` 已清理；仓库改动未提交。
