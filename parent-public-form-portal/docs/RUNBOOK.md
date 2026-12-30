# 运维手册（Runbook）— Public Form Portal 1.0.0

面向 `deploy/docker-compose.yml` 生产栈（`waf` → `app` → `db`）的部署、轮换、备份、迁移、观测与排障手册。开发/测试方式见 [README](../README.md)。

## 1. 拓扑与数据位置

```
浏览器 ──HTTP/HTTPS──▶ waf（发布端口，edge+backend 网络）
                         │ http://app:8080
                         ▼
                       app（仅 backend 内网；read_only 根文件系统）──JDBC──▶ db（postgres:15，仅 backend）
```

| 组件 | 镜像（digest 锁定） | 卷 / 端口 | 健康检查 |
| --- | --- | --- | --- |
| `waf` | `docker.1ms.run/owasp/modsecurity-crs:nginx@sha256:b27e13…f81f`（可用 `WAF_IMAGE` 覆盖） | 发布 `${WAF_HTTP_PORT:-8080}` / `${WAF_HTTPS_PORT:-8443}`；模板 `deploy/waf/*.template` 只读挂载 | `curl -fsS http://127.0.0.1:8080/healthz` |
| `app` | `public-form-portal:1.0.0`（本地构建，thin jar 布局，入口 `java -jar app.jar`） | 卷 `portal-data:/app/data`（上传目录 `/app/data/uploads`）；tmpfs `/tmp` 128m（`noexec,nosuid`）；uid/gid `10001:10001`；限制 1.5 CPU / 768 MB | bash `/dev/tcp` 请求 `127.0.0.1:8080/actuator/health` 并匹配 `"status":"UP"` |
| `db` | `postgres:15@sha256:868b5e…1ccd` | 卷 `pgdata:/var/lib/postgresql/data`；限制 1.0 CPU / 512 MB | `pg_isready -U "$POSTGRES_USER" -d "$POSTGRES_DB"` |

- 启动顺序由 `depends_on: condition: service_healthy` 保证：`db` 健康 → `app`（Flyway 迁移 + 管理员初始化）→ `waf`。
- 只有 `waf` 发布宿主机端口；`app` 与 `db` 只在 `internal: true` 的 `backend` 网络中，外部不可达。
- 所有服务 `restart: unless-stopped`、`no-new-privileges:true`、json-file 日志轮转 `max-size=10m, max-file=3`。
- app 的 `prod` profile（`SPRING_PROFILES_ACTIVE=prod`）开启：严格启动校验、Cookie `Secure`、HSTS、ECS JSON 日志、Tomcat access log 到 stdout、`server.forward-headers-strategy=framework`、`PORTAL_ADMIN_*` 与 `PORTAL_APP_SECRET` 均为必填占位符。

## 2. 首次部署与升级

前置：JDK 25、Maven 3.9+、Docker Compose v2。

```bash
# 1) 构建并过全部门禁（单元/集成测试 168 个、JaCoCo 行≥90%/分支≥75%、SpotBugs 0）
mvn -B -o clean verify

# 2) 准备环境变量（不要提交 deploy/.env）
cp deploy/.env.example deploy/.env   # 至少设置 PORTAL_ADMIN_PASSWORD / PORTAL_APP_SECRET / PORTAL_DB_PASSWORD

# 3) 构建镜像并启动
docker compose -f deploy/docker-compose.yml --env-file deploy/.env up -d --build
docker compose -f deploy/docker-compose.yml --env-file deploy/.env ps

# 4) 验证
curl -fsS https://localhost:18443/actuator/health   # 期望 {"groups":["liveness","readiness"],"status":"UP"}
```

- `docker compose` 在缺少 `PORTAL_ADMIN_PASSWORD`、`PORTAL_APP_SECRET` 或 `PORTAL_DB_PASSWORD` 时直接拒绝渲染配置。
- `prod` 启动校验（`SecurityStartupValidator`）失败会直接终止启动，错误形如 `生产安全配置不完整: …`：`PORTAL_APP_SECRET` 至少 32 字符且不得以 `dev-only-` 开头；`PORTAL_ADMIN_PASSWORD` 至少 12 位、非 `Admin#Dev2026`、满足密码策略（大写/小写/数字/符号至少 3 类，不含用户名）；`PORTAL_DB_URL` 必须以 `jdbc:postgresql:` 开头；Cookie Secure 与 HSTS 必须开启。
- 升级流程：`mvn -B -o clean verify` → 备份（见 §4）→ 更新代码/镜像 → `docker compose ... up -d --build`。`app` 重启时 Flyway 自动执行新增迁移；`waf` 无需重建，除非 WAF 模板或镜像 digest 变更。
- 镜像构建采用 Spring Boot 4.2 `jarmode=tools extract --layers` 分层：镜像内为 thin `app.jar` + 同级 `lib/`（101 个依赖 jar），入口是 `java -jar app.jar`（不是 `JarLauncher`，该布局下无 loader 类）。只改应用代码时依赖层不变。

## 3. 密钥与凭据轮换

所有密钥只存在于 `deploy/.env`（或 `--env-file` 指向的文件，权限 600）；**不要**把含真实值的 `docker compose up` 输出或环境导出写进仓库/证据。

### 3.1 管理员密码（`PORTAL_ADMIN_PASSWORD`）

`AdminAccountInitializer` 每次启动都会比对库中的管理员记录：密码或显示名与环境变量不一致时重新 BCrypt 编码并更新（同一用户名只有一行，不会重复建号），幂等（相同配置重复启动不重写哈希）。已由 `AdminPasswordRotationTest` 覆盖。

1. 编辑 `deploy/.env` 中的 `PORTAL_ADMIN_PASSWORD`（同样受策略约束）。
2. `docker compose -f deploy/docker-compose.yml --env-file deploy/.env up -d app`（只重建 app）。
3. 旧密码立即失效；app 重启使内存会话清空，所有管理员需重新登录。

> 忘记密码：直接改 `PORTAL_ADMIN_PASSWORD` 后重建 app 即可恢复（无需改库）。登录锁定（连续 5 次失败锁 10 分钟）是内存态，重启 app 即清除。

### 3.2 应用密钥（`PORTAL_APP_SECRET`）

用于 `_ft` 表单令牌的 HMAC 与 IP 哈希（`client-ip` 域分离）。轮换影响：

- 轮换前已渲染但尚未提交的公开表单页面，其 `_ft` 令牌在新密钥下校验失败，提交会被拒绝，需刷新页面重填（令牌最短填写 1.5s 计时重新开始）。
- `form_submission.ip_hash` 与 `audit_log.ip_hash` 为新旧口径混合，跨轮换无法比对同一 IP。

流程：选低峰期改 `.env` → `up -d app`。无需迁移数据。

### 3.3 数据库密码（`PORTAL_DB_PASSWORD`）

`POSTGRES_PASSWORD` 只在 `pgdata` 卷**首次初始化**时生效；已有卷时只改 `.env` 会立刻导致 app 认证失败。必须两步都做：

```bash
# 1) 先在库内改口令（容器内本地连接免密；新口令用单引号包裹）
docker compose -f deploy/docker-compose.yml --env-file deploy/.env exec -T db \
  psql -U portal -d portal -c "ALTER USER portal WITH PASSWORD 'NEW_PASSWORD'"

# 2) 同步更新 deploy/.env 中的 PORTAL_DB_PASSWORD，再重建 app（Hikari 连接池随之重建）
docker compose -f deploy/docker-compose.yml --env-file deploy/.env up -d app
```

### 3.4 TLS 证书（WAF）

- 默认由 WAF 镜像首次启动生成自签证书（`/etc/nginx/conf/server.{crt,key}`），仅用于演示。
- 正式使用：挂载自有证书并设置 `SSL_CERT_FILE` / `SSL_CERT_KEY_FILE`（与 WAF 镜像约定一致），更换后 `up -d waf`。应用侧 HSTS 由 `prod` profile 固定开启。

## 4. 备份与恢复

需要一起备份的两份状态：PostgreSQL（`pgdata` 卷）与上传图片（`portal-data` 卷内 `/app/data/uploads`，`form_def.schema_json` 用 `/uploads/<uuid>.<ext>` 引用它们）。

```bash
# 数据库（自定义格式，可选择性恢复）
docker compose -f deploy/docker-compose.yml --env-file deploy/.env exec -T db \
  pg_dump -U portal -d portal -Fc -f - > backup-portal-db-$(date +%Y%m%d).dump

# 上传图片（compose 项目名固定为 public-form-portal，卷名带前缀）
docker run --rm -v public-form-portal_portal-data:/data:ro -v "$PWD":/backup alpine \
  tar czf /backup/backup-portal-uploads-$(date +%Y%m%d).tgz -C /data uploads
```

- 两份备份尽量相邻时刻执行；数据库与上传文件之间允许存在少量孤儿文件（会被 §8 定时任务清掉）或缺失（引用失效，需与备份对齐）。
- 定时备份与异地保存由宿主机 cron/备份系统负责；本仓库不内置备份调度。

恢复（目标为全新的 `pgdata` / `portal-data` 卷）：

```bash
docker compose -f deploy/docker-compose.yml --env-file deploy/.env down   # 不删卷
# 若要用空卷恢复：docker volume rm public-form-portal_pgdata public-form-portal_portal-data
docker compose -f deploy/docker-compose.yml --env-file deploy/.env up -d db
# 等 db healthy 后恢复数据库（pg_restore 配合 --no-owner --role=portal，或以 POSTGRES_USER 身份执行）：
docker compose -f deploy/docker-compose.yml --env-file deploy/.env exec -T db \
  pg_restore -U portal -d portal --no-owner --clean --if-exists < backup-portal-db-YYYYMMDD.dump
# 恢复上传目录（新建空卷后解包）
docker run --rm -v public-form-portal_portal-data:/data -v "$PWD":/backup alpine \
  sh -c 'mkdir -p /data && tar xzf /backup/backup-portal-uploads-YYYYMMDD.tgz -C /data'
docker compose -f deploy/docker-compose.yml --env-file deploy/.env up -d
```

- 恢复后 `flyway_schema_history` 随 dump 一起回来；若 dump 来自旧版本，app 启动时会补跑之后的迁移。
- 开发模式（H2）数据在 `./data/portal.mv.db` 与 `./data/uploads/`，直接复制目录即可；H2 仅用于开发/测试，**旧 POC 的 H2 数据不会迁移到 PostgreSQL**（结构兼容，但无迁移工具；POC 表单请用新版本后台重新创建）。

## 5. 数据库迁移（Flyway）

- 迁移脚本位于 `src/main/resources/db/migration/`，当前只有 `V1__baseline.sql`（`admin_user`、`form_def`、`form_submission`、`audit_log` 四表及索引，H2 与 PostgreSQL 通用 DDL）。
- 约束：**已发布/已应用的迁移文件不得修改**（会触发 Flyway validate 失败并使 app 启动失败）；任何结构变更新增 `V2__<描述>.sql`、`V3__…`，保持 H2/PostgreSQL 双方言兼容（`TIMESTAMP WITH TIME ZONE`、`BOOLEAN`、`VARCHAR`，避免厂商特有语法）。
- 执行方式：应用启动时自动 `migrate`（`spring.flyway.locations=classpath:db/migration`）。日志关键字：`Successfully applied N migration(s)` / `Migrating schema "public" to version "…"`。历史表：`flyway_schema_history`。
- 升级步骤：备份（§4）→ 部署新镜像 → 观察日志与 `/actuator/health`。迁移失败时 app 启动终止（不会以半迁移状态对外服务）；处理方式：修复迁移脚本（仅限尚未成功应用）或恢复备份；回滚策略是向前修复 + 备份恢复。

## 6. 可观测性

| 入口 | 访问控制 | 说明 |
| --- | --- | --- |
| `GET /actuator/health` | 公开（经 WAF） | 聚合状态：`db`、`diskSpace`、`uploadStorage`（上传目录可写探测）等；`show-details: never`，只返回 `{"groups":["liveness","readiness"],"status":"UP"}`。Docker healthcheck 也用它。 |
| `GET /actuator/health/liveness` / `/readiness` | 公开 | Kubernetes 探针组（`management.endpoint.health.probes.enabled=true`）。 |
| `GET /actuator/prometheus` | 仅 `ADMIN` 角色 | Prometheus 文本格式（`text/plain;version=0.0.4`）。匿名访问 → 303 跳转 `/admin/login`。 |
| 应用日志（stdout） | `docker logs` / 采集器 | `prod` 为 ECS JSON（`@timestamp`、`log.level`、`log.logger`、`process`、`service.name=public-form-portal`、`service.version=1.0.0`、`message`、`requestId`、`ecs.version=8.11`）；记录级 MDC `requestId` 以顶层字段 `requestId` 输出。 |
| 访问日志（stdout） | 同上 | Tomcat access log 格式 `%{X-Request-Id}i %a %t "%r" %s %b %Dus`，首列为请求 ID。 |
| WAF 访问/审计日志（stdout） | 同上 | nginx access log + ModSecurity JSON 审计（`RelevantOnly`）。 |

- **请求 ID 贯穿**：`RequestIdFilter` 接受客户端 `X-Request-Id`（仅 `[A-Za-z0-9._-]{8,64}`，否则生成 32 位随机 hex），写入响应头 `X-Request-Id`、MDC `requestId`（所有应用日志行）并出现在 access log 首列与 WAF 转发头中。实测：`X-Request-Id: audit-req-0001` 原样回显，access log 行为 `audit-req-0001 172.22.0.4 [29/Dec/2026:09:33:42 +0000] "GET / HTTP/1.1" 200 1741 681762us`。
- 常用指标：`http_server_requests_seconds_*`（按 `uri`/`status`）、`hikaricp_connections_*`、`jvm_memory_used_bytes`、`process_*`，以及业务计数器 `portal.submissions.accepted{form}`、`portal.rate_limit.rejected{rule}`、`portal.admin.login{result}`。
- 抓取 Prometheus 的说明：`/actuator/prometheus` 需要管理员会话（没有独立 scrape token）。常见做法是在内网侧用带管理员会话的抓取代理，或从 `backend` 网络内以登录后的 Cookie 抓取；如后续要开放标准 scrape，可在 `SecurityConfig` 增加内网白名单规则并同步测试。
- 日志量由 Docker json-file 轮转（10m × 3）兜底；长期留存请配置日志采集器读取 stdout。

## 7. 限流与反自动化

| 参数（`portal.security.*`） | 默认 | 说明 |
| --- | --- | --- |
| `rate-limit-store`（`PORTAL_RATE_LIMIT_STORE`） | `memory` | `memory`=单实例内存计数（重启清零）；`redis`=跨副本共享的滑动窗口（Redis ZSET + Lua 原子脚本，键前缀 `portal:ratelimit:`，使用应用时钟毫秒）。其它值启动报错。 |
| `submit-rate-limit` / `submit-rate-window` | `5` / `1m` | 公开提交：按 IP + slug。 |
| `login-rate-limit` / `login-rate-window` | `15` / `5m` | 登录：按 IP。 |
| `lockout-threshold` / `lockout-duration` | `5` / `10m` | 按用户名的连续失败锁定（内存态，重启清空）；锁定时审计 `LOGIN_BLOCKED`。 |
| `token-min-fill` / `token-max-age` | `1500ms` / `12h` | `_ft` 令牌最短填写时间与有效期。 |
| `max-api-body-size` | `256KB` | JSON `/api/*` 请求体上限（流式计数，超限 413 JSON）。 |

- 超限响应：HTTP 429（HTML 页面，含中/英/日文案）+ `Retry-After` 秒数；日志 `Rate limit exceeded rule=… path=… ipHash=…`；指标 `portal.rate_limit.rejected{rule}`。
- 启用 Redis 共享限流（多副本时）：`PORTAL_RATE_LIMIT_STORE=redis`，并设置 `SPRING_DATA_REDIS_HOST` / `SPRING_DATA_REDIS_PORT` / `SPRING_DATA_REDIS_PASSWORD`（外部 Redis；compose 未内置 Redis 服务）。未配置可用的 Redis 连接时启动失败（`portal.security.rate-limit-store=redis 但没有可用的 Redis 连接配置`）。
- **Redis 不可用时的行为**：`redis` 模式下 `POST /f/*` 与 `POST /admin/login` 的限流计数直接调用 Redis，Redis 故障时这些请求返回 500（fail-closed），恢复后自动正常；`management.health.redis.enabled=false`，`/actuator/health` 不反映 Redis 状态，请单独监控 Redis 或回退 `PORTAL_RATE_LIMIT_STORE=memory` 重启 app。
- 调参通过环境变量覆盖（Spring 宽松绑定，例如 `PORTAL_SECURITY_SUBMIT_RATE_LIMIT=10`、`PORTAL_SECURITY_LOCKOUT_DURATION=30m`）；修改后 `up -d app` 生效。
- 表单开放/截止窗口判定用服务器时钟与时区：容器默认 UTC，需要按本地时间设定的窗口请设置 `PORTAL_TIME_ZONE`（如 `Asia/Shanghai`）；非法时区启动失败。

## 8. 上传与孤儿文件清理

- 上传目录：`portal.upload.dir`（`PORTAL_UPLOAD_DIR`，默认 `./data/uploads`，容器内 `/app/data/uploads`，位于 `portal-data` 卷）。仅接受 PNG / JPEG / WebP（按文件头魔数），单张 ≤ 5 MB（multipart 请求上限 6 MB），服务端以 UUID 命名原样存盘、不压缩。
- 孤儿清理（`UploadCleanupService`，`@Scheduled`）：
  - `portal.upload.cleanup-enabled`（默认 `true`；环境变量 `PORTAL_UPLOAD_CLEANUP_ENABLED=false` 可关闭）
  - `portal.upload.orphan-retention`（默认 `24h`；`PORTAL_UPLOAD_ORPHAN_RETENTION=48h`）
  - `portal.upload.cleanup-cron`（默认 `0 30 3 * * *`，每天 03:30 容器时区；`PORTAL_UPLOAD_CLEANUP_CRON`）
  - 规则：扫描上传目录中符合上传命名规则、未被任何表单 `schema_json` 引用、且 `mtime` 早于保留期的文件并删除；被任何表单（含草稿）引用的文件永不删除；删除 ≥1 个文件时打 INFO 日志 `Removed N orphan upload file(s) older than PT24H`。多实例共享同一上传卷时各实例都会执行，删除操作幂等（失败仅 WARN）。
- 存在上传但未保存的表单、替换/删除图片块后的旧文件，会在保留期（24h）后由上述任务回收；需要立即回收可临时把 `PORTAL_UPLOAD_ORPHAN_RETENTION=1s` 并重启（下一个 cron 触发时清理），完成后改回。
- 多实例部署需要共享上传卷（或改对象存储），否则各实例只能看到自己写入的图片。

## 9. 网络、受信代理与真实 IP

- `app` 配置 `server.forward-headers-strategy=framework`，信任 `X-Forwarded-*` 的前提是它**只能从 WAF 进入**（compose 的 `internal: true` `backend` 网络保证）。若改变网络拓扑（把 app 暴露给其它代理），必须确保所有入口都覆写转发头。
- WAF 侧（`deploy/waf/proxy_backend.conf.template`）把 `X-Forwarded-For` 覆写为 `$remote_addr` 并传递 `X-Real-IP`；compose 设置 `SET_REAL_IP_FROM=127.0.0.1`、`REAL_IP_HEADER=X-Real-IP`、`REAL_IP_PROXY_HEADER=X-Real-IP` —— 只信任同机代理，公网直连客户端伪造的转发头无效。
- 前置 SLB / CDN 时：把 `SET_REAL_IP_FROM` 改为 SLB 回源网段，并让边缘代理覆写 `X-Real-IP`（或改 `REAL_IP_HEADER` 读对应头）；测试沿用 `waf-smoke.sh` 中「伪造头被忽略」的三次提交断言。
- 已知现象：Docker Desktop（macOS）下 WAF 看到的 TCP 源地址是宿主机网关（如 `192.168.65.1`），本机所有请求共享同一个 IP 哈希与限流桶；Linux 宿主机部署不存在此问题。
- 隐私：原始 IP 不落库、不写日志；仅存 HMAC-SHA256 哈希（`client-ip` 域分离），后台只显示前 12 位。

## 10. WAF 运维

- 镜像按 digest 锁定（compose 默认 `docker.1ms.run/owasp/modsecurity-crs:nginx@sha256:b27e13…`，国内可达镜像源；可用 `WAF_IMAGE` 切回 `owasp/modsecurity-crs:nginx@sha256:…`）。升级 = 主动更换 digest 并重建 `waf`；不要用浮动 tag。
- 运行参数（`.env`）：`WAF_BLOCKING_PARANOIA` / `WAF_DETECTION_PARANOIA`（默认 1/1）、`WAF_ANOMALY_INBOUND` / `WAF_ANOMALY_OUTBOUND`（默认 5/4）、`WAF_HTTP_PORT` / `WAF_HTTPS_PORT`、`WAF_SERVER_NAME`。
- 请求体限制：`MODSEC_REQ_BODY_NOFILES_LIMIT=131072`（非文件 128 KB，拒绝）、`MODSEC_REQ_BODY_LIMIT=13107200`（multipart 12.5 MB，配合 5 MB 单图上限）。
- 误报调优：`deploy/waf/modsecurity-override.conf.template`（渲染到 `/etc/modsecurity.d/modsecurity-override.conf`）；当前含 `tx.allowed_methods` 扩展（放行管理 API 的 `PUT`/`DELETE`，CRS 911100 默认拦截）。窄范围排除请写明规则 ID 与注释，修改后 `up -d waf`。
- 审计日志：ModSecurity JSON 到 stdout（`RelevantOnly`）。查看被拦截事务：
  ```bash
  docker compose -f deploy/docker-compose.yml --env-file deploy/.env logs waf | grep '"transaction"'
  ```
  常见规则：`941xxx` XSS、`942xxx` SQLi、`930xxx`/`932xxx` 路径穿越与文件访问、`913100` 扫描器 UA、`200002` 请求体限制。
- WAF 健康检查：`GET http://127.0.0.1:8080/healthz`（容器内 curl）。

## 11. 常见故障排查

| 症状 | 可能原因 | 处理 |
| --- | --- | --- |
| 容器反复重启，日志 `生产安全配置不完整: …` | prod 严格校验失败 | 按提示修正 `.env`：APP_SECRET≥32、管理员密码满足策略、`PORTAL_DB_URL` 为 `jdbc:postgresql:`、保持 cookie-secure/hsts 开启 |
| `docker compose up` 直接报 `请设置 PORTAL_…` | 必填变量缺失 | 在 `--env-file` 指向的文件中设置 `PORTAL_ADMIN_PASSWORD` / `PORTAL_APP_SECRET` / `PORTAL_DB_PASSWORD` |
| app 日志 `FATAL: password authentication failed for user "portal"` | 改了 `.env` 的 `PORTAL_DB_PASSWORD` 但旧 `pgdata` 卷里口令未变（或相反） | 按 §3.3 在库内 `ALTER USER` 或同步 `.env`；仅首次初始化时 `POSTGRES_PASSWORD` 才生效 |
| app 健康检查失败 / `/actuator/health` 为 `DOWN` | `db` 不可达、磁盘满、上传目录不可写（`uploadStorage`） | `docker compose ps` 看 `db` 状态；`docker logs` 查 `db`/`app`；确认 `portal-data` 卷权限（uid 10001 可写）与磁盘空间 |
| app 启动失败，Flyway `Validate failed` / `Migration checksum mismatch` | 已应用的迁移脚本被修改 | 还原该迁移文件；结构变更改为新增 `V2__…` |
| 管理员登录提示锁定 | 连续 5 次密码错误（内存锁定 10 分钟） | 等待 10 分钟，或 `up -d app` 重启清空锁定；审计日志有 `LOGIN_BLOCKED` |
| 公开提交 / 登录返回 429 | 触发限流（默认提交 5/分钟/IP+slug、登录 15/5 分钟/IP） | 响应带 `Retry-After`；按 §7 调参；Docker Desktop 下注意同机共享 IP 桶 |
| `rate-limit-store=redis` 时 `POST /f/*`、`POST /admin/login` 返回 500 | Redis 不可达或凭据错误 | 检查 `SPRING_DATA_REDIS_*` 与 Redis 可用性；或临时改 `PORTAL_RATE_LIMIT_STORE=memory` 重启 |
| 上传返回 411 | 直连应用且 `Transfer-Encoding: chunked` 无 `Content-Length` | 客户端提供 `Content-Length`（经 nginx 时由缓冲补齐）或使用标准表单上传 |
| 上传返回 413 `图片不能超过 5 MB` | 单图 > 5 MB 或请求 > 6 MB | 压缩到 5 MB 内重传 |
| 上传返回 415 | 非 `multipart/form-data`（或非 PNG/JPEG/WebP 的魔数检查 400） | 使用 `multipart/form-data` 字段 `file` 上传 PNG/JPEG/WebP |
| 正常请求被 WAF 403 | CRS 误报 | `docker logs waf | grep '"transaction"'` 定位规则，在 `modsecurity-override.conf.template` 窄范围排除后 `up -d waf` |
| 表单提示「暂不可填写」 | 当前时间不在 `[opensAt, closesAt)`（按 `PORTAL_TIME_ZONE` 或容器 UTC 判定） | 检查表单开放/截止时间与 `PORTAL_TIME_ZONE`，构建器与「暂不可填写」页都会显示所用时区 |

## 12. 前端与 E2E 验证（开发/发布前）

运行时前端零构建：`src/main/resources/static/js/` 下为原生 ES 模块（`portal.js` 共享工具；`admin.js`；`builder/{main,actions,views,model,labels,store,i18n}.js`），无打包步骤。

```bash
# ESLint（flat config，eslint.config.mjs）
npm run lint

# 浏览器 E2E（Playwright 1.60；如本机缓存版本不匹配，用 CHROMIUM_EXEC 指向 headless_shell）
BASE=https://localhost:18443 ADMIN_USER=admin ADMIN_PASS=... \
  OUT=docs/evidence/logs/flow-e2e-$(date +%Y%m%d).json npm run e2e:flow
BASE=https://localhost:18443 ADMIN_USER=admin ADMIN_PASS=... \
  OUT=docs/evidence/logs/a11y-audit-$(date +%Y%m%d).json npm run e2e:a11y
```

- `flow-e2e.cjs`：浏览器黄金路径（登录 → 构建器建表含子标题/字段/下拉/分割线/图片上传/分组/同意项 → 保存草稿 → 发布 → 公开提交 → 成功页 → 后台列表/详情 → CSV 导出 → 关闭 → 重开），slug 随机可重复执行，任一步失败或出现未预期 console error/失败请求即非零退出。
- `a11y-audit.cjs`：axe-core（wcag2a/2aa/21a/21aa + best-practice）审计 20 个页面；critical/serious 违规即失败。脚本使用固定 slug（`a11y-full-form`、`a11y-closed-form`），对同一数据库**不幂等**，重跑需新库。
- `scripts/e2e/lib.cjs` 读取 `BASE`、`ADMIN_USER`、`ADMIN_PASS`、`OUT`、可选 `CHROMIUM_EXEC`；追踪器把 console error、pageerror、失败请求与未预期 ≥400 响应记为 blocker。
- WAF 冒烟：`deploy/waf-smoke.sh`（52 项，需 `ADMIN_PASS`、`APP_SECRET`、`BASE`、`HTTP_BASE`），见 README「复现 WAF 验证」。
