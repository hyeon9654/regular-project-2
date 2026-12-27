#!/bin/bash
# 서버1 직원 주소 인증서를 Let's Encrypt IP 인증서로 바꾸기 ( 도메인 없이 , 서버1 에서 root 로 )
#   bash web-cert.sh test : 시험 발급만 ( 아무것도 안 바뀜 )
#   bash web-cert.sh      : 진짜 발급 → /etc/fink/web.crt · web.key 바꾸기 → 자동 갱신 켜기
#   실행하면 Let's Encrypt 이용 약관 ( https://letsencrypt.org/repository ) 에 동의하는 것이다
#   IP 인증서는 약 6일짜리라 fink-web-cert 타이머가 6시간마다 갱신할 때가 됐는지 본다
set -euo pipefail
export HOME="${HOME:-/root}"
source /etc/fink/hosts.env
ACME=/srv/acme
CERTBOT=/opt/certbot/bin/certbot
HOOK=/etc/fink/web-cert-hook.sh

# 1. Certbot 5.4 이상 ( IP 인증서를 받을 수 있는 판 , dnf 판은 오래돼서 따로 설치 )
if [ ! -x "$CERTBOT" ]; then
    dnf install -y -q python3.11 >/dev/null
    python3.11 -m venv /opt/certbot
    /opt/certbot/bin/pip install -q "certbot>=5.4"
fi
"$CERTBOT" --version

# 2. 확인용 폴더 ( Nginx 80번이 IP 주소로 온 요청에만 보여 준다 )
mkdir -p "$ACME/.well-known/acme-challenge"
chmod -R a+rX "$ACME"

# 3. 새 인증서를 받을 때마다 하는 일 : Nginx 가 읽는 자리에 복사하고 다시 읽기 , 설정 확인에 실패하면 전 것으로 되돌림
cat > "$HOOK" <<'HOOKEOF'
#!/bin/bash
set -e
cd /etc/fink
cp -p web.crt web.crt.bak; cp -p web.key web.key.bak
install -m 644 "$RENEWED_LINEAGE/fullchain.pem" web.crt
install -m 600 "$RENEWED_LINEAGE/privkey.pem" web.key
if nginx -t; then
    systemctl reload nginx
else
    cp -p web.crt.bak web.crt; cp -p web.key.bak web.key
    exit 1
fi
HOOKEOF
chmod 700 "$HOOK"

# 4. 발급 ( shortlived = IP 인증서에 꼭 써야 하는 6일짜리 )
OPTS=(certonly --non-interactive --agree-tos --register-unsafely-without-email
    --preferred-profile shortlived --webroot --webroot-path "$ACME" --ip-address "$SERVER1_EIP")
if [ "${1:-}" = "test" ]; then
    "$CERTBOT" "${OPTS[@]}" --dry-run
    exit 0
fi
[ -f /etc/fink/web-self.crt ] || { cp -p /etc/fink/web.crt /etc/fink/web-self.crt; cp -p /etc/fink/web.key /etc/fink/web-self.key; }
"$CERTBOT" "${OPTS[@]}" --keep-until-expiring --deploy-hook "$HOOK"

# 5. 자동 갱신
cat > /etc/systemd/system/fink-web-cert.service <<'UNIT'
[Unit]
Description=Fink web certificate renew
After=network-online.target
Wants=network-online.target
[Service]
Type=oneshot
ExecStart=/opt/certbot/bin/certbot renew --quiet
UNIT
cat > /etc/systemd/system/fink-web-cert.timer <<'UNIT'
[Unit]
Description=Fink web certificate renew timer
[Timer]
OnCalendar=*-*-* 00/6:10:00
RandomizedDelaySec=20m
Persistent=true
[Install]
WantedBy=timers.target
UNIT
systemctl daemon-reload
systemctl enable --now fink-web-cert.timer
openssl x509 -in /etc/fink/web.crt -noout -issuer -enddate -ext subjectAltName
