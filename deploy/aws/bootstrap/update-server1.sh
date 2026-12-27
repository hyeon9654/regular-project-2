#!/bin/bash
# 서버1 최신본으로 바꾸기 ( sudo fink-update ) : S3 kit/server1 의 jar · 직원 웹 · 설정 · Nginx 를 다시 받아 켠다
# 새 jar 로 안 켜지면 바로 전 jar 로 되돌린다
set -euo pipefail
source /etc/fink/hosts.env
export AWS_DEFAULT_REGION="$REGION"
KIT="s3://$DEPLOY_BUCKET/kit/server1"

echo "[1] 받기"
cp /srv/fink/external-server.jar /srv/fink/external-server.jar.bak
aws s3 cp "$KIT/external-server.jar" /srv/fink/external-server.jar
aws s3 cp "$KIT/application.properties" /etc/fink/server1.properties
aws s3 sync "$KIT/staff-web/" /srv/fink/staff-web/ --delete --exact-timestamps   # 크기가 같은 index.html 도 새것으로
aws s3 cp "$KIT/nginx-fink.conf" /etc/nginx/conf.d/fink.conf
chown fink:fink /srv/fink/external-server.jar
chown root:fink /etc/fink/server1.properties; chmod 640 /etc/fink/server1.properties
chmod -R a+rX /srv/fink/staff-web

echo "[2] Nginx 다시 읽기 ( 직원 웹은 새로고침하면 바로 바뀜 )"
nginx -t && systemctl reload nginx

echo "[3] 서버1 다시 켜기"
systemctl restart fink-server1
for i in $(seq 1 40); do
    if [ "$(curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:8080/csrf || true)" = "200" ]; then
        echo "끝 : 서버1 새 jar 로 켜짐"; exit 0
    fi
    sleep 6
done
echo "새 jar 로 안 켜져서 전 jar 로 되돌림 ( journalctl -u fink-server1 -n 80 으로 원인 보기 )"
cp /srv/fink/external-server.jar.bak /srv/fink/external-server.jar
systemctl restart fink-server1
exit 1
