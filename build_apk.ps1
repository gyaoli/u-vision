param(
    [switch]$DebugBuild,
    [switch]$Release,
    [switch]$Clean
)

$buildRelease = -not $DebugBuild
$ErrorActionPreference = 'Stop'

$ProjectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$DevBase = 'D:\AndroidDev'
$JdkHome = "$DevBase\jdk21"
$SdkHome = "$DevBase\sdk"
$GradleHome = "$DevBase\gradle-home"
$GradleBat = "$DevBase\gradle\gradle-9.3.1\bin\gradle.bat"

$env:JAVA_HOME = $JdkHome
$env:ANDROID_HOME = $SdkHome
$env:GRADLE_USER_HOME = $GradleHome
$env:PATH = "$JdkHome\bin;$DevBase\gradle\gradle-9.3.1\bin;$SdkHome\platform-tools;$env:PATH"

if (-not (Test-Path "$JdkHome\bin\java.exe")) {
    throw "未找到 JDK 21: $JdkHome\bin\java.exe"
}
if (-not (Test-Path $GradleBat)) {
    throw "未找到 Gradle 9.3.1: $GradleBat"
}
if (-not (Test-Path $SdkHome)) {
    throw "未找到 Android SDK: $SdkHome"
}

$localPropsPath = Join-Path $ProjectRoot 'local.properties'
$escapedSdk = $SdkHome.Replace('\', '\\').Replace(':', '\:')
"sdk.dir=$escapedSdk" | Set-Content -Path $localPropsPath -Encoding ASCII

$debugKeystore = Join-Path $ProjectRoot 'debug.keystore'
if (-not $buildRelease -and -not (Test-Path $debugKeystore)) {
    Write-Host '未检测到 debug.keystore，正在自动生成调试签名文件...' -ForegroundColor Yellow
    & "$JdkHome\bin\keytool.exe" -genkeypair -v `
        -keystore $debugKeystore `
        -storepass android `
        -alias androiddebugkey `
        -keypass android `
        -keyalg RSA `
        -keysize 2048 `
        -validity 10000 `
        -dname 'CN=Android Debug,O=Android,C=US'
    if ($LASTEXITCODE -ne 0) {
        throw "生成 debug.keystore 失败，退出码: $LASTEXITCODE"
    }
}

if ($buildRelease) {
    if (-not $env:STORE_PASSWORD) { $env:STORE_PASSWORD = 'uvision_release' }
    if (-not $env:KEY_PASSWORD) { $env:KEY_PASSWORD = 'uvision_release' }
    $releaseKeystore = Join-Path $ProjectRoot 'my-upload-key.jks'
    if (-not (Test-Path $releaseKeystore)) {
        Write-Host '未检测到 my-upload-key.jks，正在自动生成本地发布签名文件...' -ForegroundColor Yellow
        & "$JdkHome\bin\keytool.exe" -genkeypair -v `
            -keystore $releaseKeystore `
            -storepass $env:STORE_PASSWORD `
            -alias upload `
            -keypass $env:KEY_PASSWORD `
            -keyalg RSA `
            -keysize 2048 `
            -validity 10000 `
            -dname 'CN=U-Vision,O=Personal,C=CN'
        if ($LASTEXITCODE -ne 0) {
            throw "生成 my-upload-key.jks 失败，退出码: $LASTEXITCODE"
        }
    }
}

$gradleArgs = @()
if ($Clean) {
    $gradleArgs += 'clean'
}
$gradleArgs += if ($buildRelease) { 'assembleRelease' } else { 'assembleDebug' }

Write-Host "开始构建 U视界 APK ($($gradleArgs -join ' '))..." -ForegroundColor Cyan
Push-Location $ProjectRoot
try {
    & $GradleBat @gradleArgs
    $buildExit = $LASTEXITCODE
} finally {
    Pop-Location
}

if ($buildExit -ne 0) {
    throw "Gradle 构建失败，退出码: $buildExit"
}

$apkRelPath = if ($buildRelease) {
    'app\build\outputs\apk\release\app-release.apk'
} else {
    'app\build\outputs\apk\debug\app-debug.apk'
}
$apkPath = Join-Path $ProjectRoot $apkRelPath
if (-not (Test-Path $apkPath)) {
    throw "构建完成但未找到输出 APK: $apkPath"
}

$apkFile = Get-Item $apkPath
$sizeMb = [Math]::Round($apkFile.Length / 1MB, 2)
Write-Host ''
Write-Host 'APK 构建成功!' -ForegroundColor Green
Write-Host "文件路径: $($apkFile.FullName)"
Write-Host "文件大小: $sizeMb MB"
