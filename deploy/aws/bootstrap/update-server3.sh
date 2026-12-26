#!/bin/bash
# 서버3 최신본으로 바꾸기 ( sudo fink-update ) : S3 kit/server3 의 코드 묶음을 받아 덮고 일꾼 두 개를 다시 켠다
#   ai-server-code.tar.gz ( 코드만 , 몇 MB ) 가 있으면 그것을 , 없으면 ai-server.tar.gz ( 모델 포함 )
#   .venv 와 .env 는 묶음에 없어서 그대로 남는다
set -euo pipefail
source /etc/fink/hosts.env
export AWS_DEFAULT_REGION="$REGION"
KIT="s3://$DEPLOY_BUCKET/kit/server3"
APP=/srv/fink/ai-server

echo "[1] 받기"
if aws s3 ls "$KIT/ai-server-code.tar.gz" >/dev/null 2>&1; then
    aws s3 cp "$KIT/ai-server-code.tar.gz" /tmp/ai-server.tar.gz
else
    aws s3 cp "$KIT/ai-server.tar.gz" /tmp/ai-server.tar.gz
fi
tar -xzf /tmp/ai-server.tar.gz -C /srv/fink && rm -f /tmp/ai-server.tar.gz

echo "[2] 라이브러리 ( requirements.txt 에 새로 생긴 것만 설치 )"
( cd "$APP" && .venv/bin/pip install -q -r requirements.txt )
chown -R fink:fink "$APP"

echo "[3] 일꾼 다시 켜기"
systemctl restart fink-job-worker fink-rule-worker
sleep 15
if systemctl is-active --quiet fink-job-worker && systemctl is-active --quiet fink-rule-worker; then
    echo "끝 : 일꾼 2개 켜짐"
else
    echo "일꾼이 안 켜짐 ( journalctl -u fink-job-worker -u fink-rule-worker -n 80 으로 원인 보기 )"; exit 1
fi
