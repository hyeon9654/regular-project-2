#!/bin/bash
# 서버3 EC2 처음 켜질 때 ( Python 일꾼 2개 : 시황 · 이상거래 · 소명 job_worker , 업무 도우미 rule_worker , Ollama )
SERVER=server3
source /root/fink/common.sh

report "시작"
make_user

# 1. 프로그램 설치 ( Python 3.12 가 없으면 3.11 )
dnf install -y python3.12 python3.12-pip nfs-utils tar gzip libgomp >>"$LOG" 2>&1 && PY=python3.12 \
    || { dnf install -y python3.11 python3.11-pip nfs-utils tar gzip libgomp >>"$LOG" 2>&1 && PY=python3.11; }
report "설치 끝 : $($PY --version)"

# 2. 묶음 받기 ( 코드 + 모델 파일 )
aws s3 cp "$KIT/server3/ai-server.tar.gz" /tmp/ai-server.tar.gz >/dev/null
aws s3 cp "$KIT/server3/requirements-lock.txt" /tmp/requirements-lock.txt >/dev/null
aws s3 cp "$KIT/secrets/server3.env" /root/fink/server3.env >/dev/null
rm -rf /srv/fink/ai-server && tar -xzf /tmp/ai-server.tar.gz -C /srv/fink && rm -f /tmp/ai-server.tar.gz
report "묶음 받기 끝 : $(du -sh /srv/fink/ai-server | cut -f1)"

# 3. 라이브러리 ( 이 PC 에서 시험한 판 , 안 되면 판 없이 )
$PY -m venv /srv/fink/ai-server/.venv
/srv/fink/ai-server/.venv/bin/pip install -q --upgrade pip >>"$LOG" 2>&1
/srv/fink/ai-server/.venv/bin/pip install -q -r /tmp/requirements-lock.txt >>"$LOG" 2>&1 \
    || report "고정 판 설치 일부 실패 , requirements.txt 로 채움"
# 고정 판 뒤에 새로 생긴 라이브러리 ( 예 : 12-25 업무 도우미 대화 기록 langgraph-checkpoint-postgres , psycopg ) 를 채운다
( cd /srv/fink/ai-server && .venv/bin/pip install -q -r requirements.txt >>"$LOG" 2>&1 ) || fail "라이브러리 설치 실패"
report "라이브러리 설치 끝"

# 4. 소명 서류 폴더 ( 서버1 과 같은 EFS )
mount_efs

# 5. .env ( 받은 비밀 값 + 주소 )
clean_env /root/fink/server3.env
source /root/fink/server3.env
cat > /srv/fink/ai-server/.env <<ENV
RULE_DB_HOST=$DB1_HOST
RULE_DB_PORT=$RULE_DB_PORT
RULE_DB_NAME=$RULE_DB_NAME
RULE_DB_USER=$RULE_DB_USER
RULE_DB_PASSWORD=$RULE_DB_PASSWORD
GEMINI_API_KEY=$GEMINI_API_KEY
GOOGLE_VISION_API_KEY=$GOOGLE_VISION_API_KEY
AI_JOBS_REDIS_URL=rediss://:$REDIS_AUTH@$REDIS_HOST:6379/1
EXPLANATION_STORAGE_DIR=/srv/fink/explanation-files
EXPLANATION_LLM_URL=$EXPLANATION_LLM_URL
EXPLANATION_LLM_MODEL=$EXPLANATION_LLM_MODEL
EXPLANATION_LLM_API_KEY=${EXPLANATION_LLM_API_KEY:-}
EXPLANATION_LLM_TIMEOUT_SECONDS=${EXPLANATION_LLM_TIMEOUT_SECONDS:-180}
ENV
chown -R fink:fink /srv/fink/ai-server; chmod 600 /srv/fink/ai-server/.env
unset RULE_DB_PASSWORD REDIS_AUTH GEMINI_API_KEY GOOGLE_VISION_API_KEY EXPLANATION_LLM_API_KEY

# 6. Ollama ( 소명 서류 대조 LLM , 모델은 뒤에서 받는다 )
( curl -fsSL https://ollama.com/install.sh | sh >>"$LOG" 2>&1 && systemctl enable --now ollama >>"$LOG" 2>&1 \
  && ollama pull qwen3:4b-instruct >>"$LOG" 2>&1 && report "Ollama qwen3:4b-instruct 받음" ) || report "Ollama 설치 실패 ( 서류 대조만 안 됨 )" &

# 7. DB1 이 되살아날 때까지 기다렸다가 업무 도우미 규정 넣기
wait_state db-ready 120
( cd /srv/fink/ai-server && sudo -u fink .venv/bin/python -X utf8 -c "
from dotenv import load_dotenv; load_dotenv('.env')
from rule.save import save_doc
print('법령', save_doc('refund_law.txt')); print('가이드북', save_doc('guide_book.txt'))
" >>"$LOG" 2>&1 ) && report "규정 넣음" || report "규정 넣기 실패 ( 업무 도우미 확인 )"

# 8. 일꾼 2개
for unit in job:job_worker.py rule:"-m rule.rule_worker"; do
    name="${unit%%:*}"; cmd="${unit#*:}"
    cat > /etc/systemd/system/fink-$name-worker.service <<UNIT
[Unit]
Description=Fink server3 $name worker
After=network-online.target
Wants=network-online.target
[Service]
User=fink
WorkingDirectory=/srv/fink/ai-server
Environment=TZ=Asia/Seoul
ExecStart=/srv/fink/ai-server/.venv/bin/python -X utf8 -u $cmd
Restart=on-failure
RestartSec=10
[Install]
WantedBy=multi-user.target
UNIT
done
systemctl daemon-reload
systemctl enable --now fink-job-worker fink-rule-worker >>"$LOG" 2>&1
sleep 20
systemctl is-active --quiet fink-job-worker && systemctl is-active --quiet fink-rule-worker \
    || { journalctl -u fink-job-worker -u fink-rule-worker -n 60 --no-pager >>"$LOG"; fail "일꾼이 안 켜짐"; }
install_update_command
report "일꾼 2개 켜짐"
echo "ok" | aws s3 cp - "$STATE/server3-ok" >/dev/null
