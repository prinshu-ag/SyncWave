$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
New-Item -ItemType Directory -Force build/check | Out-Null
$src='app/src/main/java/com/syncwave/app'
javac --release 17 -encoding UTF-8 -d build/check "$src/Sync.java" "$src/Wire.java" "$src/Pcm.java" tests/CoreTest.java tests/Clicks.java
if ($LASTEXITCODE) { throw 'Test compilation failed' }
java -ea -cp build/check Clicks 30
if ($LASTEXITCODE) { throw 'PCM test failure' }
java -ea -cp build/check CoreTest @args
if ($LASTEXITCODE) { throw 'Test failure' }
