<#
.SYNOPSIS
  Trusts your own Kinescope signing certificate (the public .cer made by make-signing-cert.ps1) on this PC, for the current user.
#>
[CmdletBinding()]
param([Parameter(Mandatory)][string]$Cer)

$ErrorActionPreference = 'Stop'
if (-not (Test-Path -LiteralPath $Cer)) { throw "Certificate file not found: $Cer" }
foreach ($store in 'TrustedPublisher', 'Root') {
    Import-Certificate -FilePath $Cer -CertStoreLocation "Cert:\CurrentUser\$store" | Out-Null
}
Write-Host 'Done. Programs signed with this certificate are now trusted for your Windows account.'
