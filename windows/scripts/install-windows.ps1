<#
.SYNOPSIS
  Installs the portable Kinescope folder for the current user (no administrator rights) and removes the "downloaded from the
  internet" mark from it, which is what makes Windows SmartScreen warn.

.DESCRIPTION
  Windows tags a file with a hidden "Mark of the Web" when a browser downloads it, and SmartScreen only judges tagged files.
  A program you built or fetched yourself and then unblocked is not judged. This script does that for the whole folder:
  it unpacks the ZIP into %LOCALAPPDATA%\Kinescope\app, unblocks every file, and adds a Start Menu shortcut.

.PARAMETER Zip
  Path of Kinescope-<version>-portable.zip. If omitted, -Repo and -Tag are used to download it (public repositories only;
  for a private one download the ZIP with `gh release download` and pass it here).

.PARAMETER Sha256
  Optional expected SHA-256 of the ZIP (see SHA256SUMS.txt in the release). The install stops if it does not match.

.EXAMPLE
  .\install-windows.ps1 -Zip .\Kinescope-1.0.0-portable.zip -Sha256 <hash>
#>
[CmdletBinding()]
param(
    [string]$Zip,
    [string]$Repo,
    [string]$Tag,
    [string]$Sha256,
    [switch]$NoShortcut,
    [switch]$DesktopShortcut
)

$ErrorActionPreference = 'Stop'
$target = Join-Path $env:LOCALAPPDATA 'Kinescope\app'

if (-not $Zip) {
    if (-not $Repo -or -not $Tag) { throw 'Give -Zip <file>, or -Repo <owner/name> and -Tag <windows-vX.Y.Z>.' }
    $version = $Tag -replace '^windows-v', ''
    $url = "https://github.com/$Repo/releases/download/$Tag/Kinescope-$version-portable.zip"
    $Zip = Join-Path $env:TEMP "Kinescope-$version-portable.zip"
    Write-Host "Downloading $url"
    # Invoke-WebRequest does not add the Mark of the Web.
    Invoke-WebRequest -Uri $url -OutFile $Zip -UseBasicParsing
}
if (-not (Test-Path -LiteralPath $Zip)) { throw "ZIP not found: $Zip" }

if ($Sha256) {
    $actual = (Get-FileHash -LiteralPath $Zip -Algorithm SHA256).Hash
    if ($actual -ne $Sha256.ToUpper().Replace(' ', '')) { throw "SHA-256 mismatch: expected $Sha256, got $actual" }
    Write-Host 'SHA-256 verified.'
}

# Close a running copy so its files can be replaced; the engine child processes go with it.
Get-Process -Name 'Kinescope', 'ciadpi' -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
Start-Sleep -Milliseconds 500

$staging = Join-Path $env:TEMP ('kinescope-install-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $staging | Out-Null
try {
    Expand-Archive -LiteralPath $Zip -DestinationPath $staging -Force
    $inner = Join-Path $staging 'Kinescope'
    if (-not (Test-Path -LiteralPath (Join-Path $inner 'Kinescope.exe'))) { throw 'The ZIP does not contain Kinescope\Kinescope.exe.' }
    if (Test-Path -LiteralPath $target) { Remove-Item -LiteralPath $target -Recurse -Force }
    New-Item -ItemType Directory -Path (Split-Path $target) -Force | Out-Null
    Move-Item -LiteralPath $inner -Destination $target
} finally {
    Remove-Item -LiteralPath $staging -Recurse -Force -ErrorAction SilentlyContinue
}

# Remove the Mark of the Web from everything we just installed (and from the ZIP, so a later re-extract is clean too).
Get-ChildItem -LiteralPath $target -Recurse -File | Unblock-File
Unblock-File -LiteralPath $Zip -ErrorAction SilentlyContinue

if (-not $NoShortcut) {
    $startMenu = Join-Path $env:APPDATA 'Microsoft\Windows\Start Menu\Programs'
    $shell = New-Object -ComObject WScript.Shell
    $link = $shell.CreateShortcut((Join-Path $startMenu 'Kinescope.lnk'))
    $link.TargetPath = Join-Path $target 'Kinescope.exe'
    $link.WorkingDirectory = $target
    $link.Description = 'Kinescope'
    # Patch 81: the icon of the program file (the television), set explicitly so the shortcut never shows a generic one.
    $link.IconLocation = (Join-Path $target 'Kinescope.exe') + ',0'
    $link.Save()
    if ($DesktopShortcut) {
        $desktopLink = $shell.CreateShortcut((Join-Path ([Environment]::GetFolderPath('Desktop')) 'Kinescope.lnk'))
        $desktopLink.TargetPath = Join-Path $target 'Kinescope.exe'
        $desktopLink.WorkingDirectory = $target
        $desktopLink.Description = 'Kinescope'
        $desktopLink.IconLocation = (Join-Path $target 'Kinescope.exe') + ',0'
        $desktopLink.Save()
    }
}

Write-Host "Installed to $target"
Write-Host 'Start it from the Start Menu (Kinescope) or run Kinescope.exe in that folder.'
