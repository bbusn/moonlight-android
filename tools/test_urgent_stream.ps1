$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$out=Join-Path $root 'build\urgent-stream-tests'
New-Item -ItemType Directory -Force -Path $out | Out-Null
$jdk='C:\Program Files\Android\Android Studio\jbr\bin'
& "$jdk\javac.exe" -d $out "$root\app\src\main\java\com\limelight\nvstream\http\StreamSocketFactory.java" "$PSScriptRoot\tests\UrgentStreamChecks.java"
if($LASTEXITCODE){throw 'Urgent stream test compilation failed'}
& "$jdk\java.exe" -cp $out com.limelight.nvstream.http.UrgentStreamChecks
if($LASTEXITCODE){throw 'Urgent stream regression failed'}
