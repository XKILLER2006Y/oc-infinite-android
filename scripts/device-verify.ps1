#Requires -Version 7
<#
.SYNOPSIS
Runs the instrumented suite on a physical phone using the APKs GitHub Actions built.

.DESCRIPTION
Nothing here compiles. The script pulls the `oc-infinite-mobile-debug` artifact for
a workflow run, installs the app and test APKs on the attached device, applies the
appops the suite needs, runs AndroidJUnitRunner, and writes the raw output to
docs/device-runs so a result can be cited instead of remembered.

.PARAMETER RunId
The android.yml run to pull from. Defaults to the newest successful android run.

.PARAMETER Serial
adb serial. Defaults to the only attached device.

.PARAMETER Adb
adb executable. Defaults to `adb` on PATH, then the usual SDK locations.

.EXAMPLE
pwsh scripts/device-verify.ps1
pwsh scripts/device-verify.ps1 -RunId 48955525138 -Serial a9090b55
#>
param(
    [string]$RunId,
    [string]$Serial,
    [string]$Adb
)

$ErrorActionPreference = 'Stop'
$repo = 'XKILLER2006Y/oc-infinite-android'
$root = Split-Path -Parent $PSScriptRoot
$package = 'ai.ocinfinity.mobile'
$testPackage = "$package.test"
$runner = 'androidx.test.runner.AndroidJUnitRunner'

function Resolve-Adb {
    param([string]$Hint)
    if ($Hint) { return $Hint }
    $onPath = Get-Command adb -ErrorAction SilentlyContinue
    if ($onPath) { return $onPath.Source }
    $candidates = @(
        "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe",
        "$env:USERPROFILE\Downloads\platform-tools-latest-windows\platform-tools\adb.exe"
    )
    foreach ($candidate in $candidates) {
        if (Test-Path $candidate) { return $candidate }
    }
    throw 'adb not found. Pass -Adb <path>.'
}

function Invoke-Adb {
    param([string[]]$Arguments)
    $output = & $script:adb @Arguments 2>&1
    if ($LASTEXITCODE -ne 0) {
        throw "adb $($Arguments -join ' ') failed:`n$output"
    }
    return $output
}

$script:adb = Resolve-Adb -Hint $Adb

if (-not $Serial) {
    $devices = (& $script:adb devices) | Select-Object -Skip 1 | Where-Object { $_ -match '\sdevice$' }
    if ($devices.Count -ne 1) {
        throw "Expected one attached device, found $($devices.Count). Pass -Serial."
    }
    $Serial = ($devices[0] -split '\s+')[0]
}
$device = @('-s', $Serial)
Write-Host "device: $Serial"

if (-not $RunId) {
    $RunId = gh run list --repo $repo --workflow android.yml --status success --limit 1 --json databaseId --jq '.[0].databaseId'
    if (-not $RunId) { throw 'No successful android.yml run found. Pass -RunId.' }
}
Write-Host "run:    $RunId"

$work = Join-Path ([System.IO.Path]::GetTempPath()) "oc-device-$RunId"
if (Test-Path $work) { Remove-Item $work -Recurse -Force }
New-Item -ItemType Directory -Path $work | Out-Null

gh run download $RunId --repo $repo --name oc-infinite-mobile-debug --dir $work
$appApk = Get-ChildItem $work -Recurse -Filter 'app-arm64-v8a-debug.apk' | Select-Object -First 1
if (-not $appApk) { $appApk = Get-ChildItem $work -Recurse -Filter 'app-debug.apk' | Select-Object -First 1 }
$testApk = Get-ChildItem $work -Recurse -Filter '*androidTest*.apk' | Select-Object -First 1
if (-not $appApk) { throw 'Debug APK missing from the artifact.' }
if (-not $testApk) { throw 'androidTest APK missing from the artifact. Run assembleDebugAndroidTest in CI.' }

Write-Host "app:    $($appApk.Name) ($($appApk.Length) bytes)"
Write-Host "tests:  $($testApk.Name) ($($testApk.Length) bytes)"

# Evidence has to identify the bytes and the phone, not only the names.
$appSha = (Get-FileHash $appApk.FullName -Algorithm SHA256).Hash.ToLower()
$testSha = (Get-FileHash $testApk.FullName -Algorithm SHA256).Hash.ToLower()
$commit = try { (git -C $root rev-parse HEAD 2>$null | Out-String).Trim() } catch { '' }
if (-not $commit) { $commit = 'unknown' }
$fingerprint = try { (& $script:adb @device shell getprop ro.build.fingerprint 2>&1 | Out-String).Trim() } catch { '' }
if (-not $fingerprint) { $fingerprint = 'unknown' }

$appInstall = & $script:adb @device install -r -t $appApk.FullName 2>&1 | Out-String
if ($LASTEXITCODE -ne 0 -and $appInstall -match 'UPDATE_INCOMPATIBLE') {
    Write-Host 'release and debug signatures differ; uninstalling the existing package'
    & $script:adb @device uninstall $package 2>&1 | Out-Null
    $appInstall = & $script:adb @device install -r -t $appApk.FullName 2>&1 | Out-String
}
if ($LASTEXITCODE -ne 0) { throw "app install failed:`n$appInstall" }
Write-Host "app installed: $($appInstall.Trim())"

$testInstall = & $script:adb @device install -r -t $testApk.FullName 2>&1 | Out-String
if ($LASTEXITCODE -ne 0 -and $testInstall -match 'UPDATE_INCOMPATIBLE') {
    # The instrumentation APK is debug-signed by whichever machine built it, so
    # an emulator carrying an older one can refuse the upgrade.
    & $script:adb @device uninstall $testPackage 2>&1 | Out-Null
    $testInstall = & $script:adb @device install -r -t $testApk.FullName 2>&1 | Out-String
}
if ($LASTEXITCODE -ne 0) { throw "test install failed:`n$testInstall" }
Write-Host "tests installed: $($testInstall.Trim())"

# The suite asserts on notifications and shared-storage folders; both need grants
# that a fresh install does not have.
Invoke-Adb ($device + @('shell', 'pm', 'grant', $package, 'android.permission.POST_NOTIFICATIONS')) | Out-Null
Invoke-Adb ($device + @('shell', 'appops', 'set', $package, 'MANAGE_EXTERNAL_STORAGE', 'allow')) | Out-Null
Invoke-Adb ($device + @('shell', 'dumpsys', 'deviceidle', 'whitelist', "+$package")) | Out-Null

Write-Host 'running the suite...'
$started = Get-Date
$log = & $script:adb @device shell am instrument -w $testPackage/$runner 2>&1 | Out-String
$elapsed = (Get-Date) - $started
Write-Host $log

$evidenceDir = Join-Path $root 'docs/device-runs'
New-Item -ItemType Directory -Path $evidenceDir -Force | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$evidence = Join-Path $evidenceDir "$stamp-physical.md"
@(
    "# Physical device run — $stamp"
    ''
    "- serial: ``$Serial``"
    "- android workflow run: [$RunId](https://github.com/$repo/actions/runs/$RunId)"
    "- commit: ``$commit``"
    "- app APK: ``$($appApk.Name)`` $($appApk.Length) bytes, sha256 ``$appSha``"
    "- test APK: ``$($testApk.Name)`` $($testApk.Length) bytes, sha256 ``$testSha``"
    "- device fingerprint: ``$fingerprint``"
    "- elapsed: $([int]$elapsed.TotalSeconds)s"
    ''
    '```'
    $log.Trim()
    '```'
) | Set-Content -Path $evidence -Encoding utf8
Write-Host "evidence: $evidence"

if ($log -match 'FAILURES!!!' -or $log -notmatch 'OK \(\d+ tests?\)') {
    throw 'Instrumented suite did not pass. Read the evidence file above.'
}
Write-Host 'suite passed'
