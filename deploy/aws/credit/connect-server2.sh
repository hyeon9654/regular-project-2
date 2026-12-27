#!/bin/bash
# 서버2 에 마이너스통장 인증서 · 열쇠 놓기 ( root ) , 서버1 이 state/credit-server2.tgz 로 잠깐 올려 둔 것을 받는다
set -euo pipefail
source /etc/fink/hosts.env; export AWS_DEFAULT_REGION="$REGION"
umask 077; mkdir -p /etc/fink/credit; aws s3 cp "s3://$DEPLOY_BUCKET/state/credit-server2.tgz" /tmp/c2.tgz --only-show-errors
tar -xzf /tmp/c2.tgz -C /etc/fink/credit; rm -f /tmp/c2.tgz
IP=$(hostname -I | tr ' ' '\n' | grep '^10\.0\.' | head -1)
grep -q '^SERVER2_IP=' /etc/fink/credit/server2.env || echo "SERVER2_IP=$IP" >> /etc/fink/credit/server2.env
chown -R root:fink /etc/fink/credit; chmod 750 /etc/fink/credit; chmod 640 /etc/fink/credit/*
mkdir -p /etc/systemd/system/fink-server2.service.d; printf '[Service]\nEnvironmentFile=/etc/fink/credit/server2.env\n' > /etc/systemd/system/fink-server2.service.d/credit.conf
systemctl daemon-reload; echo "서버2 인증서 · 열쇠 준비 ( $IP )"; openssl x509 -in /etc/fink/credit/server2.crt -noout -ext subjectAltName 2>/dev/null | tail -1
