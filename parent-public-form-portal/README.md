# 公开表单门户（Public Form Portal）POC

动态创建公开表单、收集填写结果并进行安全管理的独立 Web 应用 POC。面向公网收集场景设计：前置 **OWASP ModSecurity CRS（nginx）WAF** 作为纵深防御第一层，应用层负责输入校验、输出转义、会话/CSRF、限流、反自动化、审计与隐私保护。

## 功能

- **公开门户** `/`：列出已发布表单。
- **动态表单** `/f/{slug}`：按后台配置动态渲染 10 种字段（TEXT / TEXTAREA / EMAIL / PHONE / NUMBER / DATE / SELECT / RADIO / CHECKBOX / CONSENT），服务端二次校验并在出错时回显已填内容，提交成功后展示参考编号；表单关闭后提示停止收集。
- **表单布局**：构建器支持字段宽度（整行 / 半行 / 三分之一行，同一行按宽度自动排布，移动端强制折叠为单列）、子标题、分割线、分组（Section，可含标题/说明与子元素，不支持嵌套分组）、标题图片（IMAGE 块：PNG / JPEG / WebP 原图上传，单张 ≤ 5 MB，不做任何压缩或缩放，尺寸与质量由上传者决定；管理员在构建器选图后经 `POST /api/admin/uploads`（multipart）上传，原始字节原样存入服务端上传目录，布局 JSON 只保存同源 URL `/uploads/<uuid>.<png|jpg|webp>`，由 `GET /uploads/{name}` 提供；可选图片标题、替代文字与整行 / 半行 / 三分之一宽度；公开页渲染为 `<figure class="pf-image">`，图注居中；无单图数量上限，仅受布局 80 个元素总限）；公开页按布局渲染为 6 列网格，字段仍保持原有 10 种类型与服务端校验。
- **表单预设主题**：6 套封闭预设（品牌红（默认）/ 海洋蓝 / 森林绿 / 琥珀橙 / 紫罗兰 / 石墨黑），仅通过公开表单卡片 `data-theme` 属性切换 `static/css/app.css` 中的静态 CSS 变量，作用于公开表单、提交成功页、已关闭页与暂不可填写页；不支持自定义 CSS/颜色/内联样式。
- **实时编辑预览**：构建器右侧面板随编辑即时渲染表单卡片（标题/描述/提交按钮、主题、子标题、分割线、分组、标题图片与图注、字段宽度、字段控件与选项），支持桌面/手机宽度切换；预览仅用 DOM API + `textContent` 构建，保存并发布后才对公开页生效。
- **表单时效性**：每张表单可选设置开放时间 `opensAt` 与截止时间 `closesAt`（`datetime-local`，分钟精度 `YYYY-MM-DDTHH:mm`，按服务器时区 `PORTAL_TIME_ZONE` 判定的左闭右开区间 `[开放, 截止)`）；三态 `AVAILABLE / NOT_OPEN / EXPIRED`。公开门户卡片显示「开放中 / 未开放 / 已截止」徽章与「开放 … · 截止 …」文案（不可填时按钮为「查看详情」）；未到开放时间或已截止时访问 `/f/{slug}` 显示「暂不可填写」页（状态、说明、服务器时区），且不渲染任何表单控件；提交接口在蜜罐/令牌/字段校验之前直接返回 409（即使持打开期间获得的合法 `_ft` 令牌也会被拒）；后台仪表盘与表单列表在状态列追加时效徽章与时间文案；构建器内嵌两个 `datetime-local` 输入与服务器时区提示，保存时拒绝倒置区间（「截止时间必须晚于开放时间」）；未设置时间的旧表单保持始终可填；相关界面文案中/英/日同步。
- **界面主题**：主色 `#ca2420`、页面底色纯白 `#ffffff`；平台界面配色集中在 `static/css/app.css` 的 `:root` 设计令牌（`--primary` / `--primary-hover` / `--primary-soft` / `--primary-border` / `--primary-rgb` / `--bg`），后台顶栏为 `#ca2420` 红底白字，favicon 同步主色；表单预设主题以 `.form-card[data-theme="…"]` 作用域覆写同一组令牌；无内联样式，兼容 `style-src 'self'`。
- **多语言界面（中文 / English / 日本語）**：平台界面——公开门户、公开表单页、成功/已关闭/错误/429 页面、管理后台（登录、仪表盘、表单列表、构建器、提交列表、详情、审计）、构建器与列表 JS 文案（含确认对话框）、服务端校验错误、API 错误、CSV 同意标签——均支持三种语言，默认中文。页头语言切换链接（`?lang=zh|en|ja`）在同一次响应内切换界面并写入 `lang` Cookie，之后整站生效；非法语言值忽略。**表单内容本身不翻译**：标题、描述、字段标签/占位符/帮助文字/选项、提交按钮文案与成功文案均按创建者录入原样展示（新建表单时的默认按钮/成功文案按创建时的界面语言填入）。
- **管理后台** `/admin`（登录保护）
  - 仪表盘：表单总数与状态分布、提交总数、近 7 天提交、最近提交与最近操作。
  - 可视化构建器：三栏布局（表单结构树 / 字段与元素设置 / 实时预览）；字段增删改、上下移动排序、必填/占位符/帮助文字/约束/选项/字段宽度编辑；子标题、分割线、分组（选中空分组时新增内容放入分组内，选中非空分组时作为同级元素插入其后）、标题图片（选择本地图片即上传原图到 `POST /api/admin/uploads`，不压缩、不改尺寸，服务端按文件头魔数识别 PNG/JPEG/WebP 并以 UUID 命名存盘，单张 ≤ 5 MB；显示缩略图与「已上传 / 已上传：约 X KB」状态；可编辑图片标题、替代文字与宽度）的增删改与移动；选择表单预设主题；保存草稿、发布、关闭、重新开放。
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
| `PORTAL_TIME_ZONE` | 空（JVM/容器时区，通常 UTC） | 表单开放/截止时间判定与展示所用 IANA 时区（如 `Asia/Shanghai`）；非法值启动失败；构建器提示与「暂不可填写」页显示该时区 |
| `PORTAL_UPLOAD_DIR` | `./data/uploads` | 标题图片原图存储目录（容器内默认 `/app/data/uploads`，位于 `portal-data` 卷内与 H2 库同卷持久化）；需对运行用户可写 |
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
- **API 守卫**（`ApiRequestGuardFilter`）：`/api/*` 带请求体时仅接受 `application/json`（否则 415 JSON）；超过 `max-api-body-size`（256KB）返回 413 JSON；流式计数防止分块传输绕过。唯一例外是 `POST /api/admin/uploads`：仅接受 `multipart/form-data`（其它 Content-Type 直接 415「请使用 multipart/form-data 上传图片」）；守卫在 Tomcat 解析 multipart 之前只按请求头判定：`Transfer-Encoding: chunked` 且无 `Content-Length` 的上传返回 411 JSON「上传图片需提供 Content-Length 请求头」，请求体超过 6 MB 上限返回 413 JSON「图片不能超过 5 MB」；6 MB 以内放行到 MVC，由 `AdminUploadController` 按文件头魔数与 5 MB 单图上限校验（超 5 MB 同样返回 413 JSON）。Servlet multipart 上限同步设为 `max-file-size=6MB`、`max-request-size=6MB`（等于守卫上限），使到达 Tomcat 解析器的请求不会触发其 HTML 错误页；守卫解析语言只用 `lang` Cookie（不调 `resolveLocale`，避免 `getParameter` 在过滤器阶段让 Tomcat 提前解析 multipart 并在 MVC 之外抛错）。
- **公开提交防护**：蜜罐字段 `_hp`；无状态 HMAC 表单令牌 `_ft`（时间戳 + 随机数 + HMAC，绑定表单 ID，最短填写 1.5s、最长 12h）；按 IP 哈希 + slug 的滑动窗口限流（默认 5 次/分钟，超限 429 + `Retry-After`）。
- **时效强制在服务端**：`FormTiming` 以服务端时钟 + 配置时区判定 `[opensAt, closesAt)`（开到点含、截止点不含）；未开放/已截止时 GET `/f/{slug}` 不输出表单控件、`_ft` 与 `_csrf`，POST `/f/{slug}` 在蜜罐、令牌与字段校验之前直接 409 返回「暂不可填写」页（表单状态优先于时效：已关闭表单仍走原「已停止收集」页）；时间只接受严格 `uuuu-MM-dd'T'HH:mm`（拒绝秒、时区后缀、`24:00`、非法日期、空格分隔），构建器 `datetime-local` 仅作输入便利，判定从不信任客户端时间。
- **时间显示统一**：后台全部时间（仪表盘、表单列表、提交列表/详情、审计日志）与 CSV 导出文件名日期统一按 `portal.time-zone` 渲染（`Fmt` 依赖 `FormTiming.zone()`，不再使用 JVM 默认时区或 UTC 日期）。
- **乐观锁并发编辑**：`PUT /api/admin/forms/{id}` 接受可选的 `version`（构建器保存时自动携带当前版本）；版本落后或并发更新时条件更新（`WHERE id = ? AND version = ?`）影响 0 行，返回 409「表单已被其他人修改，请刷新页面后重试」（`api.form.versionConflict`，中/英/日），不覆盖他人修改；发布/关闭/重新开放/删除草稿同样走条件更新。
- **审计事务隔离**：`AuditService.record` 以 `REQUIRES_NEW` 独立事务写入并捕获写入失败（仅记 error 日志）：审计行不随业务事务回滚而丢失，审计写入失败也不会中断或污染业务事务（PostgreSQL 下单条语句失败会中止整个事务）。
- **输入校验与输出转义**：字段级类型/长度/正则/数值/日期/选项校验与规范化；表单 schema 校验；Thymeleaf 默认 HTML 转义，无 `th:utext`；API 错误统一 JSON 且不含堆栈。
- **布局与预设主题安全**：主题是服务端枚举 `FormTheme`（`DEFAULT/OCEAN/FOREST/AMBER/VIOLET/GRAPHITE`），未知值在 JSON 反序列化阶段即被拒绝（400），`data-theme` 只输出枚举小写 id，主题样式只存在于静态 `app.css` 的固定 `[data-theme="…"]` 作用域内；布局由 `FormSchemaValidator` 规范化并限制（最多 80 个布局元素、10 个分组、20 个子标题、20 条分割线；子标题/分组标题/图片标题/替代文字 ≤120 字符、分组说明 ≤300 字；每个字段必须且只能出现一次；禁止空分组、嵌套分组、引用未知字段）；标题图片的 `image` 只接受 `^/uploads/<uuid>\.(png|jpg|webp)$` 形式的本服务上传 URL（拒绝外部 URL、data URI、SVG、路径穿越或其它扩展名）；上传接口只按文件头魔数识别 PNG/JPEG/WebP（不信任客户端 MIME 与文件名），以服务端 UUID + 识别出的扩展名 `CREATE_NEW` 写入 `portal.upload.dir`；`GET /uploads/{name}` 仅接受同一 UUID 正则并只读取该目录内的普通文件，响应带 `X-Content-Type-Options: nosniff` 与 `Cache-Control: max-age=31536000, public, immutable`；所有布局文本经 Thymeleaf `th:text` 转义；构建器实时预览完全通过 `document.createElement` / `textContent` 构建（不使用 `innerHTML`），不引入任何内联脚本或样式，CSP 保持不变（`img-src 'self' data:` 允许同源 `/uploads` 图片）。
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
| GET / POST | `/f/{slug}` | 公开 | 渲染 / 提交表单；未开放或已截止时 GET 返回「暂不可填写」页（无表单控件），POST 返回 409 |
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
| POST | `/api/admin/uploads` | 管理员 + CSRF | 标题图片原图上传（`multipart/form-data`，字段 `file`，PNG/JPEG/WebP ≤ 5 MB；返回 `{url, size, contentType}`，201） |
| GET | `/uploads/{name}` | 公开 | 读取已上传的标题图片（严格 UUID 文件名，`immutable` 长缓存 + `nosniff`；未知/非法名 404） |

所有公开与后台 GET 页面以及 `/f/{slug}` 支持 `?lang=zh|en|ja` 切换界面语言（写入 `lang` Cookie，并在语言链接中保留 `ref` 等页面参数）。

## 数据模型（`src/main/resources/schema.sql`）

- `admin_user`：管理员（BCrypt 哈希、启用状态）。
- `form_def`：表单定义（slug、状态 DRAFT/PUBLISHED/CLOSED、schema_json、settings_json、版本号、时间戳）。
- `form_submission`：提交记录（参考编号、表单版本、data_json、提交时间、IP 哈希、User-Agent）。
- `audit_log`：审计日志（操作者、动作、目标、详情、IP 哈希、时间）。

`schema_json` 内的 `fields` 定义字段，`layout` 保存布局树（字段引用与宽度、子标题、分割线、一级分组及其子元素、标题图片块 `{kind:"IMAGE", width, image, title?, alt?}`，其中 `image` 为上传图片的同源 URL（如 `/uploads/3f2c…-….png`，原始文件存于 `portal.upload.dir`））；`settings_json` 保存 `submitButtonLabel`、`successMessage`、`theme`、`opensAt`、`closesAt`（后两者为可空字符串）。旧记录缺少 `layout`、`theme`、`opensAt`、`closesAt` 时读取自动降级为按 `fields` 顺序的平铺单列布局、`DEFAULT` 主题与始终可填（无时间窗口），编辑保存后补全规范化结构；`image`/`alt` 为空时不写入 JSON（`@JsonInclude(NON_EMPTY)`），旧表单 JSON 结构不变。

每次保存/发布/关闭/重新开放都会递增 `version`，并以条件更新 `WHERE id = ? AND version = ?` 保证并发保存不覆盖（0 行 → 409；`PUT /api/admin/forms/{id}` 可携带读取时的 `version`，构建器已自动携带）；提交记录保存当时的 `form_version` 与字段答案快照（`data_json`），后续编辑不影响历史数据。

## 测试与验证

- 单元/集成测试：`mvn -B test` → **142 个测试全部通过（22 个测试类）**（schema 与布局校验、提交校验、反垃圾令牌、限流、CSV 导出、管理 API、公开提交流程、登录/锁定流程、安全加固 HTTP 测试、后台页面转义与分页）。其中 2026-12-29 标题图片改为原图上传（无压缩）后：`FormSchemaValidatorTest` 22 个（图片块规范化与嵌套、多张上传图片均接受、非法 `image` 逐条文案：缺图 / 外部 URL / data URI / `.svg` / 路径穿越 / 非小写 UUID、标题与 alt 超长）、`TitleImageFlowTest` 5 个（multipart 上传 201 且落盘字节一致、`GET /uploads` 返回原字节 + `image/png` + `immutable` 长缓存 + `nosniff`、表单经 API 校验/落库/发布渲染为 `<figure class="pf-image w-full|w-half">` 且 `alt`/标题 XSS 文本被转义、编辑页回显 `IMAGE` 块与上传控件、非法图片引用 400 且不落库、匿名 401 / 缺 CSRF 403 / 文本与 SVG 400 / 空文件与缺失 `file` 部件 400 / 超 5 MB 413 / JSON 与 `text/plain` 提交 415 / 失败后上传目录为空、按魔数而非文件名识别 `.jpg`/`.webp`、不存在或非法上传名 404）；2026-12-29 全量 smoke 修复超限上传返回 Tomcat HTML 413 的缺陷后新增 `UploadHttpTest` 3 个（真实 Servlet 容器随机端口：5 MB 整图上传 201 并经 `/uploads` 原字节取回且响应头齐全；5 MB+1 与 6.5 MB 超限返回 JSON 413 而非 Tomcat HTML 错误页且不落盘；`Transfer-Encoding: chunked` 无 Content-Length 上传返回 JSON 411 且不落盘）并全量重跑 142 个测试全部通过（22 个测试类），详见 [logs/surefire-summary-smoke-20261229.txt](docs/evidence/logs/surefire-summary-smoke-20261229.txt) 与 [logs/mvn-test-smoke-20261229.log](docs/evidence/logs/mvn-test-smoke-20261229.log)；`MessageBundleTest` 继续保证三语键集合、占位参数与 JS `t()` 键一致。详见 [logs/surefire-summary-image-upload-20261229.txt](docs/evidence/logs/surefire-summary-image-upload-20261229.txt) 与 [logs/mvn-test-image-upload-20261229.log](docs/evidence/logs/mvn-test-image-upload-20261229.log)（当日更早的 data URI + 浏览器压缩版实现的 136 个测试日志保留为 `logs/*title-image-20261229*` 历史）。2026-12-29 评审 P1 修复新增：`AdminFormApiTest` +2（携带过期 `version` 的 PUT 返回 409 且不落库、刷新版本后成功；同一快照的两次并发更新与过期版本的草稿删除仅首个成功，后到者被拒）；`AuditIsolationFlowTest` 1 个（外层事务回滚后独立提交的审计行仍保留）；`AuditFailureFlowTest` 1 个（审计写入抛异常时表单创建/发布/提交仍正常落库且无审计行）；`AdminTimeZoneFlowTest` 1 个（`portal.time-zone=Pacific/Kiritimati` 下后台仪表盘/表单列表/提交列表/提交详情/审计 5 个页面时间渲染及 CSV 导出文件名日期均按配置时区，而非宿主 `Asia/Shanghai` 或 UTC），详见 [logs/surefire-summary-p1-fixes-20261229.txt](docs/evidence/logs/surefire-summary-p1-fixes-20261229.txt) 与 [logs/mvn-test-p1-fixes-20261229.log](docs/evidence/logs/mvn-test-p1-fixes-20261229.log)。2026-12-26 新增：布局 `FormSchemaValidatorTest` +5（布局推导、规范化、字段引用/结构/数量限制）、`LayoutThemeFlowTest` 6 个（布局与主题经 API 存入并按布局渲染、旧数据无 layout/theme 降级与编辑页补全、旧 JSON 反序列化默认值、非法主题/布局被拒、布局文本 XSS 转义、构建器页面嵌入主题/布局/预览标记）；表单时效性 `FormTimingTest` 5 个（时区换算与 `[开放, 截止)` 边界、空白时区回退系统时区与非法时区 fail-fast、时间格式化与 `Asia/Shanghai (UTC+08:00)` 时区展示、严格时间解析拒绝秒/时区后缀/`24:00`/非法日期、中英日窗口文案）、`FormSchemaValidatorTest` +2（时间窗口去空格规范化与缺省为 null、非法/倒置区间错误文案含英文 locale）、`FormTimeWindowFlowTest` 6 个（未开放表单「暂不可填写」页与 409 + 门户/后台徽章 + 英日文案、已截止表单拒绝打开期间取得的合法令牌与蜜罐提交、开放窗口正常提交并展示时间文案、单边时间仅展示部分文案、构建器嵌入两个 `datetime-local` 与服务器时区提示 + API 校验非法格式/倒置区间且不落库、旧表单无时间字段反序列化与页面渲染仍始终可填）。详见 [logs/surefire-summary-timewindow-20261226.txt](docs/evidence/logs/surefire-summary-timewindow-20261226.txt) 与 [logs/mvn-test-timewindow-20261226.log](docs/evidence/logs/mvn-test-timewindow-20261226.log)。
- 标题图片原图上传浏览器 E2E（2026-12-29，本地 jar + 独立临时 H2 + 独立上传目录，Playwright 1.60 + Chromium Headless Shell 136，`http://127.0.0.1:18081`）：15 个记录步骤跑通 登录 → 新建页断言「标题图片」按钮、`accept="image/png,image/jpeg,image/webp"`、提示含「单张不超过 5 MB；按原图上传、不压缩，尺寸与质量由你决定」→ 加字段 + 加图片块（结构树 `▧ 标题图片`、预览占位「尚未选择图片」）→ 选 `text/plain` 与 5.5 MB 伪 PNG 均被客户端拦截（`仅支持 PNG、JPEG、WebP 图片` / `图片不能超过 5 MB`，0 次上传请求、文件框清空）→ 上传 **2880×1040、418,926 字节** 的原图 PNG：`POST /api/admin/uploads` 201（请求 `multipart/form-data` + `X-XSRF-TOKEN`），返回 `/uploads/<uuid>.png`，`size=418926`；缩略图与预览 `naturalWidth×naturalHeight=2880×1040`（不缩放不压缩），状态「已上传：约 409 KB」；本地磁盘文件 sha256 与原图一致（`d371723b…065f37`）→ 标题/替代文字/半行宽度同步（结构树「标题图片 · 半行」）→ 保存 `POST /api/admin/forms` 请求体仅 **613 字节**（只含 URL，无 `data:image`）→ 刷新回读 `IMAGE` 块 `image` 为同一 URL、状态「已上传」→ 发布 `/f/spring-family` → `GET /uploads/<uuid>.png` 200、`image/png`、`Content-Length: 418926`、`Cache-Control: max-age=31536000, public, immutable`、`nosniff`，响应体 sha256 与原图一致 → 公开页桌面 1440px：`figure.pf-image.w-half`、`grid-column: span 3`、图宽占网格 **0.49**、`naturalWidth=2880` 原尺寸加载、圆角 12px、`alt`/图注正确、无横向溢出 → 390px 手机：`span 6`、图宽占网格 **1.00**、`scrollWidth=390` 无溢出 → 上传目录仅有 1 个文件（失败上传不留孤儿）→ 缺图保存被服务端 400 拒绝（`表单配置校验失败 · 布局元素 #2：请选择图片`）；全程 **0 console error / 0 warning / 0 pageerror / 0 失败请求**（2 条有意触发的 400 预期拒绝计入 `expectedRejections`），截图 `titleimage-01`…`titleimage-04`，报告 [logs/titleimage-e2e-result-20261229.json](docs/evidence/logs/titleimage-e2e-result-20261229.json)，运行日志 [logs/titleimage-e2e-run-20261229.log](docs/evidence/logs/titleimage-e2e-run-20261229.log)，详见 [docs/evidence/REPORT.md](docs/evidence/REPORT.md)。
- 表单时效性浏览器 E2E（2026-12-26，本地 jar + 独立临时 H2，Playwright 1.60 + Chromium Headless Shell 136，`http://127.0.0.1:18081`）：单脚本跑通 登录 → 构建器断言 `datetime-local` 输入与含服务器时区 `Asia/Shanghai (UTC+08:00)` 的提示文案 → 倒置区间保存被拒（`截止时间必须晚于开放时间`，无表单落库）→ 经真实构建器 UI 新建并发布 4 张表单（开放中 / 未开放 / 已截止 / 稍后截止，刷新后回读时间值一致）→ 匿名门户桌面/390px 手机视图（无横向溢出、卡片逐行堆叠）断言「开放中 / 未开放 / 已截止」徽章、时间文案与按钮（填写表单 / 查看详情），英文 `lang=en` 下徽章与文案切换 → 未开放与已截止表单访问 `/f/{slug}` 显示「暂不可填写」页（无任何表单控件，含服务器时区说明；英文页同步验证），带 CSRF Cookie/头的 POST 直接 409 → 开放窗口表单等待最短填写时间后提交成功并展示参考编号 → **回放场景**：先打开可填表单拿到合法 `_ft` 令牌，管理员在构建器把截止时间改到过去并保存（保持已发布，版本 v3），公开页仍用原令牌提交被 409 拒绝并落到「已截止」页，后台提交数 0 → 后台仪表盘与表单列表显示时效徽章与时间文案（开放中表单提交数 1，其余 0）；全程 **0 console error / 0 warning / 0 pageerror / 0 失败请求**（仅 8 条有意触发的 400/409 预期拒绝），截图 `timewindow-01`…`timewindow-11`，报告 [logs/timewindow-e2e-result-20261226.json](docs/evidence/logs/timewindow-e2e-result-20261226.json)，运行日志 [logs/timewindow-e2e-run-20261226.log](docs/evidence/logs/timewindow-e2e-run-20261226.log)，详见 [docs/evidence/REPORT.md](docs/evidence/REPORT.md)。
- 布局/主题/预览浏览器 E2E（2026-12-26，本地 jar + 临时 H2，Playwright 1.60 + Chromium Headless Shell 136，`http://127.0.0.1:18081`）：单脚本跑通 登录 → 构建器新建（填标题/路径/描述/按钮文案、选森林绿主题、加子标题、半行 TEXT/NUMBER、分割线、空分组→放入 PHONE/EMAIL/CONSENT→选中非空分组后添加同级 TEXTAREA 备注）→ **保存前**逐步断言实时预览同步更新（主题 `forest`、标题/描述/提交按钮、子标题、分割线、分组说明、空分组占位提示、半行字段、同级顺序）→ 手机预览切换（340px 舞台、字段逐行堆叠）→ 保存跳转后刷新验证服务端回读（9 个结构项、3 个分组子项、主题 `FOREST`、6 字段）→ 发布（`/f/family-day`，slug 锁定）→ 公开页断言（`data-theme="forest"`、`--primary: #047857`、提交按钮 `rgb(4, 120, 87)`、白底、半行字段同行 / 全行字段独占一行、无内联样式）→ 390px 视口无横向滚动且全部字段逐行占满所在网格 → 等待令牌最短填写时间后提交 6 个字段 → 成功页保留森林绿主题与参考编号 → 后台提交列表 1 行；全程 **0 console error / 0 warning / 0 pageerror / 0 失败请求**，截图 `layout-01`…`layout-08`，报告 [logs/layout-e2e-result-20261226.json](docs/evidence/logs/layout-e2e-result-20261226.json)，详见 [docs/evidence/REPORT.md](docs/evidence/REPORT.md)。
- 多语言测试：`MessageBundleTest`（3 套消息束键集合一致、`MessageFormat` 占位参数一致、模板/JS 引用的 `t('...')` 键存在）、`I18nHttpTest`（真实 HTTP：`?lang=` 同响应切换与 `Set-Cookie` 属性、`/error` 404 与 CSRF 403 页随 Cookie/参数切换）、`I18nFlowTest`（默认中文、中/英/日门户与后台页面、提交成功/详情/CSV 同意标签、服务端校验与 API 错误、默认表单设置按创建语言、不支持语言回退）、以及 `FormSchemaValidatorTest` / `SubmissionValidatorTest` 中的中/英/日错误文案断言。
- 浏览器端到端（内置浏览器 + 本地 jar + H2）：登录 → 构建器新建/排序/删除/保存/发布 → 公开填写 → 成功页参考编号 → 后台列表/详情/CSV（BOM、公式中和）→ 关闭/重新开放 → 服务端 422 校验回显 → 审计日志；全程控制台 0 error / 0 warn。
- 真实浏览器截图 E2E（Playwright 1.60 + Chromium，经 WAF 栈 HTTPS）：中文基础流程 17 步（15 张截图）；多语言流程 **26 步全部 PASS**（0 error / 0 warn / 0 pageerror；故意触发的 422/404/429 单独计入 `expectedHttpErrors`），覆盖中/日/英界面切换与同响应渲染、Cookie 持久化、构建器 JS 文案与默认值、英/日校验回显、日文提交成功页、后台提交/详情/审计/仪表盘、关闭确认对话框（英文 `window.confirm`）、已关闭/404/429 页面的多语言，共 26 张截图（`i18n-01`…`i18n-26`）、`i18n-browser-e2e-report.json` 与英/日 CSV 同意列对照（`Agreed` / `同意済み`），详见 [docs/evidence/REPORT.md](docs/evidence/REPORT.md)。2026-12-20 代码质量重构（重复代码与坏味道清理）与主题改版（主色 `#ca2420`、白色底）后已重建镜像并全量重跑：单测 102（2026-12-26 布局/主题/预览功能后增至 113，表单时效性功能后增至 126，2026-12-29 评审 P1 修复后增至 131，标题图片功能后增至 136，2026-12-29 标题图片改为原图上传后为 139，2026-12-29 全量 smoke 修复上传守卫后为 142）、WAF 冒烟 52 项、中文 17 步与多语言 26 步全部通过，`docs/evidence/` 下的截图与日志均为重跑后刷新；2026-12-29 全量 smoke 再次用最新代码重建 WAF 栈并重跑 WAF 冒烟 52 项（PASS=52 FAIL=0，[logs/waf-smoke-20261229.txt](docs/evidence/logs/waf-smoke-20261229.txt)）与经 WAF 的标题图片上传回归 31 项（PASS=31 FAIL=0，[logs/waf-upload-regression-20261229.txt](docs/evidence/logs/waf-upload-regression-20261229.txt)）。
- WAF 冒烟脚本：`ADMIN_PASS=... APP_SECRET=... ./deploy/waf-smoke.sh` → **52 项检查全部 PASS**：
  - HTTP→HTTPS 301、HSTS / CSP / X-Frame-Options / nosniff / Referrer-Policy、`Server: nginx`；
  - `XSRF-TOKEN`、`JSESSIONID` 的 Secure / HttpOnly / SameSite 标志；
  - 管理员登录、API 创建与发布、经 WAF 的 `PUT` 更新已发布表单（200，版本递增到 3）、创建并 `DELETE` 草稿（204）、中文公开提交入库、后台列表与 CSV（BOM + 中文答案）；
  - 伪造 `X-Forwarded-For` / `X-Real-IP` 被忽略：3 次提交（无头、`1.2.3.4`、`9.9.9.9`）得到同一 IP 哈希，且不等于伪造 IP 的 HMAC 前缀；
  - SQLi、XSS、LFI、RCE、sqlmap/nikto UA、路径穿越、200KB 超长请求体（含公开表单字段内的 XSS/SQLi）全部被 WAF 拦截，且未在后台产生任何提交。
- 经 WAF 的标题图片上传回归（2026-12-29，nginx + ModSecurity CRS → 重建后的 prod 应用容器，`https://localhost:18443`，**31 项检查全部 PASS**，见 [logs/waf-upload-regression-20261229.txt](docs/evidence/logs/waf-upload-regression-20261229.txt)）：2880×1040、418,926 字节原图 PNG 经 WAF 上传 201（`size=418926`、`image/png`、`/uploads/5127f61d-4d1d-47b1-9dab-6c1ad5559c3e.png`）→ 匿名经 WAF `GET` 200、`image/png`、`Content-Length: 418926`、`max-age=31536000, public, immutable`、`nosniff`，响应体与容器卷 `/app/data/uploads/<uuid>.png` 的 sha256 均与原图一致（`d371723b…065f37`，无压缩）→ 经 WAF 创建含 `IMAGE` 块（半行）表单 201、发布 200、匿名 `/f/waf-upload-image-…` 200 且含 `<figure class="pf-image w-half">`、`src`、`alt`、`<figcaption>` → 5 MB 整图经 WAF 201；5 MB+1 / 5.5 MB / 6.5 MB（超 6 MB 守卫上限）经 WAF 均返回 JSON 413 `{"message":"图片不能超过 5 MB"}`（无 nginx 502 / Tomcat HTML 页）；非图片 400「仅支持 PNG、JPEG、WebP 图片」；JSON POST 415「请使用 multipart/form-data 上传图片」→ HTTP/1.1 chunked 客户端上传经 nginx 请求缓冲补齐 Content-Length 后 201（HTTP/2 禁止 `Transfer-Encoding`，400 由 nginx 协议层拒绝；直连容器的 chunked 上传返回 JSON 411 已由 `UploadHttpTest` 与本地 jar 验证覆盖）。同日直连本地 jar（`http://127.0.0.1:18082`）的同类 24 项检查同样全部 PASS（见 [logs/local-upload-guard-20261229.txt](docs/evidence/logs/local-upload-guard-20261229.txt)）。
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
- 标题图片只做单图原样存储：不压缩、不缩放、不生成缩略图或多尺寸，也没有上传管理页与孤儿文件清理（删除或替换图片块、删除表单后，旧文件仍留在上传目录）；大图会增加公开页流量（单张硬上限 5 MB）；上传目录是本地磁盘（`PORTAL_UPLOAD_DIR`），多实例部署需共享卷或改用对象存储；未实现邮件通知、数据保留策略与提交删除接口。
- H2 文件库适合开发/POC；生产建议 PostgreSQL（已实测）并补充备份与迁移工具（如 Flyway）。
- 表单主题仅支持 6 套预设（封闭枚举，保证安全与 CSP 兼容），不支持自定义颜色/CSS；布局仅支持一级分组（不支持嵌套分组），分组内字段与顶层字段共用同一 6 列网格。
- 布局/主题/实时预览的 2026-12-26 浏览器 E2E 针对本地 jar + H2 运行（`http://127.0.0.1:18081`）；2026-12-29 全量 smoke 已用最新代码重建 Docker WAF 栈并重跑 52 项 WAF 冒烟（PASS=52 FAIL=0）与经 WAF 的标题图片上传回归（31 项 PASS），布局/主题 E2E 本身未在 WAF 栈上重跑。
- 表单时效性仅支持单一时区（`PORTAL_TIME_ZONE` 或 JVM/容器时区）与分钟精度，区间固定为左闭右开 `[开放, 截止)`，不支持重复排期（每周 / 节假日）、按填写者本地时区判定或暂停/顺延；表单状态 `CLOSED`（停止收集）优先于时间窗口。时效性浏览器 E2E 同样针对本地 jar + 独立临时 H2 运行（开发 profile 的 `spring.datasource.url` 固定为 `./data/portal`，E2E 用 `SPRING_DATASOURCE_URL` 指向 `/tmp` 临时库隔离），未重建 Docker WAF 栈。
- 标题图片规格：PNG / JPEG / WebP（按文件头魔数识别，SVG 与外链拒绝），单张 ≤ 5 MB，原图存盘不压缩不缩放（质量与尺寸由上传者自行把握），图片标题与替代文字各 ≤ 120 字符；文件以服务端 UUID 命名，表单 JSON 只保存 URL，因此保存请求体仅约 600 字节（实测 613 字节），不再占用 WAF 128KB 非文件请求体额度；上传本身是 multipart（落在 WAF `MODSEC_REQ_BODY_LIMIT=13107200` 即 12.5MB 约束内，5MB 单图上限留有充裕余量）。标题图片浏览器 E2E 针对本地 jar + 独立临时 H2 + 独立上传目录运行；2026-12-29 全量 smoke 已重建 WAF 栈并经 WAF 完成真实 multipart 上传回归（31 项 PASS，含 5 MB/5.5 MB/6.5 MB 边界返回 JSON 413 与匿名取回原图），见 [logs/waf-upload-regression-20261229.txt](docs/evidence/logs/waf-upload-regression-20261229.txt)。

## 目录结构

```
pom.xml                             Maven 构建（Spring Boot 4.2.1 / Java 25）
src/main/java/com/jack/publicform/
  config/        PortalProperties、SecurityConfig、WebI18nConfig
  form/          FormRequest、FormPatterns（共享格式常量）、FormSchemaValidator、FormTiming（开放/截止时间判定与时区展示）、SubmissionValidator
  i18n/          Messages、PortalLocaleResolver、PageI18n
  model/         FieldType、FieldDef、FormSchema、LayoutBlock/LayoutBlockKind/FieldWidth、FormTheme、FormAvailability、FormDefinition、FormSubmission 等
  repo/          JdbcClient 仓储（AdminUser / Form / Submission / Audit）
  security/      CSRF/安全头配置、ApiRequestGuardFilter、ApiErrorWriter、RateLimitFilter/Service、
                 LoginThrottleService、AntiSpamService、HmacService、IpHasher、启动校验等
  service/       FormService、SubmissionService、AuditService、CsvExporter、Texts（文本清理）、ImageStorage（标题图片原图存储）
  web/           公开门户/表单、管理后台页面、管理 API（含 AdminUploadController）、UploadController（/uploads 读取）、导出、错误处理
src/main/resources/
  application.yml / application-prod.yml / schema.sql
  messages.properties / messages_en.properties / messages_ja.properties  界面文案（中/英/日）
  templates/     Thymeleaf 模板（templates/admin/ 为后台；form-fields.html 为递归布局渲染片段；form-unavailable.html 为未开放/已截止提示页）
  static/        app.css（含 6 套预设主题变量作用域）、portal.js（共享 i18n/CSRF 请求）、builder.js（结构树/编辑/实时预览）、admin.js
src/test/java/   22 个测试类（142 个测试）；HttpTestSupport / IntegrationTestSupport 为共享测试夹具
deploy/
  Dockerfile                     应用镜像（eclipse-temurin:25-jre，非 root 用户）
  docker-compose.yml             app + waf 编排（prod，内网隔离）
  .env.example                   必需/可选环境变量样例
  waf/proxy_backend.conf.template        覆写 X-Forwarded-For 为 $remote_addr
  waf/modsecurity-override.conf.template CRS 误报调优入口，并放行管理 API 的 PUT/DELETE
  waf-smoke.sh                   WAF 端到端冒烟脚本（52 项检查）
docs/workflow.html                 工作流图（自包含 HTML：架构边界、公开提交、管理后台、状态机、安全纵深、数据模型、参数速查）
docs/workflow-business.pptx        业务视角 PPT（10 页：业务闭环、访客/管理员旅程、真实页面截图、三语界面）
docs/evidence/                   测试证据：REPORT.md、screenshots/（15 张中文 + 26 张多语言 + 8 张布局/主题/预览 + 11 张时效性 + 4 张标题图片）、logs/、导出 CSV
```
