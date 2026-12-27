#!/bin/bash
# 샘플 소명 서류를 EFS 에 넣고 DB 위치를 바꾸기 ( root 로 실행 , 이 폴더에 files/ · mapping.csv · SHA256SUMS 가 있어야 함 )
#   서버1 : install_files.sh plan   바뀔 것만 보여 주고 전부 취소 ( 파일 · DB 그대로 )
#   서버1 : install_files.sh files  EFS 에 새 파일 넣기 ( 있는 파일은 덮어쓰지 않음 , 실패하면 이번에 넣은 것만 지움 )
#   서버1 · 서버3 : install_files.sh check  서버 프로그램 계정 ( fink ) 으로 전부 읽히는지 확인 ( SHA256SUMS 만 있으면 됨 )
#   서버1 : install_files.sh db     DB 백업 뒤 위치 바꾸기 ( 한 트랜잭션 )
#   서버1 : install_files.sh undo   DB 위치를 원래대로 돌리고 , 이번 작업에서 넣은 파일 중 DB 가 안 쓰는 것만 지우기
set -euo pipefail
cd "$(dirname "$0")"
DEST="${EXPLANATION_STORAGE_DIR:-/srv/fink/explanation-files}"
KEEP=/root/fink/sample-evidence                       # 백업과 이번에 넣은 파일 목록을 두는 곳
NEW="$KEEP/new-files.txt"

db(){
    source /etc/fink/hosts.env; source /root/fink/db-admin.env
    PGPASSWORD="$DB1_MASTER_PASSWORD" psql -X -v ON_ERROR_STOP=1 -h "$DB1_HOST" -U "$DB_MASTER_USER" -d fink_service "$@"
}
check(){ runuser -u fink -- bash -c 'cd "$1" && sha256sum -c --quiet -' _ "$DEST" < SHA256SUMS && echo "읽기 확인 : $(wc -l < SHA256SUMS)개 모두 정상"; }
mounted(){ mountpoint -q "$DEST" || { echo "EFS 가 안 붙어 있음 : $DEST"; exit 1; }; }

case "${1:-}" in
plan)
    (cd files && sha256sum -c --quiet ../SHA256SUMS) && echo "묶음 파일 정상"
    there=0; while read -r _ name; do [ -e "$DEST/$name" ] && there=$((there + 1)); done < SHA256SUMS || true
    echo "새로 넣을 파일 $(( $(wc -l < SHA256SUMS) - there ))개 , 이미 있는 파일 ${there}개"
    db -v finish=ROLLBACK -f update_evidence.sql ;;
files)
    mounted; mkdir -p "$KEEP"; touch "$NEW"; made=()
    undo(){ echo "실패 : 이번에 넣은 ${#made[@]}개를 지움"; for f in "${made[@]}"; do rm -f "$DEST/$f"; sed -i "/^$f\$/d" "$NEW"; done; exit 1; }
    trap undo ERR
    (cd files && sha256sum -c --quiet ../SHA256SUMS)
    while read -r sum name; do
        if [ -e "$DEST/$name" ]; then
            echo "$sum  $DEST/$name" | sha256sum -c --quiet -    # 이미 있으면 내용이 같을 때만 넘어간다
            continue
        fi
        made+=("$name"); echo "$name" >> "$NEW"
        install -o fink -g fink -m 644 "files/$name" "$DEST/$name"
    done < SHA256SUMS
    check
    trap - ERR
    echo "새로 넣은 파일 ${#made[@]}개" ;;
check)
    mounted; check ;;
db)
    mounted; check; mkdir -p "$KEEP"; backup="$KEEP/evidence-$(date +%Y%m%d-%H%M%S).csv"
    db -c "\\copy (SELECT * FROM public.evidence ORDER BY file_id) TO '$backup' WITH (FORMAT csv, HEADER true)"
    echo "백업 : $backup ( $(( $(wc -l < "$backup") - 1 ))줄 )"
    db -v finish=COMMIT -f update_evidence.sql ;;
undo)
    mounted; db -v finish=COMMIT -f rollback.sql; used="$(mktemp)"
    db -At -c "SELECT substr(storage_key, 13) FROM public.evidence WHERE storage_key LIKE 'explanation/%'" > "$used"
    count=0
    while read -r name; do
        grep -qxF "$name" "$used" && continue
        rm -f "$DEST/$name"; count=$((count + 1))
    done < <(cat "$NEW")
    grep -xFf "$used" "$NEW" > "$NEW.left" || true; mv "$NEW.left" "$NEW"; rm -f "$used"; echo "지운 파일 ${count}개" ;;
*)
    sed -n '2,8p' "$0"; exit 1 ;;
esac
