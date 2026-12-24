# Builds the String Deck installer: windows\publish\StringDeck-Setup-<version>.exe
#
# It publishes the Windows app, puts the agent next to it with its own Python (the embeddable
# Python from python.org plus the packages in agent\requirements.txt), and packs both with Inno Setup.
# The person installing needs nothing else: no Python, no admin rights.
#
# Run with Windows PowerShell from anywhere:  powershell -ExecutionPolicy Bypass -File windows\tools\make-installer.ps1
# Needs: the .NET SDK, and Python 3.13 (the "py" launcher) to fetch the packages.
# Downloads, kept in windows\tools\.cache: the embeddable Python and Inno Setup's compiler (the Tools.InnoSetup NuGet package).

param(
    [string]$PythonVersion = "3.13.7",
    [string]$Version = "",
    [switch]$KeepStage   # leave windows\publish\setup-stage for testing
)
$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"

$root = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$win = Join-Path $root "windows"
$cache = Join-Path $PSScriptRoot ".cache"
$out = Join-Path $win "publish"
$stage = Join-Path $out "setup-stage"
New-Item -ItemType Directory -Force $cache, $out | Out-Null

if (-not $Version) {
    $Version = ([xml](Get-Content (Join-Path $win "StringDeck\StringDeck.csproj"))).Project.PropertyGroup.Version | Where-Object { $_ } | Select-Object -First 1
}
Write-Host "String Deck $Version installer"

function Get-Cached([string]$url, [string]$name) {
    $file = Join-Path $cache $name
    if (-not (Test-Path $file)) {
        Write-Host "  downloading $name"
        Invoke-WebRequest $url -OutFile "$file.part" -UseBasicParsing
        Move-Item "$file.part" $file
    }
    return $file
}

# 1. The Windows app, self-contained.
if (Test-Path $stage) { Remove-Item -Recurse -Force $stage }
Write-Host "  publishing the app"
& dotnet publish (Join-Path $win "StringDeck\StringDeck.csproj") -c Release -r win-x64 -p:Platform=x64 -o $stage --nologo -v quiet
if ($LASTEXITCODE -ne 0) { throw "dotnet publish failed" }

# 2. The agent's code.
$agent = Join-Path $stage "agent"
New-Item -ItemType Directory -Force (Join-Path $agent "stringdeck") | Out-Null
Copy-Item (Join-Path $root "agent\run.py"), (Join-Path $root "agent\requirements.txt") $agent
Copy-Item (Join-Path $root "agent\stringdeck\*") (Join-Path $agent "stringdeck") -Include *.py, *.html

# 3. Its own Python: the embeddable build, told where the packages and the agent are.
$py = Join-Path $agent "python"
$embed = Get-Cached "https://www.python.org/ftp/python/$PythonVersion/python-$PythonVersion-embed-amd64.zip" "python-$PythonVersion-embed-amd64.zip"
Expand-Archive $embed $py
$pth = Get-ChildItem $py -Filter "python*._pth" | Select-Object -First 1
$zip = (Get-Content $pth.FullName | Where-Object { $_ -like "*.zip" } | Select-Object -First 1)
# The agent folder ("..") goes on the path so run.py finds the stringdeck package; "import site" reads pywin32's .pth.
Set-Content $pth.FullName -Encoding ascii -Value @($zip, ".", "Lib\site-packages", "..", "import site")

Write-Host "  fetching the agent's packages"
$minor = ($PythonVersion -split "\.")[0..1] -join ""
& py "-$(($PythonVersion -split '\.')[0..1] -join '.')" -m pip install -q --disable-pip-version-check --no-compile `
    --only-binary=:all: --platform win_amd64 --python-version $minor --implementation cp `
    --target (Join-Path $py "Lib\site-packages") -r (Join-Path $agent "requirements.txt")
if ($LASTEXITCODE -ne 0) { throw "pip install failed" }
Get-ChildItem $py -Recurse -Directory -Filter "__pycache__" | Remove-Item -Recurse -Force

# 4. Inno Setup's compiler, from NuGet (nothing to install).
$iscc = Get-ChildItem (Join-Path $cache "innosetup") -Recurse -Filter "ISCC.exe" -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $iscc) {
    $nupkg = Get-Cached "https://www.nuget.org/api/v2/package/Tools.InnoSetup" "Tools.InnoSetup.zip"
    Expand-Archive $nupkg (Join-Path $cache "innosetup") -Force
    $iscc = Get-ChildItem (Join-Path $cache "innosetup") -Recurse -Filter "ISCC.exe" | Select-Object -First 1
}

Write-Host "  packing the installer"
& $iscc.FullName /Q "/DAppVersion=$Version" "/DStage=$stage" "/DOut=$out" (Join-Path $win "installer\StringDeck.iss")
if ($LASTEXITCODE -ne 0) { throw "Inno Setup failed" }
if (-not $KeepStage) { Remove-Item -Recurse -Force $stage }

$setup = Join-Path $out "StringDeck-Setup-$Version.exe"
Write-Host ("Done: {0} ({1:N0} MB)" -f $setup, ((Get-Item $setup).Length / 1MB))
