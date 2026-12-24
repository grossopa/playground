# 公开表单门户（Public Form Portal）POC

动态创建公开表单、收集填写结果并进行安全管理的独立 Web 应用 POC。面向公网收集场景设计：前置 **OWASP ModSecurity CRS（nginx）WAF** 作为纵深防御第一层，应用层负责输入校验、输出转义、会话/CSRF、限流、反自动化、审计与隐私保护。

## 功能

- **公开门户** `/`：列出已发布表单。
- **动态表单** `/f/{slug}`：按后台配置动态渲染 10 种字段（TEXT / TEXTAREA / EMAIL / PHONE / NUMBER / DATE / SELECT / RADIO / CHECKBOX / CONSENT），服务端二次校验并在出错时回显已填内容，提交成功后展示参考编号；表单关闭后提示停止收集。
- **界面主题**：主色 `#ca2420`、页面底色纯白 `#ffffff`；全部配色集中在 `static/css/app.css` 的 `:root` 设计令牌（`--primary` / `--primary-hover` / `--primary-soft` / `--primary-border` / `--primary-rgb` / `--bg`），后台顶栏为 `#ca2420` 红底白字，favicon 同步主色；无内联样式，兼容 `style-src 'self'`。
- **多语言界面（中文 / English / 日本語）**：平台界面——公开门户、公开表单页、成功/已关闭/错误/429 页面、管理后台（登录、仪表盘、表单列表、构建器、提交列表、详情、审计）、构建器与列表 JS 文案（含确认对话框）、服务端校验错误、API 错误、CSV 同意标签——均支持三种语言，默认中文。页头语言切换链接（`?lang=zh|en|ja`）在同一次响应内切换界面并写入 `lang` Cookie，之后整站生效；非法语言值忽略。**表单内容本身不翻译**：标题、描述、字段标签/占位符/帮助文字/选项、提交按钮文案与成功文案均按创建者录入原样展示（新建表单时的默认按钮/成功文案按创建时的界面语言填入）。
- **管理后台** `/admin`（登录保护）
  - 仪表盘：表单总数与状态分布、提交总数、近 7 天提交、最近提交与最近操作。
  - 可视化构建器：字段增删改、上下移动排序、必填/占位符/帮助文字/约束/选项编辑，保存草稿、发布、关闭、重新开放。
  - 提交数据：分页列表（20 条/页）、单条详情、CSV 导出（UTF-8 BOM、Excel 公式中和）。
  - 审计日志：登录/锁定/登出、表单生命周期、提交接收、导出。
  - 仅草稿且无提交数据的表单可删除。

## 技术栈（与 `pom.xml` 及打包产物一致）

| 组件 | 版本 |
| --- | --- |
| Java | 25 |
| Spring Boot | 4.2.1（Spring Framework 7.1.1 / Spring Security 7.2.1 / Tomcat 11.0.30） |
| Thymeleaf | 3.1.7.RELEASE（`thymeleaf-spring6`） |
| Jackson | 3.1.9（`jackson-core` / `jackson-databind`，annotations 2.21） |
| 持久层 | Spring JDBC + HikariCP 7.1.0 |
| 数据库 | H2 2.5.252（开发/默认）、PostgreSQL JDBC 42.7.15（可选） |
| WAF | `owasp/modsecurity-crs:nginx`：nginx 1.30.9 + ModSecurity-nginx 1.0.5 + libmodsecurity3 3.0.18 + OWASP CRS 4.31.0 |
| 测试 | JUnit Jupiter 6.1.3 / AssertJ 3.27.7 / MockMvc |

## 架构

```
浏览器 ──HTTP  :8080──▶ 301 跳转 HTTPS
        ──HTTPS :8443──▶ ┌──────────────────────────────┐     ┌───────────────────────┐
                         │ waf：ModSecurity CRS + nginx │────▶│ app：Spring Boot 4    │
                         │ TLS、CRS 规则、审计日志       │ 内网│ 不发布宿主机端口       │
                         └──────────────────────────────┘ 网络└───────────┬───────────┘
                                                                          │ JDBC
                                                              H2 文件卷 / PostgreSQL
```

- `app` 只挂在 `internal: true` 的 `backend` 网络，没有任何出网/入网路由；`waf` 同时挂在 `edge`（发布端口）与 `backend`。
- WAF 将 `X-Forwarded-For` / `X-Real-IP` 覆写为 TCP 源地址（`deploy/waf/proxy_backend.conf.template`）。应用信任 `X-Forwarded-*` 的前提是它只能从 WAF 进入。

工作流图见 [docs/workflow.html](docs/workflow.html)（自包含 HTML，无脚本、无外部资源）：部署边界与请求路径、公开提交流程、管理后台流程、表单状态机、安全纵深、数据模型与关键参数速查。在浏览器中直接打开即可查看。

业务视角演示文稿见 [docs/workflow-business.pptx](docs/workflow-business.pptx)（10 页，白底 + 品牌红 `#ca2420`）：按 PPT 叙事组织——封面、业务闭环（五环节两类角色）、访客旅程 3 页（门户 / 填写与校验 / 提交成功与参考编号）、管理员旅程 3 页（登录与仪表盘 / 可视化建表 / 查看·审计·导出）、界面三语、谢谢观看；截图全部取自 `docs/evidence/screenshots/` 的真实浏览器 E2E 运行。

## 快速开始（开发模式，H2 文件库）

环境：JDK 25、Maven 3.9+。

```bash
mvn -B package
java -jar target/public-form-portal-0.1.0.jar
# 打开 http://localhost:8080 ，后台账号 admin / Admin#Dev2026
```

- 开发模式使用内置密钥与默认管理员密码，启动日志会打印 WARN 警告，**切勿用于生产**。
- 默认 H2 文件库位于 `./data/portal`，删除 `./data` 可重置开发数据。
- 开发模式不强制 HTTPS 与 Cookie Secure，仅用于本地功能联调。

## 生产化部署（Docker Compose + WAF）

前置：Docker（Compose v2），已执行 `mvn -B package` 生成 `target/public-form-portal-0.1.0.jar`。

```bash
cp deploy/.env.example deploy/.env
# 编辑 deploy/.env，至少设置：
#   PORTAL_ADMIN_PASSWORD=<至少 12 位强密码，不能是 Admin#Dev2026>
#   PORTAL_APP_SECRET=<至少 32 位随机字符串，例如 openssl rand -hex 32>
docker compose -f deploy/docker-compose.yml up -d --build
docker compose -f deploy/docker-compose.yml ps
```

- 访问 `https://localhost:8443`；`http://localhost:8080` 会 301 跳转到 HTTPS。
- WAF 镜像首次启动自动生成自签证书（`/etc/nginx/conf/server.{crt,key}`）。正式使用请挂载自有证书并设置 `SSL_CERT_FILE` / `SSL_CERT_KEY_FILE`。
- `prod` profile 为严格模式：管理员密码/应用密钥不合规、Cookie Secure 或 HSTS 未开启时启动直接失败（fail-fast）。
- 缺少必填的 `PORTAL_ADMIN_PASSWORD` / `PORTAL_APP_SECRET` 时 `docker compose` 直接拒绝渲染配置。
- 数据保存在命名卷 `portal-data`（容器内 `/app/data`）。
- 默认 WAF 镜像为 `docker.1ms.run/owasp/modsecurity-crs:nginx`（本机无法直连 Docker Hub 时使用；已验证摘要 `sha256:b27e1333a1f8230cb2c9b52e0f41a5928171e0e7180eb46c232750d57bfaf81f`）。可直连 Docker Hub 时在 `.env` 设置 `WAF_IMAGE=owasp/modsecurity-crs:nginx`。

### 可选：PostgreSQL

```dotenv
PORTAL_DB_URL=jdbc:postgresql://db:5432/portal
PORTAL_DB_USERNAME=portal
PORTAL_DB_PASSWORD=<db password>
```

JDBC 驱动按 URL 自动识别；`schema.sql` 使用 H2 / PostgreSQL 通用 DDL。已用 `postgres:15` 实测：自动建表、管理员登录、API 创建/发布、公开提交、后台列表、CSV 导出与审计日志写入全部正常。

### 环境变量

| 变量 | 默认 | 说明 |
| --- | --- | --- |
| `PORTAL_ADMIN_USERNAME` | `admin` | 管理员用户名 |
| `PORTAL_ADMIN_DISPLAY_NAME` | `系统管理员` | 后台显示名 |
| `PORTAL_ADMIN_PASSWORD` | 无（prod 必填） | ≥12 位，禁止 `Admin#Dev2026` |
| `PORTAL_APP_SECRET` | 无（prod 必填） | ≥32 位，用于 `_ft` 令牌与 IP 哈希 |
| `PORTAL_DB_URL` | `jdbc:h2:file:./data/portal;DB_CLOSE_ON_EXIT=FALSE` | JDBC URL |
| `PORTAL_DB_USERNAME` / `PORTAL_DB_PASSWORD` | `sa` / 空 | 数据库凭据 |
| `WAF_HTTP_PORT` / `WAF_HTTPS_PORT` | `8080` / `8443` | WAF 发布的宿主机端口；HTTP 重定向目标端口跟随 `WAF_HTTPS_PORT` |
| `WAF_SERVER_NAME` | `localhost` | nginx `server_name` |
| `WAF_IMAGE` | `docker.1ms.run/owasp/modsecurity-crs:nginx` | WAF 镜像 |
| `WAF_BLOCKING_PARANOIA` / `WAF_DETECTION_PARANOIA` | `1` / `1` | CRS Paranoia Level |
| `WAF_ANOMALY_INBOUND` / `WAF_ANOMALY_OUTBOUND` | `5` / `4` | CRS 异常分阈值 |

## 安全设计（纵深防御）

### 1. WAF 层（`deploy/docker-compose.yml` + `deploy/waf/`）

- OWASP CRS 4.31.0，`SecRuleEngine on`，Paranoia Level 1，入站阈值 5 / 出站 4，启动加载 865 条规则。
- 请求体限制：`MODSEC_REQ_BODY_NOFILES_LIMIT=131072`（128KB，`Reject`）、`MODSEC_REQ_BODY_LIMIT=13107200`；超限请求在到达应用前被拒绝。
- `X-Forwarded-For` 覆写为 `$remote_addr`（`deploy/waf/proxy_backend.conf.template`），客户端伪造的 `X-Forwarded-For` / `X-Real-IP` 不会到达应用；`SET_REAL_IP_FROM=127.0.0.1` 仅信任本机代理。
- 仅 HTTPS 对外（HTTP 301），TLS 1.2/1.3，隐藏 nginx 版本（`server_tokens off`、`Server: nginx`）。
- ModSecurity JSON 审计日志输出到容器 stdout（`RelevantOnly`）。
- 误报调优入口：`deploy/waf/modsecurity-override.conf.template`（渲染为 `/etc/modsecurity.d/modsecurity-override.conf`）。
- 管理 API 使用 `PUT`（更新表单）与 `DELETE`（删除草稿）；该模板通过 `SecAction` 把 `tx.allowed_methods` 扩展为 `GET/HEAD/POST/OPTIONS/PUT/DELETE`（CRS 911100 默认仅放行前四种），会话认证、CSRF 与授权仍由应用层强制。

### 2. 应用层

- **安全响应头**：CSP（`default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; font-src 'self'; connect-src 'self'; form-action 'self'; frame-ancestors 'none'; base-uri 'self'; object-src 'none'`）、HSTS（prod）、`X-Frame-Options: DENY`、`X-Content-Type-Options: nosniff`、`Referrer-Policy: no-referrer`、`Permissions-Policy`；前端无内联脚本/样式。
- **认证与会话**：单一管理员账号（BCrypt 哈希存储）；会话 Cookie `HttpOnly; SameSite=Lax`，prod 带 `Secure`；连续 5 次登录失败锁定 10 分钟，每 IP 5 分钟最多 15 次登录；锁定状态通过 `UserDetails.accountLocked` 暴露并记录 `LOGIN_BLOCKED` 审计。
- **CSRF**：Spring Security 7 `csrf.spa()` + `CookieCsrfTokenRepository`（`XSRF-TOKEN` Cookie `Secure; SameSite=Lax`，API 使用 `X-XSRF-TOKEN` 头，表单使用隐藏 `_csrf` 掩码参数）。
- **API 守卫**（`ApiRequestGuardFilter`）：`/api/*` 带请求体时仅接受 `application/json`（否则 415 JSON）；超过 `max-api-body-size`（256KB）返回 413 JSON；流式计数防止分块传输绕过。
- **公开提交防护**：蜜罐字段 `_hp`；无状态 HMAC 表单令牌 `_ft`（时间戳 + 随机数 + HMAC，绑定表单 ID，最短填写 1.5s、最长 12h）；按 IP 哈希 + slug 的滑动窗口限流（默认 5 次/分钟，超限 429 + `Retry-After`）。
- **输入校验与输出转义**：字段级类型/长度/正则/数值/日期/选项校验与规范化；表单 schema 校验；Thymeleaf 默认 HTML 转义，无 `th:utext`；API 错误统一 JSON 且不含堆栈。
- **CSV 注入防护**：以 `=`、`+`、`-`、`@`、TAB、CR 开头的单元格前置 `'`；输出 UTF-8 BOM。
- **隐私**：原始 IP 不落库、不写日志；仅存 HMAC-SHA256 哈希（`client-ip` 域分离），后台页面只显示前 12 位；原始 IP 只用于内存限流；User-Agent 清理控制字符并截断至 255 字符。
- **审计动作**：`LOGIN_SUCCESS`、`LOGIN_FAILED`、`LOGIN_BLOCKED`、`LOGOUT`、`FORM_CREATED/UPDATED/PUBLISHED/CLOSED/REOPENED/DELETED`、`SUBMISSION_RECEIVED`、`SUBMISSIONS_EXPORTED`。
- **启动严格校验**（prod）：`PORTAL_ADMIN_PASSWORD`、`PORTAL_APP_SECRET`、Cookie Secure、HSTS 任一不满足即启动失败。
- **多语言（i18n）**：`PortalLocaleResolver` + `LocaleChangeInterceptor`，Cookie `lang=zh|en|ja`（`HttpOnly; SameSite=Lax`，prod 带 `Secure`），`?lang=` 参数与当前响应同时生效并写 Cookie，无有效 Cookie 时固定默认 `zh-CN`（不跟随 `Accept-Language`）；消息束 `messages.properties` / `messages_en.properties` / `messages_ja.properties`（UTF-8，键集合与占位参数由测试校验）；前端 JS 文案经 `data-i18n` JSON 属性注入，不引入内联脚本，兼容 `script-src 'self'`；`static/js/portal.js` 统一提供 `t()`、Cookie 读取与带 `X-XSRF-TOKEN` 的同源 JSON 请求（`admin.js`、`builder.js` 共用），构建器字段类型下拉由服务端按当前语言渲染。
- **错误处理**：自定义 `/error` 页面，不暴露堆栈、异常或绑定细节。

## 路由一览

| 方法 | 路径 | 访问 | 说明 |
| --- | --- | --- | --- |
| GET | `/` | 公开 | 已发布表单门户 |
| GET / POST | `/f/{slug}` | 公开 | 渲染 / 提交表单 |
| GET | `/f/{slug}/done` | 公开 | 提交成功页（`?ref=`） |
| GET | `/admin/login` | 公开 | 管理员登录页 |
| POST | `/admin/login` | 公开 | 表单登录（Spring Security） |
| POST | `/admin/logout` | 管理员 | 登出（CSRF） |
| GET | `/admin` | 管理员 | 仪表盘 |
| GET | `/admin/forms` | 管理员 | 表单列表 |
| GET | `/admin/forms/new`、`/admin/forms/{id}/edit` | 管理员 | 表单构建器 |
| GET | `/admin/forms/{id}/submissions?page=` | 管理员 | 提交列表（分页） |
| GET | `/admin/submissions/{id}` | 管理员 | 提交详情 |
| GET | `/admin/forms/{id}/export.csv` | 管理员 | CSV 导出 |
| GET | `/admin/audit` | 管理员 | 审计日志 |
| POST | `/api/admin/forms` | 管理员 + CSRF | 创建表单（JSON） |
| PUT | `/api/admin/forms/{id}` | 管理员 + CSRF | 更新表单（JSON） |
| POST | `/api/admin/forms/{id}/publish\|close\|reopen` | 管理员 + CSRF | 状态流转 |
| DELETE | `/api/admin/forms/{id}` | 管理员 + CSRF | 删除草稿表单 |

所有公开与后台 GET 页面以及 `/f/{slug}` 支持 `?lang=zh|en|ja` 切换界面语言（写入 `lang` Cookie，并在语言链接中保留 `ref` 等页面参数）。

## 数据模型（`src/main/resources/schema.sql`）

- `admin_user`：管理员（BCrypt 哈希、启用状态）。
- `form_def`：表单定义（slug、状态 DRAFT/PUBLISHED/CLOSED、schema_json、settings_json、版本号、时间戳）。
- `form_submission`：提交记录（参考编号、表单版本、data_json、提交时间、IP 哈希、User-Agent）。
- `audit_log`：审计日志（操作者、动作、目标、详情、IP 哈希、时间）。

每次保存/发布/关闭/重新开放都会递增 `version`；提交记录保存当时的 `form_version` 与字段答案快照（`data_json`），后续编辑不影响历史数据。

## 测试与验证

- 单元/集成测试：`mvn -B test` → **102 个测试全部通过（14 个测试类）**（schema 校验、提交校验、反垃圾令牌、限流、CSV 导出、管理 API、公开提交流程、登录/锁定流程、安全加固 HTTP 测试、后台页面转义与分页）。
- 多语言测试：`MessageBundleTest`（3 套消息束键集合一致、`MessageFormat` 占位参数一致、模板/JS 引用的 `t('...')` 键存在）、`I18nHttpTest`（真实 HTTP：`?lang=` 同响应切换与 `Set-Cookie` 属性、`/error` 404 与 CSRF 403 页随 Cookie/参数切换）、`I18nFlowTest`（默认中文、中/英/日门户与后台页面、提交成功/详情/CSV 同意标签、服务端校验与 API 错误、默认表单设置按创建语言、不支持语言回退）、以及 `FormSchemaValidatorTest` / `SubmissionValidatorTest` 中的中/英/日错误文案断言。
- 浏览器端到端（内置浏览器 + 本地 jar + H2）：登录 → 构建器新建/排序/删除/保存/发布 → 公开填写 → 成功页参考编号 → 后台列表/详情/CSV（BOM、公式中和）→ 关闭/重新开放 → 服务端 422 校验回显 → 审计日志；全程控制台 0 error / 0 warn。
- 真实浏览器截图 E2E（Playwright 1.60 + Chromium，经 WAF 栈 HTTPS）：中文基础流程 17 步（15 张截图）；多语言流程 **26 步全部 PASS**（0 error / 0 warn / 0 pageerror；故意触发的 422/404/429 单独计入 `expectedHttpErrors`），覆盖中/日/英界面切换与同响应渲染、Cookie 持久化、构建器 JS 文案与默认值、英/日校验回显、日文提交成功页、后台提交/详情/审计/仪表盘、关闭确认对话框（英文 `window.confirm`）、已关闭/404/429 页面的多语言，共 26 张截图（`i18n-01`…`i18n-26`）、`i18n-browser-e2e-report.json` 与英/日 CSV 同意列对照（`Agreed` / `同意済み`），详见 [docs/evidence/REPORT.md](docs/evidence/REPORT.md)。2026-12-20 代码质量重构（重复代码与坏味道清理）与主题改版（主色 `#ca2420`、白色底）后已重建镜像并全量重跑：单测 102、WAF 冒烟 52 项、中文 17 步与多语言 26 步全部通过，`docs/evidence/` 下的截图与日志均为重跑后刷新。
- WAF 冒烟脚本：`ADMIN_PASS=... APP_SECRET=... ./deploy/waf-smoke.sh` → **52 项检查全部 PASS**：
  - HTTP→HTTPS 301、HSTS / CSP / X-Frame-Options / nosniff / Referrer-Policy、`Server: nginx`；
  - `XSRF-TOKEN`、`JSESSIONID` 的 Secure / HttpOnly / SameSite 标志；
  - 管理员登录、API 创建与发布、经 WAF 的 `PUT` 更新已发布表单（200，版本递增到 3）、创建并 `DELETE` 草稿（204）、中文公开提交入库、后台列表与 CSV（BOM + 中文答案）；
  - 伪造 `X-Forwarded-For` / `X-Real-IP` 被忽略：3 次提交（无头、`1.2.3.4`、`9.9.9.9`）得到同一 IP 哈希，且不等于伪造 IP 的 HMAC 前缀；
  - SQLi、XSS、LFI、RCE、sqlmap/nikto UA、路径穿越、200KB 超长请求体（含公开表单字段内的 XSS/SQLi）全部被 WAF 拦截，且未在后台产生任何提交。
- ModSecurity 审计日志示例：`941100 / 941110 / 941160`（XSS）、`942100 / 942190 / 942270`（SQLi）、`930100 / 930110 / 930120 / 932160`（路径穿越/文件访问）、`913100`（扫描器 UA）、`200002`（请求体限制）。
- 中文误报抽查：含中文标点、引号、括号、emoji、约 500 字文本、含 `+` 邮箱的查询参数均返回 200。
- PostgreSQL 15：`PORTAL_DB_URL=jdbc:postgresql://...` 下建表、创建/发布、公开提交、后台查询、CSV、审计日志全部成功。
- 生产严格模式负向验证：prod profile + 开发默认密码/密钥启动 → 启动失败：`生产安全配置不完整: PORTAL_APP_SECRET 必须是至少 32 个字符的随机密钥; PORTAL_ADMIN_PASSWORD 必须是至少 12 个字符且非默认值的强密码`。

### 复现 WAF 验证

```bash
# 1) 启动栈（见上文）
# 2) 使用 deploy/.env 中的值运行冒烟脚本
set -a && . deploy/.env && set +a
ADMIN_PASS="$PORTAL_ADMIN_PASSWORD" APP_SECRET="$PORTAL_APP_SECRET" \
  BASE="https://localhost:${WAF_HTTPS_PORT:-8443}" HTTP_BASE="http://localhost:${WAF_HTTP_PORT:-8080}" \
  ./deploy/waf-smoke.sh
# 3) 查看 WAF 审计日志（JSON 行）
docker compose -f deploy/docker-compose.yml logs waf | grep '"transaction"'
```

## 已知限制与后续建议

- `_ft` 令牌为无状态、可重复使用（只证明页面由本服务渲染且满足最短填写时间），不是一次性；更强的反自动化可叠加一次性 nonce、验证码或 Turnstile。
- 仅单管理员账号（来自环境变量）；多账号与 RBAC 未实现。
- 限流为单实例内存态（重启清零、无法水平扩展）；多实例需改用 Redis 等共享存储。
- 本地 Docker Desktop 演示中，WAF 看到的 TCP 源地址是宿主机网关（如 `192.168.65.1`），本机所有请求共享同一 IP 哈希与限流桶；生产若前置 SLB/CDN，需在 WAF 上配置 `SET_REAL_IP_FROM` + `REAL_IP_HEADER` 信任链。
- WAF 自签证书仅用于演示；正式环境应挂载正式证书。
- CRS 使用 PL1 默认配置，未做完整业务误报调优；上线前请用真实流量回归，并在 `deploy/waf/modsecurity-override.conf.template` 中做窄范围规则排除。
- 未实现文件上传、邮件通知、数据保留策略与提交删除接口。
- H2 文件库适合开发/POC；生产建议 PostgreSQL（已实测）并补充备份与迁移工具（如 Flyway）。

## 目录结构

```
pom.xml                             Maven 构建（Spring Boot 4.2.1 / Java 25）
src/main/java/com/jack/publicform/
  config/        PortalProperties、SecurityConfig、WebI18nConfig
  form/          FormRequest、FormPatterns（共享格式常量）、FormSchemaValidator、SubmissionValidator
  i18n/          Messages、PortalLocaleResolver、PageI18n
  model/         FieldType、FieldDef、FormSchema、FormDefinition、FormSubmission 等
  repo/          JdbcClient 仓储（AdminUser / Form / Submission / Audit）
  security/      CSRF/安全头配置、ApiRequestGuardFilter、ApiErrorWriter、RateLimitFilter/Service、
                 LoginThrottleService、AntiSpamService、HmacService、IpHasher、启动校验等
  service/       FormService、SubmissionService、AuditService、CsvExporter、Texts（文本清理）
  web/           公开门户/表单、管理后台页面、管理 API、导出、错误处理
src/main/resources/
  application.yml / application-prod.yml / schema.sql
  messages.properties / messages_en.properties / messages_ja.properties  界面文案（中/英/日）
  templates/     Thymeleaf 模板（templates/admin/ 为后台）
  static/        app.css、portal.js（共享 i18n/CSRF 请求）、builder.js、admin.js
src/test/java/   14 个测试类（102 个测试）；HttpTestSupport / IntegrationTestSupport 为共享测试夹具
deploy/
  Dockerfile                     应用镜像（eclipse-temurin:25-jre，非 root 用户）
  docker-compose.yml             app + waf 编排（prod，内网隔离）
  .env.example                   必需/可选环境变量样例
  waf/proxy_backend.conf.template        覆写 X-Forwarded-For 为 $remote_addr
  waf/modsecurity-override.conf.template CRS 误报调优入口，并放行管理 API 的 PUT/DELETE
  waf-smoke.sh                   WAF 端到端冒烟脚本（52 项检查）
docs/workflow.html                 工作流图（自包含 HTML：架构边界、公开提交、管理后台、状态机、安全纵深、数据模型、参数速查）
docs/workflow-business.pptx        业务视角 PPT（10 页：业务闭环、访客/管理员旅程、真实页面截图、三语界面）
docs/evidence/                   测试证据：REPORT.md、screenshots/（15 张中文 + 26 张多语言）、logs/、导出 CSV
```
