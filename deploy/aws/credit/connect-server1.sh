#!/bin/bash
# 은행 연결 ( 서버1 , root ) : check → DB 를 읽기만 , share → 서버2 에 줄 인증서 · 열쇠 올리기 , sql → DB 백업 뒤 표 추가 , on → 여신 API 켜기
set -euo pipefail
source /etc/fink/hosts.env; source /etc/fink/credit/secrets.env; export AWS_DEFAULT_REGION="$REGION"
E=/etc/fink/credit; W=/root/fink/credit-sql; KIT="s3://$DEPLOY_BUCKET/kit/credit"; SERVER2_IP="${2:-}"
source /root/fink/db-admin.env
db1(){ PGPASSWORD="$DB1_MASTER_PASSWORD" psql -X -q -v ON_ERROR_STOP=1 -h "$DB1_HOST" -U "$DB_MASTER_USER" -d fink_service "$@"; }
db2(){ PGPASSWORD="$DB2_MASTER_PASSWORD" psql -X -q -v ON_ERROR_STOP=1 -h "$DB2_HOST" -U "$DB_MASTER_USER" -d fink_ledger "$@"; }
case "$1" in
check)
  db2 -tAc "SELECT current_user,(SELECT rolsuper FROM pg_roles WHERE rolname=current_user),(SELECT rolcreaterole FROM pg_roles WHERE rolname=current_user),host(inet_server_addr()),current_setting('server_version')"
  db2 -tAc "SELECT 'DB2 회원 '||(SELECT count(*) FROM member)||' 계좌 '||(SELECT count(*) FROM account)||' 원장 '||(SELECT count(*) FROM ledger)||' 여신 표 '||(SELECT count(*) FROM pg_tables WHERE tablename LIKE 'credit_%')||' 확장 '||(SELECT string_agg(extname,',') FROM pg_extension)||' 표 주인 '||(SELECT string_agg(DISTINCT tableowner,',') FROM pg_tables WHERE schemaname='public')"
  db1 -tAc "SELECT 'DB1 이체 '||(SELECT count(*) FROM transfer)||' transfer_intent '||coalesce(to_regclass('public.transfer_intent')::text,'없음')||' 직원 '||(SELECT count(*) FROM employee)" ;;
share)
  T=$(mktemp -d); cp $E/tls/server2.crt $E/tls/server2.key $E/tls/ca.crt $T/; echo "CREDIT_BANK_AUTH_KEY=$K_BANK_AUTH" > $T/server2.env
  tar -czf - -C $T . | aws s3 cp - "s3://$DEPLOY_BUCKET/state/credit-server2.tgz" --only-show-errors; rm -rf $T; echo "서버2 몫 올림" ;;
sql)
  D=/root/fink/backup-$(date +%Y%m%d-%H%M); umask 077; mkdir -p $D $W
  PGPASSWORD="$DB2_MASTER_PASSWORD" pg_dump -Fc -h "$DB2_HOST" -U "$DB_MASTER_USER" -d fink_ledger -f $D/fink_ledger.dump
  PGPASSWORD="$DB1_MASTER_PASSWORD" pg_dump -Fc -h "$DB1_HOST" -U "$DB_MASTER_USER" -d fink_service -f $D/fink_service.dump || echo "DB1 전체 백업은 건너뜀 ( RDS 스냅샷 있음 )"
  ls -la $D | awk 'NR>3{print $5,$9}'; aws s3 cp $KIT/sql/ $W/ --recursive --only-show-errors
  C="SELECT count(*)||'/'||md5(string_agg(md5(l::text),'' ORDER BY entry_id)) FROM ledger l"; before=$(db2 -tAc "$C")
  db2 -f $W/ledger-transfer-write.sql
  for f in credit-funding.aws.sql credit-funding-recovery.aws.sql; do PGOPTIONS="-c fink.credit_deploy_approval=FINK_AWS_LEDGER_CREDIT_APPROVED" db2 -f $W/$f; echo "$f 적용"; done
  db2 -f $W/credit-funding-draw-window.sql; echo "인출 비밀번호 입력 시간 180초"
  db2 >/dev/null <<S
INSERT INTO credit_bank_guard.signing_key(key_id,purpose,secret) VALUES('credit-aws','CREDIT_APPROVAL',decode('$K_APPROVAL','base64')),('bank-auth-aws','BANK_AUTH',decode('$K_BANK_AUTH','base64')),('bank-result-aws','BANK_RESULT',decode('$K_BANK_RESULT','base64')) ON CONFLICT DO NOTHING;
S
  db1 -f $W/transfer-write.sql; [ "$before" = "$(db2 -tAc "$C")" ] && echo "원장 내용 그대로 ( ${before%%/*}줄 )" || { echo "원장이 달라졌다"; exit 1; } ;;
env)
  printf 'CREDIT_CONTACT_KEY=%s\nSERVER2_IP=%s\n' "$CONTACT_KEY" "$SERVER2_IP" > $E/server1.env; chown root:fink $E/server1.env; chmod 640 $E/server1.env
  mkdir -p /etc/systemd/system/fink-server1.service.d; printf '[Service]\nEnvironmentFile=/etc/fink/credit/server1.env\n' > /etc/systemd/system/fink-server1.service.d/credit.conf; systemctl daemon-reload; echo "서버1 설정 준비" ;;
on)
  c(){ curl -s -m 5 -o /dev/null -w '%{http_code}' --cacert $E/tls/ca.crt "$@" || true; }
  echo "서버2 인증서 없이: $(c https://$SERVER2_IP:18444/internal/ledger/credit/accounts/1/1/state) ( 000 이면 거절 )"
  echo "서버2 인증서로: $(c --cert $E/tls/server1.crt --key $E/tls/server1.key https://$SERVER2_IP:18444/internal/ledger/credit/accounts/1/1/state)"
  systemctl enable -q fink-credit-api; systemctl restart fink-credit-api
  for i in $(seq 1 30); do sleep 3; journalctl -u fink-credit-api --since -3min --no-pager | grep -q 'Started ' && break; done
  systemctl is-active fink-credit-db fink-credit-ai fink-credit-api fink-server1 nginx | tr '\n' ' '; echo; journalctl -u fink-credit-api --since -3min --no-pager | grep -E 'Started |ERROR|Caused' | cut -c1-220 | tail -5; free -m | sed -n 2,3p ;;
esac
