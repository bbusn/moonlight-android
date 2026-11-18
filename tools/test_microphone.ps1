$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$jdk = 'C:\Program Files\Android\Android Studio\jbr\bin'
$out = Join-Path $root 'build\microphone-tests'
New-Item -ItemType Directory -Force -Path $out | Out-Null
$source = Join-Path $root 'app\src\main\java\com\limelight\binding\audio'
& "$jdk\javac.exe" -encoding UTF-8 -d $out "$source\MicrophoneWire.java" "$source\MicrophonePcm.java" "$PSScriptRoot\tests\MicrophoneChecks.java"
if ($LASTEXITCODE -ne 0) { throw 'Microphone Java compilation failed' }
& "$jdk\java.exe" -cp $out com.limelight.binding.audio.MicrophoneChecks
if ($LASTEXITCODE -ne 0) { throw 'Microphone Java contract failed' }
