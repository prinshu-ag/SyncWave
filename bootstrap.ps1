$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
# Pinned from https://gradle.org/release-checksums/ (Gradle 8.14.3).
$expected = '7d3a4ac4de1c32b59bc6a4eb8ecb8e612ccd0cf1ae1e99f66902da64df296172'
$jar = 'gradle\wrapper\gradle-wrapper.jar'
$candidate = $jar
if (!(Test-Path -LiteralPath $jar -PathType Leaf)) {
    New-Item -ItemType Directory -Force .tools | Out-Null
    $candidate = '.tools\gradle-wrapper.jar.part'
    $url = 'https://raw.githubusercontent.com/gradle/gradle/v8.14.3/gradle/wrapper/gradle-wrapper.jar'
    Invoke-WebRequest -UseBasicParsing $url -OutFile $candidate -TimeoutSec 60
}
if ((Get-FileHash -Algorithm SHA256 -LiteralPath $candidate).Hash -ne $expected) {
    throw 'Gradle 8.14.3 wrapper JAR checksum mismatch. Refusing to execute.'
}
if ($candidate -ne $jar) { Move-Item -LiteralPath $candidate -Destination $jar }
