param([string]$Keystore,[switch]$Forget)
# Lets a later release build sign without anyone at the keyboard.
#
# Asks for the keystore password, checks it against the keystore, and keeps it
# beside the keystore protected by Windows for this user account on this PC
# (DPAPI): the file is useless to another account or another machine, and the
# password is never displayed or written in clear. tools\build_release.ps1 reads
# it from there. -Forget deletes it.
$ErrorActionPreference='Stop'
$project=Split-Path -Parent $PSScriptRoot
$workspace=Split-Path -Parent (Split-Path -Parent $project)
if(!$Keystore){$Keystore=Join-Path $workspace '.signing\moonlight-release.p12'}
$stored=[IO.Path]::ChangeExtension($Keystore,'.password.dpapi')
if($Forget) {
    Remove-Item -LiteralPath $stored -Force -ErrorAction SilentlyContinue
    'Mot de passe enregistre supprime.'
    exit 0
}
if(!(Test-Path -LiteralPath $Keystore)){throw "Keystore introuvable : $Keystore"}
$keytool='C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe'
if(!(Test-Path -LiteralPath $keytool)){throw 'keytool introuvable (JDK Android Studio)'}

for($attempt=1;$attempt -le 3;$attempt++) {
    $secure=Read-Host 'Mot de passe du keystore de signature' -AsSecureString
    $pointer=[Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
    try {
        $env:MOONLIGHT_SIGNING_PASSWORD=[Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
        # keytool reads the password from the environment of its own process only.
        $check=Start-Process $keytool -ArgumentList @('-list','-keystore',('"'+$Keystore+'"'),'-storetype','PKCS12','-alias','moonlight','-storepass:env','MOONLIGHT_SIGNING_PASSWORD') -NoNewWindow -Wait -PassThru -RedirectStandardOutput ([IO.Path]::GetTempFileName()) -RedirectStandardError ([IO.Path]::GetTempFileName())
    } finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer)
        Remove-Item Env:MOONLIGHT_SIGNING_PASSWORD -ErrorAction SilentlyContinue
    }
    if($check.ExitCode -eq 0) {
        ConvertFrom-SecureString $secure|Set-Content -LiteralPath $stored -Encoding ASCII
        "Mot de passe verifie et enregistre pour ce compte Windows : $stored"
        'La signature de l''APK se fera sans vous. Pour le supprimer : tools\store_signing_password.ps1 -Forget'
        exit 0
    }
    'Ce mot de passe n''ouvre pas le keystore.'
}
'Trois essais sans succes : rien n''a ete enregistre.'
exit 1
