"""원본 SQL 두 개에서 첫 실행 조건만 AWS 원장 DB용으로 바꾼 배포용 SQL을 만든다. 원본이 바뀌어 조건 문구가 다르면 멈춘다."""
import sys,hashlib
from pathlib import Path
SRC=Path(sys.argv[1])/'internal-server/src/main/resources/db'; OUT=Path(sys.argv[2]); OUT.mkdir(parents=True,exist_ok=True)
OLD={
'credit-funding.sql':""" IF current_database() !~ '^fink_bank_isolated_[a-f0-9]{32}$'
 OR host(inet_server_addr())<>'127.0.0.1' OR inet_server_port()=15432
""",
'credit-funding-recovery.sql':""" IF current_database() !~ '^fink_bank_isolated_[a-f0-9]{32}$'
 OR host(inet_server_addr())<>'127.0.0.1' OR inet_server_port() IN (5432,15432)
"""}
# 원장 DB 이름, RDS 여부, 승인 문구가 모두 맞을 때만 실행된다.
AWS=""" IF current_database()<>'fink_ledger'
 OR NOT EXISTS(SELECT 1 FROM pg_roles WHERE rolname='rds_superuser')
 OR inet_server_addr() IS NULL OR inet_server_addr()<<'127.0.0.0/8'::inet
 OR current_setting('fink.credit_deploy_approval',true) IS DISTINCT FROM 'FINK_AWS_LEDGER_CREDIT_APPROVED'
"""
REHEARSAL=" IF current_database() !~ '^fink_rehearsal_' OR host(inet_server_addr())<>'127.0.0.1' OR inet_server_port()<>15433\n"
for name,old in OLD.items():
    text=(SRC/name).read_text(encoding='utf-8').replace('\r\n','\n')
    if text.count(old)!=1: raise SystemExit(f'{name}: 원본 조건이 예상과 다르다')
    digest=hashlib.sha256(text.encode()).hexdigest()[:16]
    for suffix,guard in (('aws',AWS),('rehearsal',REHEARSAL)):
        (OUT/name.replace('.sql',f'.{suffix}.sql')).write_text(f'-- {name} (sha256 {digest}) 에서 실행 조건만 바꾼 {suffix} 용\n'+text.replace(old,guard),encoding='utf-8',newline='\n')
    print(name,digest)
