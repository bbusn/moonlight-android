param([string]$Keystore,[int]$Hours=10)
# Signs the release APK as soon as the keystore password is available, for a
# build prepared while nobody is at the keyboard.
#
# Waits (up to -Hours) for the password that tools\store_signing_password.ps1
# keeps once its owner has typed it, then runs tools\build_release.ps1, which
# builds, checks the signature and publishes releases\Moonlight.apk, and deletes
# the stored password whatever the outcome. Start it in the background: it ends
# with the exit code of the build, or 3 if no password came.
$ErrorActionPreference='Continue'
$project=Split-Path -Parent $PSScriptRoot
$workspace=Split-Path -Parent (Split-Path -Parent $project)
if(!$Keystore){$Keystore=Join-Path $workspace '.signing\moonlight-release.p12'}
$stored=[IO.Path]::ChangeExtension($Keystore,'.password.dpapi')
$log=Join-Path $project 'build\release-build.log'
New-Item -ItemType Directory -Path (Split-Path -Parent $log) -Force|Out-Null
$until=(Get-Date).AddHours($Hours)
while(!(Test-Path -LiteralPath $stored)) {
    if((Get-Date) -ge $until){"Aucun mot de passe saisi en $Hours h : APK non signé.";exit 3}
    Start-Sleep -Seconds 5
}
"Mot de passe disponible à $(Get-Date -Format 'HH:mm:ss') : compilation de l'APK signé."
$build=Start-Process powershell.exe -ArgumentList @('-NoProfile','-ExecutionPolicy','Bypass','-File',('"'+$PSScriptRoot+'\build_release.ps1"'),'-Keystore',('"'+$Keystore+'"')) -NoNewWindow -Wait -PassThru -RedirectStandardOutput $log -RedirectStandardError "$log.err"
Get-Content $log -Tail 6
if($build.ExitCode){Get-Content "$log.err" -Tail 15}
& powershell.exe -NoProfile -ExecutionPolicy Bypass -File "$PSScriptRoot\store_signing_password.ps1" -Keystore $Keystore -Forget
"build_release exit=$($build.ExitCode)"
exit $build.ExitCode
