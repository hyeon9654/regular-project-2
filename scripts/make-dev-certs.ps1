# 로컬 개발용 mTLS 인증서 만들기 (서버1 <-> 서버2)
#
# 만드는 것 (기본 위치 C:\fink-certs):
#   ca.crt / ca.key           개발용 CA (fink-ca). ca.key 는 공유하지 않는다.
#   server2.crt / server2.key 서버2 신분증 (CN=internal-server, SAN=localhost, 127.0.0.1)
#   server1.crt / server1.key 서버1 신분증 (CN=external-server, 서버2 SecurityConfig 명단과 같아야 함)
#
# 실행 (저장소 맨 위 폴더에서):
#   powershell -ExecutionPolicy Bypass -File scripts\make-dev-certs.ps1
#   다른 폴더에 만들기:   ... -File scripts\make-dev-certs.ps1 -CertDir D:\my-certs
#   이미 있는 것 덮어쓰기: ... -File scripts\make-dev-certs.ps1 -Force
#
# 주의: 경로에 한글이 들어가지 않게 한다 (application.properties 가 한글 경로를 못 읽을 수 있음).
#       로컬 개발용이다. 배포(EC2)용 인증서는 따로 만든다.

param(
    [string]$CertDir = "C:\fink-certs",
    [int]$Days = 365,
    [switch]$Force
)

$ErrorActionPreference = "Stop"

# openssl 찾기: PATH 에 없으면 Git for Windows 에 들어 있는 것을 쓴다
$openssl = (Get-Command openssl -ErrorAction SilentlyContinue).Source
if (-not $openssl) {
    foreach ($p in @("C:\Program Files\Git\mingw64\bin\openssl.exe", "C:\Program Files\Git\usr\bin\openssl.exe")) {
        if (Test-Path $p) { $openssl = $p; break }
    }
}
if (-not $openssl) {
    Write-Host "openssl 을 찾을 수 없습니다. Git for Windows 를 설치하거나 openssl 을 PATH 에 추가하세요." -ForegroundColor Red
    exit 1
}

# 경로에 ASCII 가 아닌 글자(한글 등)가 있으면 멈춘다
if ($CertDir -match '[^\x00-\x7F]') {
    Write-Host "인증서 폴더 경로에 한글 등이 있습니다: $CertDir" -ForegroundColor Red
    Write-Host "영어로만 된 경로를 -CertDir 로 지정하세요 (예: C:\fink-certs)." -ForegroundColor Red
    exit 1
}

# 이미 만든 인증서가 있으면 덮어쓰지 않는다 (-Force 일 때만 덮어씀)
if ((Test-Path (Join-Path $CertDir "ca.key")) -and -not $Force) {
    Write-Host "$CertDir 에 이미 인증서가 있습니다. 새로 만들려면 -Force 를 붙이세요." -ForegroundColor Yellow
    Write-Host "(새로 만들면 CA 가 바뀌므로 서버1·서버2 인증서를 함께 다시 쓰게 됩니다.)" -ForegroundColor Yellow
    exit 0
}

New-Item -ItemType Directory -Force -Path $CertDir | Out-Null

# openssl 을 실행하고, 실패하면 멈춘다
function Invoke-OpenSsl {
    param([string[]]$OpenSslArgs, [string]$Step)
    & $openssl @OpenSslArgs
    if ($LASTEXITCODE -ne 0) {
        Write-Host "실패: $Step (openssl exit $LASTEXITCODE)" -ForegroundColor Red
        exit 1
    }
}

Push-Location $CertDir
try {
    Write-Host "[1/4] CA 만들기 (fink-ca)"
    Invoke-OpenSsl -Step "CA" -OpenSslArgs @(
        "req", "-x509", "-newkey", "rsa:2048", "-nodes",
        "-keyout", "ca.key", "-out", "ca.crt", "-days", "$Days", "-subj", "/CN=fink-ca")

    Write-Host "[2/4] 서버2 인증서 (CN=internal-server, localhost)"
    Set-Content -Path "san.ext" -Value "subjectAltName=DNS:localhost,IP:127.0.0.1" -Encoding ascii
    Invoke-OpenSsl -Step "서버2 신청서" -OpenSslArgs @(
        "req", "-newkey", "rsa:2048", "-nodes",
        "-keyout", "server2.key", "-out", "server2.csr", "-subj", "/CN=internal-server")
    Invoke-OpenSsl -Step "서버2 발급" -OpenSslArgs @(
        "x509", "-req", "-in", "server2.csr", "-CA", "ca.crt", "-CAkey", "ca.key", "-CAcreateserial",
        "-out", "server2.crt", "-days", "$Days", "-extfile", "san.ext")

    Write-Host "[3/4] 서버1 인증서 (CN=external-server)"
    Invoke-OpenSsl -Step "서버1 신청서" -OpenSslArgs @(
        "req", "-newkey", "rsa:2048", "-nodes",
        "-keyout", "server1.key", "-out", "server1.csr", "-subj", "/CN=external-server")
    Invoke-OpenSsl -Step "서버1 발급" -OpenSslArgs @(
        "x509", "-req", "-in", "server1.csr", "-CA", "ca.crt", "-CAkey", "ca.key", "-CAcreateserial",
        "-out", "server1.crt", "-days", "$Days")

    Write-Host "[4/4] 확인 (두 줄 모두 OK 여야 함)"
    Invoke-OpenSsl -Step "확인" -OpenSslArgs @("verify", "-CAfile", "ca.crt", "server1.crt", "server2.crt")

    # 발급에만 쓴 파일 정리
    Remove-Item -ErrorAction SilentlyContinue "server1.csr", "server2.csr", "ca.srl", "san.ext"
}
finally {
    Pop-Location
}

$dir = $CertDir -replace '\\', '/'
Write-Host ""
Write-Host "완료: $CertDir" -ForegroundColor Green
Write-Host ""
Write-Host "internal-server application.properties:"
Write-Host "  spring.ssl.bundle.pem.server2.keystore.certificate=file:$dir/server2.crt"
Write-Host "  spring.ssl.bundle.pem.server2.keystore.private-key=file:$dir/server2.key"
Write-Host "  spring.ssl.bundle.pem.server2.truststore.certificate=file:$dir/ca.crt"
Write-Host ""
Write-Host "external-server application.properties:"
Write-Host "  spring.ssl.bundle.pem.internal.keystore.certificate=file:$dir/server1.crt"
Write-Host "  spring.ssl.bundle.pem.internal.keystore.private-key=file:$dir/server1.key"
Write-Host "  spring.ssl.bundle.pem.internal.truststore.certificate=file:$dir/ca.crt"
