#!/bin/bash
# 서버1 에 마이너스통장 실행 환경 설치 ( root , 여러 번 돌려도 있는 것은 그대로 둔다 )
#   여신 PostgreSQL 127.0.0.1:15432 · 여신 API 127.0.0.1:18080 ( mTLS ) · 위험 분석 127.0.0.1:18000 , 모두 이 EC2 안에서만 열린다
#   비밀 값은 여기서 만들고 화면에 찍지 않는다 . 은행 원장 DB ( RDS DB2 ) 와 서버1 · 서버2 설정은 건드리지 않는다
set -euo pipefail
source /etc/fink/hosts.env; export AWS_DEFAULT_REGION="$REGION"
KIT="s3://$DEPLOY_BUCKET/kit/credit"; H=/srv/fink/credit; E=/etc/fink/credit; SERVER2_IP="${1:?서버2 사설 IP}"
umask 077; mkdir -p $H $E/tls; chmod 755 $H; chmod 711 $E; [ "$(stat -c %a /etc/fink)" = 755 ] || [ "$(stat -c %a /etc/fink)" = 711 ] || echo "확인: /etc/fink 권한 $(stat -c %a /etc/fink)"

echo "[1] 설치"
if ! rpm -q postgresql17-server postgresql17-contrib python3.12 >/dev/null 2>&1; then
  # psql 16 ( 처음 배포 때 DB 되살리기용 ) 과 17 은 파일이 겹쳐 함께 못 둔다 . 서비스는 쓰지 않는 도구라 17 로 바꾼다
  old=$(rpm -qa 'postgresql16*'); [ -z "$old" ] || rpm -e $old
  dnf install -y -q --exclude='postgresql16*' postgresql17 postgresql17-server postgresql17-contrib python3.12 >/tmp/credit-dnf.log 2>&1 || { tail -5 /tmp/credit-dnf.log; dnf install -y -q postgresql16 >/dev/null 2>&1; exit 1; }
fi
psql --version; id fink >/dev/null
id fink-credit >/dev/null 2>&1 || useradd -r -M -s /sbin/nologin fink-credit
if ! swapon --show | grep -q /swapfile; then dd if=/dev/zero of=/swapfile bs=1M count=2048 status=none; chmod 600 /swapfile; mkswap /swapfile >/dev/null; swapon /swapfile; echo '/swapfile none swap sw 0 0' >> /etc/fstab; fi

echo "[2] 비밀 값"
if [ ! -f $E/secrets.env ]; then
  r(){ openssl rand -hex 32; }; k(){ openssl rand -base64 48 | tr -d '\n'; }
  cat > $E/secrets.env.new <<S
OWNER_PW=$(r)
APP_PW=$(r)
MIGRATOR_PW=$(r)
AI_TOKEN=$(r)
WORKER_PW=$(r)
OTP_PEPPER=$(r)
K_APPROVAL=$(k)
K_BANK_AUTH=$(k)
K_BANK_RESULT=$(k)
CONTACT_KEY=$(k)
S
  mv $E/secrets.env.new $E/secrets.env
fi
source $E/secrets.env

echo "[3] 인증서 ( 여신 전용 CA )"
cd $E/tls
if [ ! -f ca.crt ]; then
  openssl req -x509 -newkey rsa:2048 -nodes -keyout ca.key -out ca.crt -days 90 -subj /CN=fink-credit-aws-ca -addext basicConstraints=critical,CA:TRUE -addext keyUsage=critical,keyCertSign,cRLSign 2>/dev/null
  mk(){ printf 'basicConstraints=critical,CA:FALSE\nkeyUsage=critical,digitalSignature,keyEncipherment\nextendedKeyUsage=%s\nsubjectAltName=%s\n' "$3" "$4" > x.ext
        openssl req -new -newkey rsa:2048 -nodes -keyout $1.key -out x.csr -subj "/CN=$2" 2>/dev/null; openssl x509 -req -in x.csr -CA ca.crt -CAkey ca.key -CAcreateserial -out $1.crt -days 90 -extfile x.ext 2>/dev/null; rm -f x.csr x.ext; }
  L=DNS:localhost,IP:127.0.0.1
  mk server2 localhost serverAuth "$L,IP:$SERVER2_IP"; mk platform-server localhost serverAuth $L; mk credit-server localhost serverAuth $L
  mk server1 external-server clientAuth $L; mk credit-client fink-credit clientAuth $L
fi
openssl verify -CAfile ca.crt server2.crt platform-server.crt credit-server.crt server1.crt credit-client.crt | grep -vc OK || true
chgrp fink platform-server.key server1.key; chgrp fink-credit credit-server.key credit-client.key; chmod 640 platform-server.key server1.key credit-server.key credit-client.key; chmod 644 *.crt; chmod 711 $E/tls

cd $H
echo "[4] 여신 DB"
PGB=$(dirname "$(rpm -ql postgresql17-server | grep '/initdb$' | head -1)"); D=$H/pg
if [ ! -f $D/PG_VERSION ]; then
  install -d -o postgres -g postgres -m 700 $D; P=$(mktemp); echo "$OWNER_PW" > $P; chown postgres $P
  (cd /tmp && runuser -u postgres -- $PGB/initdb -D $D -U credit_owner --auth=scram-sha-256 --encoding=UTF8 --locale=C --pwfile=$P >/dev/null); rm -f $P
  printf "\nlisten_addresses='127.0.0.1'\nport=15432\nunix_socket_directories=''\nshared_buffers='128MB'\nmax_connections=40\ntimezone='Asia/Seoul'\npassword_encryption='scram-sha-256'\nlog_statement='none'\nlog_min_error_statement='panic'\n" >> $D/postgresql.conf
  printf 'host all all 127.0.0.1/32 scram-sha-256\n' > $D/pg_hba.conf; chown postgres $D/pg_hba.conf
fi
cat > /etc/systemd/system/fink-credit-db.service <<U
[Unit]
Description=Fink credit PostgreSQL ( 127.0.0.1:15432 )
After=network.target
[Service]
Type=notify
User=postgres
ExecStart=$PGB/postgres -D $D
KillMode=mixed
KillSignal=SIGINT
TimeoutSec=60
Restart=on-failure
[Install]
WantedBy=multi-user.target
U
systemctl daemon-reload; systemctl enable -q --now fink-credit-db
PSQL=$PGB/psql; [ -x $PSQL ] || PSQL=$(rpm -ql postgresql17 | grep '/psql$' | head -1); [ -x "$PSQL" ] || PSQL=psql
o(){ PGPASSWORD=$OWNER_PW $PSQL -X -q -tA -v ON_ERROR_STOP=1 -h 127.0.0.1 -p 15432 -U credit_owner "$@"; }
for i in $(seq 1 30); do o -d postgres -c 'select 1' >/dev/null 2>&1 && break; sleep 1; done
if [ -z "$(o -d postgres -c "SELECT 1 FROM pg_database WHERE datname='fink_credit_dev'")" ]; then
  # provisioning/provision.sql 과 같은 내용 ( 비밀번호 묻는 두 줄만 값으로 )
  aws s3 cp $KIT/provision.sql $H/provision.sql --only-show-errors
  sed -e "s/^\\\\password fink_credit_migrator.*/ALTER ROLE fink_credit_migrator PASSWORD '$MIGRATOR_PW';/" -e "s/^\\\\password fink_credit_app.*/ALTER ROLE fink_credit_app PASSWORD '$APP_PW';/" $H/provision.sql | PGOPTIONS='-c client_min_messages=warning' o -d postgres -f -
fi

echo "[5] 여신 API · 위험 분석 프로그램"
aws s3 cp $KIT/credit-api.jar $H/credit-api.jar --only-show-errors; aws s3 cp $KIT/credit-ai.tar.gz $H/credit-ai.tar.gz --only-show-errors
rm -rf $H/app.new; mkdir -p $H/app.new; tar -xzf $H/credit-ai.tar.gz -C $H/app.new; rm -rf $H/app; mv $H/app.new $H/app; chmod -R a+rX $H/app; chmod 755 $H/app; chmod 644 $H/credit-api.jar
if [ ! -x $H/venv/bin/python ]; then (umask 022; python3.12 -m venv $H/venv; $H/venv/bin/pip install -q -r $H/app/credit-ai/requirements-aws.txt); fi

echo "[6] 여신 DB 표 만들기 ( Flyway V001~V031 , 원본 그대로 )"
n=$(o -d fink_credit_dev -c "SELECT CASE WHEN to_regclass('credit.flyway_schema_history') IS NULL THEN 0 ELSE 1 END")
if [ "$n" = 0 ] || [ "$(o -d fink_credit_dev -c 'SELECT max(version::int) FROM credit.flyway_schema_history WHERE success AND version IS NOT NULL')" != 31 ]; then
  CREDIT_DB_PORT=15432 CREDIT_DB_URL=jdbc:postgresql://127.0.0.1:15432/fink_credit_dev CREDIT_MIGRATIONS_ENABLED=true CREDIT_MIGRATION_APPROVAL=CREDIT_DEV_MIGRATION_APPROVED CREDIT_MIGRATION_PASSWORD=$MIGRATOR_PW \
  CREDIT_INFRASTRUCTURE_ENABLED=false CREDIT_DB_ENABLED=false CREDIT_REDIS_ENABLED=false java -Duser.timezone=Asia/Seoul -jar $H/credit-api.jar --spring.main.web-application-type=none > $H/flyway.log 2>&1 || { tail -5 $H/flyway.log | cut -c1-300; exit 1; }
fi
echo "표 판: $(o -d fink_credit_dev -c "SELECT count(*)||'개, 마지막 V'||max(version::int) FROM credit.flyway_schema_history WHERE success AND version IS NOT NULL")"
o -d fink_credit_dev >/dev/null <<S
INSERT INTO credit_funding_guard.approval_key VALUES('credit-aws',decode('$K_APPROVAL','base64'),true) ON CONFLICT DO NOTHING;
INSERT INTO credit_funding_guard.bank_result_key VALUES('bank-result-aws',decode('$K_BANK_RESULT','base64')) ON CONFLICT DO NOTHING;
S

echo "[7] 서비스"
cat > $E/ai.env <<S
CREDIT_AI_ENABLED=true
CREDIT_AI_LOCAL_DIRECT=true
CREDIT_AI_SERVICE_TOKEN=$AI_TOKEN
CREDIT_ANALYSIS_TRANSPORT=direct-local
CREDIT_ANALYSIS_REDIS_ENABLED=false
S
cat > $E/api.env <<S
CREDIT_AI_ENABLED=true
CREDIT_AI_LOCAL_DIRECT=true
CREDIT_AI_SERVICE_TOKEN=$AI_TOKEN
CREDIT_ANALYSIS_WORKER_PASSWORD=$WORKER_PW
CREDIT_ANALYSIS_TRANSPORT=direct-local
CREDIT_ANALYSIS_REDIS_ENABLED=false
CREDIT_INFRASTRUCTURE_ENABLED=true
CREDIT_DB_ENABLED=true
CREDIT_DB_PORT=15432
CREDIT_DB_URL=jdbc:postgresql://127.0.0.1:15432/fink_credit_dev
CREDIT_DB_PASSWORD=$APP_PW
CREDIT_MIGRATIONS_ENABLED=false
CREDIT_REDIS_ENABLED=false
CREDIT_FINANCE_SCHEDULER_ENABLED=true
CREDIT_BRIDGE_OTP_PEPPER=$OTP_PEPPER
S
B=--spring.ssl.bundle.pem; T=file:$E/tls
cat > /etc/systemd/system/fink-credit-ai.service <<U
[Unit]
Description=Fink credit risk model ( 127.0.0.1:18000 )
After=network.target
[Service]
User=fink-credit
EnvironmentFile=$E/ai.env
WorkingDirectory=$H/app/credit-ai
ExecStart=$H/venv/bin/python -B -m credit_ai
Restart=on-failure
RestartSec=10
[Install]
WantedBy=multi-user.target
U
cat > /etc/systemd/system/fink-credit-api.service <<U
[Unit]
Description=Fink credit API ( 127.0.0.1:18080 , mTLS )
After=fink-credit-db.service
Requires=fink-credit-db.service
[Service]
User=fink-credit
EnvironmentFile=$E/api.env
WorkingDirectory=$H
ExecStart=/usr/bin/java -Duser.timezone=Asia/Seoul -Xms128m -Xmx512m -jar $H/credit-api.jar --spring.profiles.active=fink-bridge --server.address=127.0.0.1 --server.port=18080 --server.ssl.enabled=true --server.ssl.client-auth=need --server.ssl.bundle=credit-local --credit.bridge.enabled=true --credit.bridge.approval-enabled=true --credit.bridge.recommendation-cap=3000000 --credit.bridge.recommendation-rate=0.06 --credit.funding.enabled=true --credit.platform.enabled=true --credit.platform.url=https://127.0.0.1:18443 --credit.funding.worker-enabled=true --credit.platform.sms-enabled=true $B.credit-local.keystore.certificate=$T/credit-server.crt $B.credit-local.keystore.private-key=$T/credit-server.key $B.credit-local.truststore.certificate=$T/ca.crt $B.credit-platform-client.keystore.certificate=$T/credit-client.crt $B.credit-platform-client.keystore.private-key=$T/credit-client.key $B.credit-platform-client.truststore.certificate=$T/ca.crt
Restart=on-failure
RestartSec=10
[Install]
WantedBy=multi-user.target
U
systemctl daemon-reload; systemctl enable -q fink-credit-ai; systemctl restart fink-credit-ai
sleep 4; echo "위험 분석: $(curl -s http://127.0.0.1:18000/health/ready)"
echo "설치 끝 ( 여신 API 는 은행 연결 뒤에 켠다 )"; free -m | sed -n 2,3p
