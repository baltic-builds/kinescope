<#
.SYNOPSIS
  One-time: creates YOUR OWN code-signing certificate for Kinescope builds (self-signed, valid 5 years), trusts it on this PC,
  and prints the two values to store as GitHub secrets so the release workflow signs the Windows files with it.

.DESCRIPTION
  What this gives you, honestly: files signed with it show "Kinescope (personal)" as the publisher and are trusted on every PC
  where you ran trust-signing-cert.ps1. It does NOT create reputation with Microsoft SmartScreen for other people's PCs; only a
  certificate from a certificate authority (for example the free SignPath Foundation program for public open-source projects) does.
  Keep the .pfx and its password private: whoever has them can sign programs as you.

.EXAMPLE
  .\make-signing-cert.ps1
#>
[CmdletBinding()]
param([string]$OutDir = (Get-Location).Path, [string]$Subject = 'CN=Kinescope (personal)')

$ErrorActionPreference = 'Stop'
$cert = New-SelfSignedCertificate -Type CodeSigningCert -Subject $Subject -KeyAlgorithm RSA -KeyLength 3072 `
    -HashAlgorithm SHA256 -KeyExportPolicy Exportable -NotAfter (Get-Date).AddYears(5) -CertStoreLocation 'Cert:\CurrentUser\My'

$secure = Read-Host -AsSecureString 'Choose a password for the .pfx file'
$pfx = Join-Path $OutDir 'kinescope-signing.pfx'
$cer = Join-Path $OutDir 'kinescope-signing.cer'
Export-PfxCertificate -Cert $cert -FilePath $pfx -Password $secure | Out-Null
Export-Certificate -Cert $cert -FilePath $cer | Out-Null

# Trust it on this PC: Trusted Publishers (so it counts as a known publisher) and Trusted Root (so the chain validates).
# The Root import shows one Windows confirmation dialog; no administrator rights are needed for the current user's store.
foreach ($store in 'TrustedPublisher', 'Root') {
    Import-Certificate -FilePath $cer -CertStoreLocation "Cert:\CurrentUser\$store" | Out-Null
}

$bytes = [IO.File]::ReadAllBytes($pfx)
$b64 = [Convert]::ToBase64String($bytes)
$bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
$plain = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
[Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)

Write-Host ''
Write-Host "Created: $pfx (PRIVATE) and $cer (public, copy it to your other PCs)."
Write-Host ''
Write-Host 'GitHub -> repository Settings -> Secrets and variables -> Actions -> New repository secret:'
Write-Host '  WINDOWS_SIGN_PFX_BASE64   = (the long text copied to your clipboard now)'
Write-Host '  WINDOWS_SIGN_PFX_PASSWORD = the password you just typed'
Set-Clipboard -Value $b64
Write-Host ''
Write-Host 'On every other PC where you use Kinescope, run:  .\trust-signing-cert.ps1 -Cer kinescope-signing.cer'
