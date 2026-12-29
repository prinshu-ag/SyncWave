param(
    [string]$Sdk = $(if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }),
    [switch]$SaveUserEnvironment
)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$Sdk = [IO.Path]::GetFullPath($Sdk)
$bin = Join-Path $Sdk 'cmdline-tools\latest\bin'
$platform = Join-Path $Sdk 'platform-tools'
$manager = Join-Path $bin 'sdkmanager.bat'
$jbr = "$env:ProgramFiles\Android\Android Studio\jbr"
if (Test-Path "$jbr\bin\javac.exe") { $env:JAVA_HOME = $jbr }
$env:ANDROID_HOME = $Sdk
$env:PATH = "$platform;$bin;$env:PATH"
if (!(Test-Path $manager)) {
    throw "Missing $manager. In Android Studio > SDK Manager > SDK Tools install Android SDK Command-line Tools (latest)."
}
$packages = [ordered]@{
    'platform-tools' = "$platform\adb.exe"
    'platforms/android-35' = "$Sdk\platforms\android-35\android.jar"
    'build-tools/35.0.0' = "$Sdk\build-tools\35.0.0\aapt2.exe"
}
$missing = @($packages.Keys | Where-Object { !(Test-Path -LiteralPath $packages[$_]) })
if ($missing.Count) {
    # sdkmanager presents any required license questions directly to the user.
    & $manager "--sdk_root=$Sdk" @missing
    if ($LASTEXITCODE) { throw 'SDK installation failed' }
}
foreach ($file in $packages.Values) {
    if (!(Test-Path -LiteralPath $file)) { throw "Missing SDK component: $file" }
}
& "$platform\adb.exe" version
if ($LASTEXITCODE) { throw 'SDK adb failed' }
if ($SaveUserEnvironment) {
    $oldPath = [Environment]::GetEnvironmentVariable('Path','User')
    $keep = @($oldPath -split ';' | Where-Object { $_ -and $_ -ne $platform -and $_ -ne $bin })
    [Environment]::SetEnvironmentVariable('ANDROID_HOME',$Sdk,'User')
    [Environment]::SetEnvironmentVariable('Path',((@($platform,$bin)+$keep) -join ';'),'User')
}
& .\gradlew.bat :app:assembleDebug --stacktrace
if ($LASTEXITCODE) { throw 'Debug build failed' }
Get-Item 'app\build\outputs\apk\debug\app-debug.apk' | Select-Object FullName,Length
& .\gradlew.bat :app:testDebugUnitTest --stacktrace
if ($LASTEXITCODE) { throw 'Android unit test task failed' }
