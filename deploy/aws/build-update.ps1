# 배포한 뒤 코드가 바뀌었을 때 : 바뀐 부분만 다시 빌드해서 update\kit\ 에 둔다 ( S3 의 kit\ 와 같은 자리 )
# 그다음 update\kit 안의 파일을 S3 fink-deploy-계정번호 버킷 kit\ 의 같은 자리에 올리고 , 그 서버에서 sudo fink-update
#
# 실행 예 : powershell -ExecutionPolicy Bypass -File C:\BANK\deploy-kit\build-update.ps1 server1 web
#   server1 : 서버1 jar ( external-server )
#   server2 : 서버2 jar ( internal-server )
#   web     : 직원 웹 빌드 ( 서버1 이 보여 준다 )
#   server3 : 서버3 코드만 ( 모델 파일 빼고 몇 MB , ai-server-code.tar.gz )
#   all     : 넷 다

param( [Parameter( ValueFromRemainingArguments = $true )][string[]]$Parts )

$ErrorActionPreference = "Stop"
$repo = "C:\KDT\main2\regular-project-2"
$out  = "C:\BANK\deploy-kit\update\kit"
if( -not $Parts -or $Parts -contains "all" ){ $Parts = @( "server1" , "server2" , "web" , "server3" ) }

# 지난번 결과는 지우고 새로 ( 올릴 것만 남게 )
if( Test-Path $out ){ Remove-Item -Recurse -Force $out }

Write-Host ( "저장소 : " + ( git -C $repo rev-parse --abbrev-ref HEAD ) + " " + ( git -C $repo log -1 --format="%h %s" ) )

foreach( $part in $Parts ){
    switch( $part ){
        "server1" {
            Write-Host "[server1] jar 빌드"
            Push-Location "$repo\external-server"; & .\gradlew.bat bootJar --offline -q; $code = $LASTEXITCODE; Pop-Location
            if( $code -ne 0 ){ throw "서버1 빌드 실패" }
            New-Item -ItemType Directory -Force "$out\server1" | Out-Null
            Copy-Item "$repo\external-server\build\libs\external-server-0.0.1.jar" "$out\server1\external-server.jar"
        }
        "server2" {
            Write-Host "[server2] jar 빌드"
            Push-Location "$repo\internal-server"; & .\gradlew.bat bootJar --offline -q; $code = $LASTEXITCODE; Pop-Location
            if( $code -ne 0 ){ throw "서버2 빌드 실패" }
            New-Item -ItemType Directory -Force "$out\server2" | Out-Null
            Copy-Item "$repo\internal-server\build\libs\internal-server-0.0.1.jar" "$out\server2\internal-server.jar"
        }
        "web" {
            Write-Host "[web] 직원 웹 빌드 ( 서버 연결 스위치 켬 )"
            Push-Location "$repo\front\staff-web"
            Set-Content -Path ".env.production.local" -Value "VITE_SERVER_LOGIN=true`nVITE_SERVER_MARKET=true" -Encoding ascii
            & npx vite build --outDir "$out\server1\staff-web" --emptyOutDir; $code = $LASTEXITCODE
            Pop-Location
            if( $code -ne 0 ){ throw "직원 웹 빌드 실패" }
        }
        "server3" {
            Write-Host "[server3] 코드 묶기 ( 모델 · .venv · .env 빼고 )"
            New-Item -ItemType Directory -Force "$out\server3" | Out-Null
            & tar.exe -czf "$out\server3\ai-server-code.tar.gz" -C $repo `
                --exclude=ai-server/.venv --exclude=__pycache__ --exclude=.pytest_cache --exclude=.env --exclude=*.env `
                --exclude=ai-server/market/model --exclude=ai-server/rule/model ai-server
            if( $LASTEXITCODE -ne 0 ){ throw "서버3 묶기 실패" }
        }
        default { throw "모르는 이름 : $part ( server1 , server2 , web , server3 , all )" }
    }
}

Write-Host ""
Write-Host "올릴 파일 ( S3 kit\ 의 같은 자리에 덮어쓰기 ) :"
Get-ChildItem $out -Recurse -File | Where-Object { $_.FullName -notmatch '\\staff-web\\assets\\' } | ForEach-Object {
    "  kit\" + $_.FullName.Substring( $out.Length + 1 ) + ( "  ( {0:N1} MB )" -f ( $_.Length / 1MB ) )
}
if( Test-Path "$out\server1\staff-web" ){ Write-Host "  kit\server1\staff-web\ 폴더 통째로 ( assets 포함 )" }
Write-Host ""
Write-Host "그다음 EC2 → 인스턴스 → 해당 서버 → 연결 → Session Manager 에서 : sudo fink-update"
