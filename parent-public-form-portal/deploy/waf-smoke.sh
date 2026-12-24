#!/usr/bin/env bash
# End-to-end smoke test for the WAF-protected Docker Compose stack.
#
#   ADMIN_PASS='<PORTAL_ADMIN_PASSWORD>' APP_SECRET='<PORTAL_APP_SECRET>' ./deploy/waf-smoke.sh
#
# Env overrides:
#   BASE        WAF HTTPS origin       (default https://localhost:8443)
#   HTTP_BASE   WAF HTTP origin        (default http://localhost:8080)
#   ADMIN_USER  admin username         (default admin)
#   ADMIN_PASS  admin password         (required)
#   APP_SECRET  PORTAL_APP_SECRET      (optional: proves spoofed XFF is not trusted)
#   SLUG        form slug for this run (default waf-smoke-<epoch>)
#
# Requires: bash, curl, python3, xxd.
set -uo pipefail

BASE="${BASE:-https://localhost:8443}"
HTTP_BASE="${HTTP_BASE:-http://localhost:8080}"
ADMIN_USER="${ADMIN_USER:-admin}"
ADMIN_PASS="${ADMIN_PASS:?请设置 ADMIN_PASS（deploy/.env 中的 PORTAL_ADMIN_PASSWORD）}"
APP_SECRET="${APP_SECRET:-}"
SLUG="${SLUG:-waf-smoke-$(date +%s)}"

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

PASS=0
FAIL=0
ok()  { PASS=$((PASS + 1)); printf 'PASS  %-30s %s\n' "$1" "$2"; }
bad() { FAIL=$((FAIL + 1)); printf 'FAIL  %-30s %s\n' "$1" "$2"; }

# check <name> <expected> <actual> [detail]
check() {
    if [ "$2" = "$3" ]; then
        ok "$1" "${4:-$3}"
    else
        bad "$1" "expected [$2], got [$3]${4:+ ($4)}"
    fi
}

contains() { # <name> <needle> <file>
    if grep -qF -- "$2" "$3"; then ok "$1" "found: $2"; else bad "$1" "missing: $2"; fi
}

header_match() { # <name> <header-file> <regex>
    if tr -d '\r' < "$2" | grep -qiE -- "$3"; then
        ok "$1" "matches /$3/"
    else
        bad "$1" "header missing: /$3/"
    fi
}

header_location() { tr -d '\r' < "$1" | awk 'tolower($1)=="location:"{print $2}'; }

is_done_redirect() { # <code> <location> <slug>
    local prefix="/f/$3/done?ref="
    { [ "$1" = "302" ] || [ "$1" = "303" ]; } \
        && [ "${2:0:${#prefix}}" = "$prefix" ] && [ "${#2}" -gt "${#prefix}" ]
}

http_status() { curl -skS --max-time 20 -w '%{http_code}' "$@"; }

py_field() { # <html-file> <regex with one group>
    python3 - "$1" "$2" <<'PY'
import html, re, sys
text = open(sys.argv[1], encoding='utf-8').read()
m = re.search(sys.argv[2], text)
print(html.unescape(m.group(1)) if m else '')
PY
}

echo "== 1. 入口与安全响应头 =="
read -r REDIR_CODE REDIR_LOC <<EOF
$(curl -sS --max-time 10 -o /dev/null -w '%{http_code} %{redirect_url}' "$HTTP_BASE/")
EOF
check "http-redirects-to-https" "301" "$REDIR_CODE" "Location: $REDIR_LOC"
case "$REDIR_LOC" in
    https://*) ok "redirect-target-is-https" "$REDIR_LOC" ;;
    *) bad "redirect-target-is-https" "$REDIR_LOC" ;;
esac

st=$(http_status -D "$WORK/home.hdr" -o "$WORK/home.html" "$BASE/")
check "https-home-status" "200" "$st"
header_match "hsts" "$WORK/home.hdr" '^strict-transport-security: max-age=31536000'
header_match "csp" "$WORK/home.hdr" "^content-security-policy: default-src 'self'; script-src 'self'"
header_match "x-frame-options" "$WORK/home.hdr" '^x-frame-options: DENY'
header_match "x-content-type-options" "$WORK/home.hdr" '^x-content-type-options: nosniff'
header_match "referrer-policy" "$WORK/home.hdr" '^referrer-policy: no-referrer'
header_match "server-header" "$WORK/home.hdr" '^server: nginx$'
contains "home-title" "公开表单门户" "$WORK/home.html"

echo "== 2. 管理员登录（经 WAF）=="
st=$(http_status -c "$WORK/admin.jar" -D "$WORK/login.hdr" -o "$WORK/login.html" "$BASE/admin/login")
check "login-page-status" "200" "$st"
header_match "csrf-cookie-flags" "$WORK/login.hdr" '^set-cookie: XSRF-TOKEN=[^;]+; Path=/; Secure; SameSite=Lax'
CSRF=$(py_field "$WORK/login.html" 'name="_csrf" value="([^"]+)"')
[ -n "$CSRF" ] || { echo "无法从登录页提取 _csrf"; exit 2; }
st=$(curl -skS --max-time 20 -b "$WORK/admin.jar" -c "$WORK/admin.jar" -D "$WORK/login-post.hdr" \
    -o /dev/null -w '%{http_code}' \
    --data-urlencode "_csrf=$CSRF" --data-urlencode "username=$ADMIN_USER" --data-urlencode "password=$ADMIN_PASS" \
    "$BASE/admin/login")
LOC=$(header_location "$WORK/login-post.hdr")
check "admin-login" "303 /admin" "$st $LOC"
header_match "session-cookie-flags" "$WORK/login-post.hdr" '^set-cookie: JSESSIONID=[^;]+; Path=/; Secure; HttpOnly; SameSite=Lax'
st=$(http_status -b "$WORK/admin.jar" -o "$WORK/dash.html" "$BASE/admin")
check "admin-dashboard-status" "200" "$st"
contains "dashboard-title" "仪表盘" "$WORK/dash.html"

echo "== 3. 通过 API 创建并发布表单 =="
XSRF=$(awk '$6=="XSRF-TOKEN"{print $7}' "$WORK/admin.jar" | tail -n 1)
[ -n "$XSRF" ] || { echo "cookie jar 中没有 XSRF-TOKEN"; exit 2; }
cat > "$WORK/form.json" <<JSON
{
  "title": "WAF 冒烟测试报名表",
  "slug": "$SLUG",
  "description": "通过 WAF 的端到端冒烟测试",
  "settings": {"submitButtonLabel": "提交报名", "successMessage": "提交成功，感谢参与！"},
  "schema": {"fields": [
    {"key": "name", "type": "TEXT", "label": "姓名", "required": true, "constraints": {"minLength": 2, "maxLength": 40}},
    {"key": "email", "type": "EMAIL", "label": "邮箱", "required": false},
    {"key": "topic", "type": "SELECT", "label": "场次", "required": true, "options": ["上午场", "下午场"]},
    {"key": "consent", "type": "CONSENT", "label": "我已知悉并同意", "required": true}
  ]}
}
JSON
st=$(http_status -b "$WORK/admin.jar" -c "$WORK/admin.jar" -H "Content-Type: application/json" \
    -H "X-XSRF-TOKEN: $XSRF" --data-binary @"$WORK/form.json" -o "$WORK/created.json" "$BASE/api/admin/forms")
check "api-create-form" "201" "$st"
FORM_ID=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("id",""))' "$WORK/created.json" 2>/dev/null || true)
[ -n "$FORM_ID" ] || { echo "创建表单失败: $(head -c 300 "$WORK/created.json")"; exit 2; }
st=$(http_status -b "$WORK/admin.jar" -X POST -H "X-XSRF-TOKEN: $XSRF" \
    -o "$WORK/publish.json" "$BASE/api/admin/forms/$FORM_ID/publish")
check "api-publish-form" "200" "$st"

echo "== 3b. 经 WAF 更新已发布表单（PUT）与删除草稿（DELETE）=="
python3 - "$WORK/form.json" "$WORK/form-update.json" <<'PY'
import json, sys
data = json.load(open(sys.argv[1], encoding='utf-8'))
data['description'] = '通过 WAF 的端到端冒烟测试（更新后）'
json.dump(data, open(sys.argv[2], 'w', encoding='utf-8'), ensure_ascii=False)
PY
st=$(http_status -b "$WORK/admin.jar" -c "$WORK/admin.jar" -X PUT -H "Content-Type: application/json" \
    -H "X-XSRF-TOKEN: $XSRF" --data-binary @"$WORK/form-update.json" -o "$WORK/updated.json" \
    "$BASE/api/admin/forms/$FORM_ID")
check "api-update-form-put" "200" "$st"
contains "api-update-form-version" '"version":3' "$WORK/updated.json"
cat > "$WORK/draft.json" <<JSON
{"title": "WAF 冒烟待删除草稿", "slug": "$SLUG-draft",
 "schema": {"fields": [{"key": "name", "type": "TEXT", "label": "姓名", "required": true}]}}
JSON
st=$(http_status -b "$WORK/admin.jar" -c "$WORK/admin.jar" -H "Content-Type: application/json" \
    -H "X-XSRF-TOKEN: $XSRF" --data-binary @"$WORK/draft.json" -o "$WORK/draft-created.json" "$BASE/api/admin/forms")
check "api-create-draft" "201" "$st"
DRAFT_ID=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("id",""))' "$WORK/draft-created.json" 2>/dev/null || true)
[ -n "$DRAFT_ID" ] || { echo "创建草稿失败: $(head -c 300 "$WORK/draft-created.json")"; exit 2; }
st=$(http_status -b "$WORK/admin.jar" -c "$WORK/admin.jar" -X DELETE -H "X-XSRF-TOKEN: $XSRF" \
    -o /dev/null "$BASE/api/admin/forms/$DRAFT_ID")
check "api-delete-draft" "204" "$st"

echo "== 4. 公开表单填写（经 WAF 写入数据库）=="
st=$(http_status -o "$WORK/portal.html" "$BASE/")
check "portal-status" "200" "$st"
contains "portal-lists-published-form" "WAF 冒烟测试报名表" "$WORK/portal.html"
st=$(http_status -c "$WORK/pub.jar" -o "$WORK/form.html" "$BASE/f/$SLUG")
check "public-form-status" "200" "$st"
contains "public-form-field" 'name="f_name"' "$WORK/form.html"
PCSRF=$(py_field "$WORK/form.html" 'name="_csrf" value="([^"]+)"')
PFT=$(py_field "$WORK/form.html" 'name="_ft" value="([^"]+)"')
[ -n "$PCSRF" ] && [ -n "$PFT" ] || { echo "无法提取公开表单令牌"; exit 2; }
sleep 2 # token-min-fill = 1500ms in prod
st=$(curl -skS --max-time 20 -b "$WORK/pub.jar" -c "$WORK/pub.jar" -D "$WORK/submit.hdr" \
    -o "$WORK/submit.out" -w '%{http_code}' \
    --data-urlencode "_csrf=$PCSRF" --data-urlencode "_ft=$PFT" --data-urlencode "_hp=" \
    --data-urlencode "f_name=张三" --data-urlencode "f_email=zhangsan@example.com" \
    --data-urlencode "f_topic=上午场" --data-urlencode "f_consent=1" "$BASE/f/$SLUG")
LOC=$(header_location "$WORK/submit.hdr")
REF=""
if is_done_redirect "$st" "$LOC" "$SLUG"; then
    ok "public-submit" "$st $LOC"
    REF="${LOC##*ref=}"
else
    bad "public-submit" "got $st Location=$LOC"
fi

st=$(http_status -b "$WORK/admin.jar" -o "$WORK/subs.html" "$BASE/admin/forms/$FORM_ID/submissions")
check "admin-submissions-status" "200" "$st"
contains "admin-submissions-count" "共 1 条提交" "$WORK/subs.html"
contains "admin-submissions-ref" "${REF:-<no-ref>}" "$WORK/subs.html"
contains "admin-submissions-answer" "张三" "$WORK/subs.html"

st=$(http_status -b "$WORK/admin.jar" -D "$WORK/csv.hdr" -o "$WORK/export.csv" \
    "$BASE/admin/forms/$FORM_ID/export.csv")
check "csv-status" "200" "$st"
header_match "csv-content-type" "$WORK/csv.hdr" '^content-type: text/csv'
header_match "csv-disposition" "$WORK/csv.hdr" "^content-disposition: attachment; filename=\"submissions-$SLUG-[0-9]{8}\.csv\""
BOM=$(head -c 3 "$WORK/export.csv" | xxd -p)
check "csv-utf8-bom" "efbbbf" "$BOM"
contains "csv-contains-answer" "张三" "$WORK/export.csv"

echo "== 5. 伪造 X-Forwarded-For / X-Real-IP 无效 =="
submit_public() { # <f_name> [extra curl args...] -> prints "<code> <location>"
    local name="$1"; shift
    curl -skS --max-time 20 -c "$WORK/pub2.jar" -b "$WORK/pub2.jar" -o "$WORK/form2.html" "$BASE/f/$SLUG" >/dev/null
    local csrf ft
    csrf=$(py_field "$WORK/form2.html" 'name="_csrf" value="([^"]+)"')
    ft=$(py_field "$WORK/form2.html" 'name="_ft" value="([^"]+)"')
    sleep 2
    curl -skS --max-time 20 -b "$WORK/pub2.jar" -c "$WORK/pub2.jar" -D "$WORK/sub2.hdr" -o /dev/null -w '%{http_code} ' \
        "$@" \
        --data-urlencode "_csrf=$csrf" --data-urlencode "_ft=$ft" --data-urlencode "_hp=" \
        --data-urlencode "f_name=$name" --data-urlencode "f_topic=下午场" --data-urlencode "f_consent=1" "$BASE/f/$SLUG"
    header_location "$WORK/sub2.hdr"
}
R2OUT=$(submit_public "李四" -H "X-Forwarded-For: 1.2.3.4" -H "X-Real-IP: 8.8.8.8")
R3OUT=$(submit_public "王五" -H "X-Forwarded-For: 9.9.9.9")
REF2="${R2OUT##*ref=}"
REF3="${R3OUT##*ref=}"
R2CODE="${R2OUT%% *}"; R2LOC="${R2OUT#* }"
R3CODE="${R3OUT%% *}"; R3LOC="${R3OUT#* }"
if is_done_redirect "$R2CODE" "$R2LOC" "$SLUG"; then ok "spoof-submit-1" "$R2OUT"; else bad "spoof-submit-1" "got $R2OUT"; fi
if is_done_redirect "$R3CODE" "$R3LOC" "$SLUG"; then ok "spoof-submit-2" "$R3OUT"; else bad "spoof-submit-2" "got $R3OUT"; fi

http_status -b "$WORK/admin.jar" -o "$WORK/subs3.html" "$BASE/admin/forms/$FORM_ID/submissions" >/dev/null
python3 - "$WORK/subs3.html" > "$WORK/detail_ids.txt" <<'PY'
import re, sys
html = open(sys.argv[1], encoding='utf-8').read()
seen = []
for m in re.finditer(r'/admin/submissions/([0-9a-f-]{36})', html):
    if m.group(1) not in seen:
        seen.append(m.group(1))
print('\n'.join(seen))
PY
: > "$WORK/hashes.txt"
while read -r SID; do
    [ -n "$SID" ] || continue
    http_status -b "$WORK/admin.jar" -o "$WORK/detail.html" "$BASE/admin/submissions/$SID" >/dev/null
    python3 - "$WORK/detail.html" >> "$WORK/hashes.txt" <<'PY'
import re, sys
text = open(sys.argv[1], encoding='utf-8').read()
ref = re.search(r'参考编号</dt><dd><code>([^<]+)</code>', text)
ip = re.search(r'来源 IP（哈希）</dt><dd><code>([^<]+)</code>', text)
if ref and ip:
    print(ref.group(1), ip.group(1))
PY
done < "$WORK/detail_ids.txt"
SPOOF_RESULT=$(python3 - "$WORK/hashes.txt" "${REF:-}" "${REF2:-}" "${REF3:-}" "$APP_SECRET" <<'PY'
import hashlib, hmac, sys
path, r1, r2, r3, secret = sys.argv[1:6]
m = {}
for line in open(path, encoding='utf-8'):
    parts = line.split()
    if len(parts) == 2:
        m[parts[0]] = parts[1]
missing = [r for r in (r1, r2, r3) if not r or r not in m]
if missing:
    print("missing detail rows for refs:", missing, "have:", m)
    sys.exit(1)
h1, h2, h3 = m[r1], m[r2], m[r3]
if not (h1 == h2 == h3):
    print(f"hashes differ: clean={h1} xff-1.2.3.4={h2} xff-9.9.9.9={h3}")
    sys.exit(1)
if secret:
    def prefix(ip):
        return hmac.new(secret.encode(), b"client-ip\x00" + ip.encode(), hashlib.sha256).hexdigest()[:len(h1)]
    if h1 in (prefix("1.2.3.4"), prefix("9.9.9.9"), prefix("8.8.8.8")):
        print(f"hash matches a spoofed IP prefix ({h1}) - header was trusted!")
        sys.exit(1)
    print(f"all 3 submissions hash to {h1}; != HMAC(1.2.3.4)={prefix('1.2.3.4')} and HMAC(9.9.9.9)={prefix('9.9.9.9')}")
else:
    print(f"all 3 submissions hash to {h1} (set APP_SECRET to verify against spoofed IPs)")
PY
)
if [ $? -eq 0 ]; then ok "xff-spoof-ignored" "$SPOOF_RESULT"; else bad "xff-spoof-ignored" "$SPOOF_RESULT"; fi

echo "== 6. WAF 拦截攻击请求 =="
expect_status() { # <name> <expected> <curl args...>
    local name="$1" expected="$2"; shift 2
    local st
    st=$(curl -skS --max-time 20 -o "$WORK/atk.out" -w '%{http_code}' "$@")
    if [ "$st" = "$expected" ]; then
        ok "$name" "HTTP $st (WAF)"
    else
        bad "$name" "expected HTTP $expected, got $st: $(tr -d '\n' < "$WORK/atk.out" | head -c 70)"
    fi
}
expect_status "block-sqli" 403 --get --data-urlencode "q=' OR 1=1--" "$BASE/"
expect_status "block-sqli-union" 403 --get --data-urlencode "id=1 UNION SELECT username,password FROM admin_user" "$BASE/"
expect_status "block-xss" 403 --get --data-urlencode 'q=<script>alert(1)</script>' "$BASE/"
expect_status "block-lfi" 403 --get --data-urlencode 'file=../../../../etc/passwd' "$BASE/"
expect_status "block-rce" 403 --get --data-urlencode 'cmd=;cat /etc/passwd' "$BASE/"
expect_status "block-sqlmap-ua" 403 -A 'sqlmap/1.8#stable' "$BASE/"
expect_status "block-nikto-ua" 403 -A 'Mozilla/5.00 (Nikto/2.5.0)' "$BASE/"
st=$(curl -skS --max-time 20 --path-as-is -o "$WORK/atk.out" -w '%{http_code}' "$BASE/f/../../etc/passwd")
case "$st" in
    400|403) ok "block-path-traversal" "HTTP $st" ;;
    *) bad "block-path-traversal" "HTTP $st" ;;
esac

st=$(curl -skS --max-time 20 -b "$WORK/pub.jar" -o "$WORK/atk.out" -w '%{http_code}' \
    --data-urlencode "_csrf=$PCSRF" --data-urlencode "_ft=$PFT" --data-urlencode "_hp=" \
    --data-urlencode "f_name=<script>alert(1)</script>" --data-urlencode "f_topic=上午场" \
    --data-urlencode "f_consent=1" "$BASE/f/$SLUG")
check "block-xss-in-form-field" "403" "$st"
st=$(curl -skS --max-time 20 -b "$WORK/pub.jar" -o "$WORK/atk.out" -w '%{http_code}' \
    --data-urlencode "_csrf=$PCSRF" --data-urlencode "_ft=$PFT" --data-urlencode "_hp=" \
    --data-urlencode "f_name=1' OR '1'='1" --data-urlencode "f_topic=上午场" \
    --data-urlencode "f_consent=1" "$BASE/f/$SLUG")
check "block-sqli-in-form-field" "403" "$st"
python3 -c "print('a=' + 'a' * 200000, end='')" > "$WORK/big.txt"
st=$(curl -skS --max-time 20 -b "$WORK/pub.jar" -o "$WORK/atk.out" -w '%{http_code}' \
    -H 'Content-Type: application/x-www-form-urlencoded' --data-binary @"$WORK/big.txt" "$BASE/f/$SLUG")
case "$st" in
    400|403|413) ok "block-oversized-body-200kb" "HTTP $st" ;;
    *) bad "block-oversized-body-200kb" "HTTP $st" ;;
esac

st=$(http_status -b "$WORK/admin.jar" -o "$WORK/subs-final.html" "$BASE/admin/forms/$FORM_ID/submissions")
check "admin-after-attacks-status" "200" "$st"
contains "attacks-created-no-submission" "共 3 条提交" "$WORK/subs-final.html"

echo "==================================================================="
echo "form_id=$FORM_ID slug=$SLUG refs=${REF:-?},${REF2:-?},${REF3:-?}"
echo "PASS=$PASS FAIL=$FAIL"
[ "$FAIL" -eq 0 ]
