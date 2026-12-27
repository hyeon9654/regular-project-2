#!/bin/bash
# 서버1 EC2 처음 켜질 때 ( Nginx + Spring 8080 , DB 두 개 되살리기도 여기서 한 번 )
SERVER=server1
source /root/fink/common.sh

report "시작"
make_user

# 1. 프로그램 설치 ( Java 17 , Nginx , psql , NFS )
dnf install -y java-17-amazon-corretto-headless nginx postgresql16 nfs-utils >>"$LOG" 2>&1
report "설치 끝 : $(java -version 2>&1 | head -1)"

# 서버2 가 인터넷 없이 Java 를 못 받으면 쓰라고 Corretto 압축 파일을 S3 에 올려 둔다
( curl -fsSL -o /tmp/corretto17.tar.gz https://corretto.aws/downloads/latest/amazon-corretto-17-x64-linux-jdk.tar.gz \
  && aws s3 cp /tmp/corretto17.tar.gz "$STATE/corretto17.tar.gz" >/dev/null && rm -f /tmp/corretto17.tar.gz ) &

# 2. 묶음 받기
aws s3 cp "$KIT/server1/" /srv/fink/kit/ --recursive >>"$LOG" 2>&1
aws s3 cp "$KIT/secrets/server1.env" /etc/fink/server1.env >/dev/null
aws s3 cp "$KIT/secrets/db-admin.env" /root/fink/db-admin.env >/dev/null
aws s3 cp "$KIT/secrets/pc-ca.crt" /etc/fink/pc-ca.crt >/dev/null
aws s3 cp "$KIT/secrets/pc-ca.key" /etc/fink/pc-ca.key >/dev/null
aws s3 cp "$KIT/secrets/origin-secret.conf" /etc/fink/origin-secret.conf >/dev/null
aws s3 cp "$KIT/db/" /root/fink/db/ --recursive >>"$LOG" 2>&1
clean_env /etc/fink/server1.env; clean_env /root/fink/db-admin.env
chown root:fink /etc/fink/server1.env /etc/fink/pc-ca.key; chmod 640 /etc/fink/server1.env /etc/fink/pc-ca.key
install -o fink -g fink -m 644 /srv/fink/kit/external-server.jar /srv/fink/external-server.jar
install -o root -g fink -m 640 /srv/fink/kit/application.properties /etc/fink/server1.properties
rm -rf /srv/fink/staff-web && cp -r /srv/fink/kit/staff-web /srv/fink/staff-web && chmod -R a+rX /srv/fink/staff-web
chmod 711 /srv/fink
report "묶음 받기 끝"

# 3. 소명 서류 폴더 ( EFS )
mount_efs
report "EFS 붙임"

# 4. DB 두 개 되살리기 ( 처음 한 번 , 이미 했으면 건너뜀 )
if ! aws s3 ls "$STATE/db-ready" >/dev/null 2>&1; then
    source /root/fink/db-admin.env
    for host in "$DB1_HOST" "$DB2_HOST"; do
        for i in $(seq 1 60); do pg_isready -h "$host" -p 5432 -q && break; sleep 10; done
    done
    psql1(){ PGPASSWORD="$DB1_MASTER_PASSWORD" psql -X -v ON_ERROR_STOP=1 -h "$DB1_HOST" -U "$DB_MASTER_USER" -d fink_service "$@"; }
    psql2(){ PGPASSWORD="$DB2_MASTER_PASSWORD" psql -X -v ON_ERROR_STOP=1 -h "$DB2_HOST" -U "$DB_MASTER_USER" -d fink_ledger "$@"; }

    # 4-1. 앱 계정 ( 비밀번호는 db-admin.env )
    psql2 -c "DO \$\$ BEGIN IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='fink_ledger_app') THEN CREATE ROLE fink_ledger_app LOGIN; END IF; END \$\$;" >>"$LOG"
    psql2 -c "ALTER ROLE fink_ledger_app PASSWORD '$LEDGER_APP_PW'" >/dev/null
    psql1 -c "DO \$\$ BEGIN IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='fink_service_app') THEN CREATE ROLE fink_service_app LOGIN; END IF; END \$\$;" >>"$LOG"
    psql1 -c "ALTER ROLE fink_service_app PASSWORD '$SERVICE_APP_PW'" >/dev/null
    report "앱 계정 만듦"

    # 4-2. 이 PC 에서 받은 DB 되살리기 ( SQL 글 , 권한 GRANT 는 그대로 , 주인은 관리자 계정 , 작은 오류는 건너뛴다 )
    gunzip -c /root/fink/db/fink_ledger.sql.gz | PGPASSWORD="$DB2_MASTER_PASSWORD" psql -X -q -h "$DB2_HOST" -U "$DB_MASTER_USER" -d fink_ledger >>"$LOG" 2>&1 || report "DB2 되살리기 경고 ( 로그 확인 )"
    report "DB2 되살림 : member $(psql2 -tAc 'select count(*) from member') , ledger $(psql2 -tAc 'select count(*) from ledger')"
    gunzip -c /root/fink/db/fink_service.sql.gz | PGPASSWORD="$DB1_MASTER_PASSWORD" psql -X -q -h "$DB1_HOST" -U "$DB_MASTER_USER" -d fink_service >>"$LOG" 2>&1 || report "DB1 되살리기 경고 ( 로그 확인 )"
    report "DB1 되살림 : employee $(psql1 -tAc 'select count(*) from employee') , market.run $(psql1 -tAc 'select count(*) from market.run')"

    # 4-3. 업무 도우미 계정과 rule_chunk 표 ( DB1 , pgvector )
    psql1 -f /srv/fink/kit/rule-account.sql >>"$LOG"
    psql1 -c "ALTER ROLE fink_ai_app PASSWORD '$AI_APP_PW'" >/dev/null
    psql1 -f /srv/fink/kit/rule_chunk.sql >>"$LOG"
    report "업무 도우미 계정 · rule_chunk 표 만듦"

    unset DB1_MASTER_PASSWORD DB2_MASTER_PASSWORD SERVICE_APP_PW LEDGER_APP_PW AI_APP_PW
    echo "ok" | aws s3 cp - "$STATE/db-ready" >/dev/null
    report "DB 준비 끝 ( state/db-ready )"
fi

# 5. 직원 주소용 자체 인증서 ( 탄력적 IP 이름 , 30일 )
if [ ! -f /etc/fink/web.crt ]; then
    openssl req -x509 -newkey rsa:2048 -nodes -days 30 -keyout /etc/fink/web.key -out /etc/fink/web.crt \
        -subj "/CN=fink-staff" -addext "subjectAltName=IP:$SERVER1_EIP" >>"$LOG" 2>&1
    chmod 600 /etc/fink/web.key
fi

# 6. Nginx ( 기본 nginx.conf 의 80번 서버를 빼고 우리 설정만 )
cat > /etc/nginx/nginx.conf <<'NGINX'
user nginx;
worker_processes auto;
error_log /var/log/nginx/error.log notice;
pid /run/nginx.pid;
events { worker_connections 1024; }
http {
    include /etc/nginx/mime.types;
    default_type application/octet-stream;
    sendfile on;
    keepalive_timeout 65;
    server_tokens off;
    include /etc/nginx/conf.d/*.conf;
}
NGINX
install -m 644 /srv/fink/kit/nginx-fink.conf /etc/nginx/conf.d/fink.conf
chmod 644 /etc/fink/origin-secret.conf /etc/fink/pc-ca.crt
nginx -t >>"$LOG" 2>&1
systemctl enable --now nginx >>"$LOG" 2>&1
systemctl reload nginx

# 7. 서버1 서비스
cat > /etc/systemd/system/fink-server1.service <<'UNIT'
[Unit]
Description=Fink server1 (external-server)
After=network-online.target
Wants=network-online.target
[Service]
User=fink
EnvironmentFile=/etc/fink/hosts.env
EnvironmentFile=/etc/fink/server1.env
WorkingDirectory=/srv/fink
ExecStart=/usr/bin/java -Duser.timezone=Asia/Seoul -Xms512m -Xmx2g -jar /srv/fink/external-server.jar --spring.config.location=file:/etc/fink/server1.properties
Restart=on-failure
RestartSec=10
[Install]
WantedBy=multi-user.target
UNIT
systemctl daemon-reload
systemctl enable --now fink-server1 >>"$LOG" 2>&1

for i in $(seq 1 40); do
    if curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:8080/csrf | grep -q 200; then break; fi
    sleep 6
done
code=$(curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:8080/csrf || true)
[ "$code" = "200" ] || { journalctl -u fink-server1 -n 60 --no-pager >>"$LOG"; fail "서버1 이 안 켜짐 ( /csrf $code )"; }
install_update_command
report "서버1 켜짐 , 직원 https://$SERVER1_EIP , 고객 CloudFront"
echo "ok" | aws s3 cp - "$STATE/server1-ok" >/dev/null
