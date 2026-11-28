<#
.SYNOPSIS
  Optional: tells Microsoft Defender to skip Kinescope's own tools folder, if Defender quarantines ciadpi.exe on your PC.
  Needs an administrator PowerShell. Remove the exclusion again with -Remove.

.DESCRIPTION
  ciadpi.exe is the ByeDPI engine (open source, built in the release workflow from the pinned source). Tools of this kind change
  the first packets of a connection, and some antivirus heuristics dislike that. Only exclude a folder on a PC you own, and only
  this one folder. Prefer first to send the file to Microsoft as a false positive: https://www.microsoft.com/wdsi/filesubmission
#>
[CmdletBinding()]
param([switch]$Remove)

$ErrorActionPreference = 'Stop'
$identity = [Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()
if (-not $identity.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) { throw 'Run this in an administrator PowerShell.' }

$folder = Join-Path $env:LOCALAPPDATA 'Kinescope\tools'
if ($Remove) {
    Remove-MpPreference -ExclusionPath $folder
    Write-Host "Removed the exclusion for $folder"
} else {
    Add-MpPreference -ExclusionPath $folder
    Write-Host "Defender will skip $folder (remove with -Remove)."
}
