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
