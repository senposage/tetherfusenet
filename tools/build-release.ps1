[CmdletBinding()]
param(
  [string]$Keystore,
  [string]$KeyAlias = 'wire-guard-tether',
  [string]$OutputDirectory
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$repoRoot = Split-Path -Parent $PSScriptRoot
if (!$OutputDirectory) { $OutputDirectory = Join-Path $repoRoot 'build/release' }
if (!$Keystore) { $Keystore = $env:WGT_RELEASE_KEYSTORE }
$originalPassword = $env:WGT_RELEASE_STORE_PASSWORD
$encodedPassword = $null
if (!$Keystore -and $IsWindows) {
  $signingHome = Join-Path $env:LOCALAPPDATA 'WireGuardTether/signing'
  $Keystore = Join-Path $signingHome 'release.p12'
  $encodedPassword = Join-Path $signingHome 'release-password.dpapi'
}
if (!$Keystore -or !(Test-Path -LiteralPath $Keystore -PathType Leaf)) {
  throw 'Provide the release PKCS#12 file with -Keystore or WGT_RELEASE_KEYSTORE.'
}
if (!$originalPassword -and (!$encodedPassword -or !(Test-Path -LiteralPath $encodedPassword -PathType Leaf))) {
  throw 'Supply WGT_RELEASE_STORE_PASSWORD through a secret store or use the local protected signing password.'
}

$sdk = $env:ANDROID_HOME
if (!$sdk) { $sdk = $env:ANDROID_SDK_ROOT }
if (!$sdk -and $IsWindows) { $sdk = Join-Path $env:LOCALAPPDATA 'Android/Sdk' }
$buildTools = Get-ChildItem -LiteralPath (Join-Path $sdk 'build-tools') -Directory |
    Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' -and [version]$_.Name -ge [version]'35.0.0' } |
    Sort-Object { [version]$_.Name } -Descending |
    Select-Object -First 1
if (!$buildTools) { throw 'Android SDK Build Tools 35.0.0 or later are required.' }
$apksigner = Join-Path $buildTools.FullName $(if ($IsWindows) { 'apksigner.bat' } else { 'apksigner' })
$zipalign = Join-Path $buildTools.FullName $(if ($IsWindows) { 'zipalign.exe' } else { 'zipalign' })
$aapt = Join-Path $buildTools.FullName $(if ($IsWindows) { 'aapt.exe' } else { 'aapt' })
$gradlew = Join-Path $repoRoot $(if ($IsWindows) { 'gradlew.bat' } else { 'gradlew' })
$keystorePath = (Resolve-Path -LiteralPath $Keystore).Path

$targets = @(
  @{
    Id = 'io.github.senposage.wireguardtether'
    BuildPath = 'app/build/outputs/apk/fdroid/release'
    Apk = 'wire-guard-tether-phone.apk'
  },
  @{
    Id = 'io.github.senposage.wireguardtether.companion'
    BuildPath = 'companion/build/outputs/apk/release'
    Apk = 'wire-guard-tether-companion.apk'
  }
)

# Gradle produces unsigned release builds. Signing credentials never enter the Gradle process.
Remove-Item Env:WGT_RELEASE_STORE_PASSWORD -ErrorAction SilentlyContinue
Push-Location -LiteralPath $repoRoot
try {
  & $gradlew :app:assembleFdroidRelease :companion:assembleRelease --console=plain
  if ($LASTEXITCODE -ne 0) { throw "Gradle build failed with exit code $LASTEXITCODE." }

  New-Item -ItemType Directory -Path $OutputDirectory -Force | Out-Null
  $output = (Resolve-Path -LiteralPath $OutputDirectory).Path
  $stage = Join-Path $output ('.staging-' + [Guid]::NewGuid().ToString('N'))
  New-Item -ItemType Directory -Path $stage | Out-Null
  try {
    if ($originalPassword) {
      $env:WGT_APKSIGNER_PASSWORD = $originalPassword
    } else {
      $secret = (Get-Content -LiteralPath $encodedPassword -Raw).Trim() | ConvertTo-SecureString
      $secretPtr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secret)
      try {
        $env:WGT_APKSIGNER_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($secretPtr)
      } finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($secretPtr)
        $secret.Dispose()
      }
    }

    $checksums = foreach ($target in $targets) {
      $build = Join-Path $repoRoot $target.BuildPath
      $metadata = Get-Content -LiteralPath (Join-Path $build 'output-metadata.json') -Raw | ConvertFrom-Json
      if ($metadata.applicationId -ne $target.Id -or @($metadata.elements).Count -ne 1) {
        throw "Unexpected APK output for $($target.Id)."
      }
      $unsigned = Join-Path $build $metadata.elements[0].outputFile
      $aligned = Join-Path $stage ('aligned-' + $target.Apk)
      $signed = Join-Path $stage $target.Apk
      try {
        & $zipalign -P 16 -f 4 $unsigned $aligned
        if ($LASTEXITCODE -ne 0) { throw "APK alignment failed for $($target.Id)." }
        & $apksigner sign --ks $keystorePath --ks-key-alias $KeyAlias --ks-pass env:WGT_APKSIGNER_PASSWORD --out $signed $aligned
        if ($LASTEXITCODE -ne 0) { throw "Signing failed for $($target.Id)." }
        & $apksigner verify --verbose --print-certs $signed | Out-Host
        if ($LASTEXITCODE -ne 0) { throw "Signature verification failed for $($target.Id)." }
        & $zipalign -c -P 16 4 $signed
        if ($LASTEXITCODE -ne 0) { throw "Alignment verification failed for $($target.Id)." }
        $badging = & $aapt dump badging $signed
        if ($LASTEXITCODE -ne 0 -or
            !($badging | Where-Object { $_.StartsWith("package: name='$($target.Id)'") }) -or
            ($badging | Select-String -SimpleMatch 'application-debuggable')) {
          throw "Wrong package ID or debuggable release APK for $($target.Id)."
        }
        $digest = (Get-FileHash -Algorithm SHA256 -LiteralPath $signed).Hash.ToLowerInvariant()
        "$digest  $($target.Apk)"
      } finally {
        Remove-Item -LiteralPath $aligned -ErrorAction SilentlyContinue
      }
    }
    $checksums | Set-Content -LiteralPath (Join-Path $stage 'SHA256SUMS.txt') -Encoding ascii
    foreach ($name in @($targets.Apk) + 'SHA256SUMS.txt') {
      Move-Item -LiteralPath (Join-Path $stage $name) -Destination (Join-Path $output $name) -Force
    }
    "Verified release builds are in $output"
  } finally {
    Remove-Item Env:WGT_APKSIGNER_PASSWORD -ErrorAction SilentlyContinue
    if (Test-Path -LiteralPath $stage -PathType Container) {
      Get-ChildItem -LiteralPath $stage -File | Remove-Item -ErrorAction SilentlyContinue
      Remove-Item -LiteralPath $stage -ErrorAction SilentlyContinue
    }
  }
} finally {
  Pop-Location
  if ($originalPassword) { $env:WGT_RELEASE_STORE_PASSWORD = $originalPassword }
}
