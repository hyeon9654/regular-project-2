#!/bin/bash
# 서버2 EC2 처음 켜질 때 ( 프라이빗 서브넷 , 인터넷 없음 : S3 게이트웨이 엔드포인트로 묶음 · 패키지를 받는다 )
SERVER=server2
source /root/fink/common.sh

report "시작"
make_user

# 1. Java 17 ( dnf 가 안 되면 서버1 이 S3 에 올려 둔 Corretto 압축 파일 )
if dnf install -y java-17-amazon-corretto-headless >>"$LOG" 2>&1; then
    JAVA=/usr/bin/java
else
    report "dnf 로 Java 를 못 받음 , 서버1 이 올린 Corretto 를 기다림"
    wait_state corretto17.tar.gz 60
    aws s3 cp "$STATE/corretto17.tar.gz" /tmp/corretto17.tar.gz >/dev/null
    mkdir -p /opt/java && tar -xzf /tmp/corretto17.tar.gz -C /opt/java --strip-components=1
    JAVA=/opt/java/bin/java
fi
report "Java : $($JAVA -version 2>&1 | head -1)"

# 2. 묶음 받기
aws s3 cp "$KIT/server2/internal-server.jar" /srv/fink/internal-server.jar >/dev/null
aws s3 cp "$KIT/server2/application.properties" /etc/fink/server2.properties >/dev/null
aws s3 cp "$KIT/secrets/server2.env" /etc/fink/server2.env >/dev/null
clean_env /etc/fink/server2.env
chown fink:fink /srv/fink/internal-server.jar
chown root:fink /etc/fink/server2.env /etc/fink/server2.properties; chmod 640 /etc/fink/server2.env /etc/fink/server2.properties
report "묶음 받기 끝"

# 3. DB2 가 되살아날 때까지 ( 서버1 이 state/db-ready 를 만든다 )
wait_state db-ready 120
report "DB 준비 확인"

# 4. 서버2 서비스
cat > /etc/systemd/system/fink-server2.service <<UNIT
[Unit]
Description=Fink server2 (internal-server)
After=network-online.target
Wants=network-online.target
[Service]
User=fink
EnvironmentFile=/etc/fink/hosts.env
EnvironmentFile=/etc/fink/server2.env
WorkingDirectory=/srv/fink
ExecStart=$JAVA -Duser.timezone=Asia/Seoul -Xms256m -Xmx1g -jar /srv/fink/internal-server.jar --spring.config.location=file:/etc/fink/server2.properties
Restart=on-failure
RestartSec=10
[Install]
WantedBy=multi-user.target
UNIT
systemctl daemon-reload
systemctl enable --now fink-server2 >>"$LOG" 2>&1

for i in $(seq 1 40); do
    if journalctl -u fink-server2 --no-pager | grep -q 'Started InternalApplication'; then break; fi
    sleep 6
done
journalctl -u fink-server2 --no-pager | grep -q 'Started InternalApplication' \
    || { journalctl -u fink-server2 -n 60 --no-pager >>"$LOG"; fail "서버2 가 안 켜짐"; }
install_update_command
report "서버2 켜짐"
echo "ok" | aws s3 cp - "$STATE/server2-ok" >/dev/null
