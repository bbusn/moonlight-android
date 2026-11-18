param([string]$Keystore,[switch]$PublishOnly)
# Builds the signed release APK and puts it in releases\Moonlight.apk, keeping the
# one it replaces as releases\Moonlight-previous.apk.
#
# -PublishOnly skips the build and the password: it checks and publishes the
# release APK a previous run already built and signed.
#
# The keystore password is asked for here, or read from the copy that
# tools\store_signing_password.ps1 keeps protected by Windows for this account,
# and handed to Gradle through this process's environment only. The new APK must carry
# the same signature as the one it replaces, or Android would refuse to install
# it over the existing app and the pairing with the PC would be lost.
$ErrorActionPreference='Stop'
$project=Split-Path -Parent $PSScriptRoot
$workspace=Split-Path -Parent (Split-Path -Parent $project)
if(!$Keystore){$Keystore=Join-Path $workspace '.signing\moonlight-release.p12'}
if(!(Test-Path -LiteralPath $Keystore)){throw "Keystore introuvable : $Keystore"}

$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
$env:ANDROID_HOME="$env:LOCALAPPDATA\Android\Sdk"
$env:ANDROID_SDK_ROOT=$env:ANDROID_HOME
# Unix tools on the PATH make ndk-build take Windows for another system.
$env:PATH="$env:JAVA_HOME\bin;C:\Windows\System32;C:\Windows;C:\Windows\System32\WindowsPowerShell\v1.0;C:\Program Files\Git\cmd"
$signer=Get-ChildItem "$env:ANDROID_HOME\build-tools" -Directory|Sort-Object Name|Select-Object -Last 1|ForEach-Object{Join-Path $_.FullName 'apksigner.bat'}
if(!$signer -or !(Test-Path $signer)){throw 'apksigner introuvable dans le SDK Android'}

function Get-SignerDigest([string]$path) {
    # apksigner's Java prints a warning on stderr. Under 'Stop', Windows PowerShell
    # turns the first stderr line of a program into a terminating error, even
    # when it is redirected: let it pass for this call only.
    $ErrorActionPreference='Continue'
    $line=& $signer verify --print-certs $path 2>$null|Select-String 'Signer #1 certificate SHA-256 digest'|Select-Object -First 1
    if($line){return ($line.Line -replace '.*:\s*','').Trim()}
    return $null
}

if(!$PublishOnly) {
    $typed=$false
    if(!$env:MOONLIGHT_SIGNING_PASSWORD) {
        # A password kept by tools\store_signing_password.ps1 (protected by Windows
        # for this account) lets the build run unattended; otherwise it is asked for.
        $stored=[IO.Path]::ChangeExtension($Keystore,'.password.dpapi')
        if(Test-Path -LiteralPath $stored) {
            $secure=ConvertTo-SecureString (Get-Content -LiteralPath $stored -Raw).Trim()
        } else {
            $secure=Read-Host 'Mot de passe du keystore de signature' -AsSecureString
        }
        $pointer=[Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
        try{$env:MOONLIGHT_SIGNING_PASSWORD=[Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)}
        finally{[Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer)}
        $typed=$true
    }
    $env:MOONLIGHT_KEYSTORE=$Keystore
    try {
        & "$project\gradlew.bat" -p $project --offline ':app:assembleNonRootRelease'
        if($LASTEXITCODE){throw "La compilation a échoué (code $LASTEXITCODE). Un mot de passe erroné se reconnaît à « keystore password was incorrect »."}
    } finally {
        if($typed){Remove-Item Env:MOONLIGHT_SIGNING_PASSWORD -ErrorAction SilentlyContinue}
    }
}

$apk=Join-Path $project 'app\build\outputs\apk\nonRoot\release\app-nonRoot-release.apk'
if(!(Test-Path -LiteralPath $apk)){throw "Aucun APK compilé : $apk"}
$digest=Get-SignerDigest $apk
if(!$digest){throw "L'APK produit n'est pas signé : $apk"}
$releases=Join-Path $workspace 'releases'
$current=Join-Path $releases 'Moonlight.apk'
if(Test-Path -LiteralPath $current) {
    $installed=Get-SignerDigest $current
    if($installed -and $installed -ne $digest){throw "Signature différente de celle de l'APK actuel : il ne pourrait pas le remplacer sur la tablette."}
    Copy-Item -LiteralPath $current -Destination (Join-Path $releases 'Moonlight-previous.apk') -Force
}
Copy-Item -LiteralPath $apk -Destination $current -Force
"APK signé : $current ($([Math]::Round((Get-Item $current).Length/1MB,1)) Mo), même signature que le précédent."
