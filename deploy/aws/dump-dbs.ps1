# 배포용 DB 묶음 만들기 ( 12-26 ) : 이 PC 의 fink_service ( DB1 ) , fink_ledger ( DB2 ) 를 pg_dump 로 받는다
# 받은 파일은 kit\db\ 에 두고 , 서버1 이 처음 켜질 때 RDS 로 되살린다 ( init2.sql 을 RDS 에서 돌리면 너무 오래 걸려서 )
# 비밀번호는 이 창에서만 쓰고 파일이나 화면에 남기지 않는다
# 실행 : powershell -ExecutionPolicy Bypass -File C:\BANK\deploy-kit\dump-dbs.ps1

$ErrorActionPreference = "Stop"
$bin = "C:\Program Files\PostgreSQL\17\bin"
$out = "C:\BANK\deploy-kit\kit\db"
New-Item -ItemType Directory -Force -Path $out | Out-Null

$env:PGHOST = "localhost"
$env:PGPORT = "5432"
$env:PGUSER = "postgres"
$env:PGCLIENTENCODING = "UTF8"

# 0. 관리자 비밀번호 ( 입력한 글자는 화면에 안 보임 )
$secure = Read-Host "postgres 관리자 비밀번호" -AsSecureString
$bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR( $secure )
$env:PGPASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR( $bstr )
[Runtime.InteropServices.Marshal]::ZeroFreeBSTR( $bstr )

try {
    foreach( $db in @( "fink_service" , "fink_ledger" ) ){
        $file = "$out\$db.sql.gz"
        Write-Host "[$db] 받는 중 ..."
        # -Fp : SQL 글 ( EC2 의 psql 판이 달라도 읽힌다 ) , gzip 압축 , --no-owner : RDS 관리자 계정이 주인이 되게 ( 권한 GRANT 는 그대로 )
        & "$bin\pg_dump.exe" -Fp --no-owner --compress=gzip:6 -d $db -f $file
        if( $LASTEXITCODE -ne 0 ){ throw "pg_dump 실패 ( $db )" }
        Write-Host ( "[$db] 끝 : {0:N1} MB" -f ( ( Get-Item $file ).Length / 1MB ) )
    }
    Write-Host "다 끝났습니다 ( $out )"
}
catch {
    Write-Host "멈춤 : $($_.Exception.Message)" -ForegroundColor Red
}
finally {
    Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue
}
