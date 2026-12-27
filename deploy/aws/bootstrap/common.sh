#!/bin/bash
# 세 서버가 같이 쓰는 도우미 ( 각 serverN.sh 가 source 한다 )
# /etc/fink/hosts.env 는 CloudFormation UserData 가 적어 준다 ( RDS · Redis · EFS 주소 , 버킷 이름 )
set -euo pipefail
# 처음 켜질 때 ( cloud-init ) 는 HOME 이 없어서 ollama · pip 가 멈춘다 ( 12-26 서버3 에서 확인 )
export HOME="${HOME:-/root}"
source /etc/fink/hosts.env
export AWS_DEFAULT_REGION="$REGION"
KIT="s3://$DEPLOY_BUCKET/kit"
STATE="s3://$DEPLOY_BUCKET/state"
LOG=/var/log/fink-bootstrap.log

# 진행 상황을 S3 state/logs/ 에 올린다 ( 콘솔 S3 화면에서 열어 보면 어디까지 됐는지 보인다 )
report(){
    echo "$(date '+%F %T') [$SERVER] $*" | tee -a "$LOG"
    tail -n 80 "$LOG" | aws s3 cp - "$STATE/logs/$SERVER.log" >/dev/null 2>&1 || true
}
fail(){
    report "실패 : $*"
    echo "$*" | aws s3 cp - "$STATE/$SERVER-failed" >/dev/null 2>&1 || true
    exit 1
}
trap 'fail "줄 $LINENO 에서 멈춤"' ERR

# S3 의 표시 파일이 생길 때까지 기다리기 ( $1 = state/ 아래 이름 , $2 = 최대 분 )
wait_state(){
    local name="$1" minutes="${2:-90}"
    for i in $(seq 1 $(( minutes * 2 ))); do
        if aws s3 ls "$STATE/$name" >/dev/null 2>&1; then return 0; fi
        sleep 30
    done
    fail "$name 를 ${minutes}분 기다렸지만 안 생김"
}

# env 파일을 systemd 가 읽는 모양으로 ( 줄 끝 \r 빼기 )
clean_env(){ sed -i 's/\r$//' "$1"; chmod 600 "$1"; }

# EFS 를 /srv/fink/explanation-files 에 붙이기 ( 서버1 · 서버3 이 같은 소명 서류 폴더를 본다 )
mount_efs(){
    mkdir -p /srv/fink/explanation-files
    if ! mountpoint -q /srv/fink/explanation-files; then
        for i in $(seq 1 20); do
            mount -t nfs4 -o nfsvers=4.1,rsize=1048576,wsize=1048576,hard,timeo=600,retrans=2,noresvport \
                "$EFS_ID.efs.$REGION.amazonaws.com:/" /srv/fink/explanation-files && break
            sleep 15
        done
        mountpoint -q /srv/fink/explanation-files || fail "EFS 를 못 붙임"
        echo "$EFS_ID.efs.$REGION.amazonaws.com:/ /srv/fink/explanation-files nfs4 nfsvers=4.1,hard,timeo=600,retrans=2,noresvport,_netdev 0 0" >> /etc/fstab
    fi
    chown 1500:1500 /srv/fink/explanation-files
}

# 최신본 받기 명령 ( sudo fink-update ) : 부를 때마다 S3 의 update-서버.sh 를 새로 받아 실행한다
install_update_command(){
    cat > /usr/local/bin/fink-update <<'WRAP'
#!/bin/bash
source /etc/fink/hosts.env
export AWS_DEFAULT_REGION="$REGION"
aws s3 cp "s3://$DEPLOY_BUCKET/kit/bootstrap/update-__SERVER__.sh" /root/fink/update.sh >/dev/null
sed -i 's/\r$//' /root/fink/update.sh
bash /root/fink/update.sh
WRAP
    sed -i "s/__SERVER__/$SERVER/" /usr/local/bin/fink-update
    chmod 755 /usr/local/bin/fink-update
}

# 앱 계정 ( 서버마다 같은 번호 1500 , EFS 파일 주인이 같게 )
make_user(){
    getent group fink >/dev/null || groupadd -g 1500 fink
    id fink >/dev/null 2>&1 || useradd -u 1500 -g 1500 -r -m -d /srv/fink -s /sbin/nologin fink
    mkdir -p /srv/fink /var/log/fink /etc/fink
    chown fink:fink /srv/fink /var/log/fink
}
