param([string[]]$Tasks = @('test', 'bootJar'), [switch]$Offline)
$ErrorActionPreference = 'Stop'
$extensionRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$projectPath = Join-Path $extensionRoot 'credit-api'
$env:GRADLE_USER_HOME = Join-Path $extensionRoot '.cache\gradle'
$javaHomeBefore = $env:JAVA_HOME
$creditJavaHome = $env:CREDIT_JAVA_HOME
if (-not $creditJavaHome) {
    $creditJavaHome = Get-ChildItem 'C:\Program Files\Eclipse Adoptium' -Directory -Filter 'jdk-17*' |
        Sort-Object Name -Descending | Select-Object -First 1 -ExpandProperty FullName
}
if (-not $creditJavaHome -or -not (Test-Path -LiteralPath (Join-Path $creditJavaHome 'bin\java.exe'))) {
    throw 'An installed Java 17 JDK is required. Set CREDIT_JAVA_HOME; no JDK will be installed automatically.'
}
$arguments = @('--gradle-user-home', $env:GRADLE_USER_HOME, '--project-dir', $projectPath, '--no-daemon')
if ($Offline) { $arguments += '--offline' }
try {
    $env:JAVA_HOME = $creditJavaHome
    & (Join-Path $projectPath 'gradlew.bat') @arguments @Tasks
    if ($LASTEXITCODE -ne 0) { throw 'Credit API build failed. Review the local build report.' }
} finally {
    $env:JAVA_HOME = $javaHomeBefore
}
