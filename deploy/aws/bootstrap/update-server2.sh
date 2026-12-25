#!/bin/bash
# 서버2 최신본으로 바꾸기 ( sudo fink-update ) : S3 kit/server2 의 jar · 설정을 다시 받아 켠다 , 안 켜지면 전 jar 로
set -euo pipefail
source /etc/fink/hosts.env
export AWS_DEFAULT_REGION="$REGION"
KIT="s3://$DEPLOY_BUCKET/kit/server2"

echo "[1] 받기"
cp /srv/fink/internal-server.jar /srv/fink/internal-server.jar.bak
aws s3 cp "$KIT/internal-server.jar" /srv/fink/internal-server.jar
aws s3 cp "$KIT/application.properties" /etc/fink/server2.properties
chown fink:fink /srv/fink/internal-server.jar
chown root:fink /etc/fink/server2.properties; chmod 640 /etc/fink/server2.properties

echo "[2] 서버2 다시 켜기"
since="$(date '+%F %T')"
systemctl restart fink-server2
for i in $(seq 1 40); do
    if journalctl -u fink-server2 --since "$since" --no-pager | grep -q 'Started InternalApplication'; then
        echo "끝 : 서버2 새 jar 로 켜짐"; exit 0
    fi
    sleep 6
done
echo "새 jar 로 안 켜져서 전 jar 로 되돌림 ( journalctl -u fink-server2 -n 80 으로 원인 보기 )"
cp /srv/fink/internal-server.jar.bak /srv/fink/internal-server.jar
systemctl restart fink-server2
exit 1
