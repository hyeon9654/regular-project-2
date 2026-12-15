# 직원 PC 인증서 만들기 (로컬 개발용)
#
# 만드는 것:
#   C:\fink-pc-certs\ca.crt / ca.key    직원 PC용 CA (fink-pc-ca). 서버끼리 쓰는 fink-ca 와 다르다. ca.key 는 공유하지 않는다.
#   C:\fink-pc-certs\<PC 이름>.crt      이 PC의 인증서 (CN = PC 이름)
#   Windows 인증서 저장소(내 인증서)     위 인증서와 개인키. 개인키는 이 PC의 TPM(보안 칩) 안에서 만든다.
#
# 실행 (저장소 맨 위 폴더에서):
#   powershell -ExecutionPolicy Bypass -File scripts\make-pc-cert.ps1
#   PC 이름 바꾸기:       ... -File scripts\make-pc-cert.ps1 -PcName BANK-PC-002
#   같은 이름 다시 만들기: ... -File scripts\make-pc-cert.ps1 -Force   (해시가 바뀌므로 PC 등록도 다시 해야 함)
#
# 주의: TPM 2.0 이 없는 PC에서는 멈춘다 (파일 방식으로 몰래 바꾸지 않는다). TPM 을 초기화하면 다시 만들고 다시 등록해야 한다.
#       CA 를 Windows 의 "신뢰할 수 있는 루트"에는 넣지 않는다. 인증서 확인은 Nginx 가 ca.crt 로 한다.

param(
    [string]$PcName = "BANK-PC-001",
    [string]$CertDir = "C:\fink-pc-certs",
    [int]$Days = 365,
    [switch]$Force
)

$ErrorActionPreference = "Stop"

# PC 이름은 영어 대문자·숫자·하이픈만, 30자까지 (DB1 workstation.device_name 길이)
if ($PcName -cnotmatch '^[A-Z0-9-]{1,30}$') {
    Write-Host "PC 이름은 영어 대문자, 숫자, 하이픈으로 30자까지입니다: $PcName" -ForegroundColor Red
    exit 1
}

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

# 같은 이름의 PC 인증서가 이미 있으면 멈춘다 (-Force 일 때만 새로 만듦)
$old = @(Get-ChildItem Cert:\CurrentUser\My |
    Where-Object { $_.Subject -eq "CN=$PcName" -and $_.Issuer -eq "CN=fink-pc-ca" })
if ($old.Count -gt 0 -and -not $Force) {
    Write-Host "$PcName 인증서가 이미 있습니다. 새로 만들려면 -Force 를 붙이세요." -ForegroundColor Yellow
    exit 0
}

# 프로그램을 실행하고, 실패하면 멈춘다
function Invoke-Tool {
    param([string]$Step, [string]$Exe, [string[]]$ToolArgs)
    & $Exe @ToolArgs
    if ($LASTEXITCODE -ne 0) {
        Write-Host "실패: $Step (exit $LASTEXITCODE)" -ForegroundColor Red
        exit 1
    }
}

New-Item -ItemType Directory -Force -Path $CertDir | Out-Null
Push-Location $CertDir
try {
    # CA 는 처음 한 번만 만든다 (다시 만들면 이미 발급한 PC 인증서를 모두 못 쓰게 됨)
    if (Test-Path "ca.key") {
        Write-Host "[1/4] 있는 CA 쓰기 (fink-pc-ca)"
    } else {
        Write-Host "[1/4] CA 만들기 (fink-pc-ca)"
        Invoke-Tool "CA" $openssl @(
            "req", "-x509", "-newkey", "rsa:2048", "-nodes",
            "-keyout", "ca.key", "-out", "ca.crt", "-days", "$Days", "-subj", "/CN=fink-pc-ca")
    }

    Write-Host "[2/4] 이 PC에서 개인키와 신청서 만들기 (CN=$PcName, TPM 안에서)"
    Set-Content -Path "pc.inf" -Encoding ascii -Value @"
[Version]
Signature="`$Windows NT`$"
[NewRequest]
Subject="CN=$PcName"
ProviderName="Microsoft Platform Crypto Provider"
KeyAlgorithm=RSA
KeyLength=2048
HashAlgorithm=sha256
Exportable=FALSE
MachineKeySet=FALSE
KeyUsage=0x80
RequestType=PKCS10
"@
    Remove-Item -ErrorAction SilentlyContinue "pc.csr"
    Invoke-Tool "신청서" "certreq.exe" @("-new", "-q", "-user", "pc.inf", "pc.csr")

    Write-Host "[3/4] CA 로 인증서 발급하기"
    Set-Content -Path "pc.ext" -Encoding ascii -Value @(
        "basicConstraints=critical,CA:FALSE",
        "keyUsage=critical,digitalSignature",
        "extendedKeyUsage=clientAuth")
    Invoke-Tool "발급" $openssl @(
        "x509", "-req", "-in", "pc.csr", "-CA", "ca.crt", "-CAkey", "ca.key", "-CAcreateserial",
        "-out", "$PcName.crt", "-days", "$Days", "-sha256", "-extfile", "pc.ext")
    Invoke-Tool "확인" $openssl @("verify", "-CAfile", "ca.crt", "$PcName.crt")

    Write-Host "[4/4] Windows 인증서 저장소에 넣고 개인키와 잇기"
    $cert = Import-Certificate -FilePath (Join-Path $CertDir "$PcName.crt") -CertStoreLocation Cert:\CurrentUser\My
    Invoke-Tool "개인키 잇기" "certutil.exe" @("-user", "-repairstore", "My", $cert.Thumbprint)

    $saved = Get-Item "Cert:\CurrentUser\My\$($cert.Thumbprint)"
    if (-not $saved.HasPrivateKey) {
        Write-Host "실패: 인증서에 개인키가 이어지지 않았습니다." -ForegroundColor Red
        exit 1
    }

    # 개인키가 정말 TPM 에 있는지 확인한다
    $rsa = [System.Security.Cryptography.X509Certificates.RSACertificateExtensions]::GetRSAPrivateKey($saved)
    if ($rsa.Key.Provider.Provider -ne "Microsoft Platform Crypto Provider") {
        Write-Host "실패: 개인키가 TPM 에 있지 않습니다 ($($rsa.Key.Provider.Provider))." -ForegroundColor Red
        exit 1
    }
    Write-Host "개인키 보관: $($rsa.Key.Provider.Provider) (내보내기: $($rsa.Key.ExportPolicy))"

    # 새 인증서가 잘 들어간 뒤에만, 이번 신청서 자리와 같은 이름의 옛 인증서를 지운다
    $publicKey = $saved.GetPublicKeyString()
    Get-ChildItem Cert:\CurrentUser\REQUEST |
        Where-Object { $_.GetPublicKeyString() -eq $publicKey } | Remove-Item
    foreach ($o in $old) {
        Remove-Item -Path "Cert:\CurrentUser\My\$($o.Thumbprint)" -DeleteKey
    }
}
finally {
    # 발급에만 쓴 파일 정리
    Remove-Item -ErrorAction SilentlyContinue "pc.inf", "pc.csr", "pc.ext"
    Pop-Location
}

# 서버1이 DB1 workstation.device_key_hash 에 저장하는 값과 같은 해시 (인증서 DER 의 SHA-256)
$sha = [System.Security.Cryptography.SHA256]::Create()
$hash = -join ($sha.ComputeHash($saved.RawData) | ForEach-Object { $_.ToString("x2") })

Write-Host ""
Write-Host "완료: $PcName" -ForegroundColor Green
Write-Host "  인증서 파일: $(Join-Path $CertDir "$PcName.crt")"
Write-Host "  해시: $hash"
