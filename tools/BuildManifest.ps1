param(
    [string]$OutputPath = ""
)

$ErrorActionPreference = "Stop"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = (Resolve-Path (Join-Path $scriptDir "..")).Path

if ([string]::IsNullOrWhiteSpace($OutputPath)) {
    $OutputPath = Join-Path $repoRoot "manifest.json"
} elseif (-not [System.IO.Path]::IsPathRooted($OutputPath)) {
    $OutputPath = Join-Path $repoRoot $OutputPath
}
$OutputPath = [System.IO.Path]::GetFullPath($OutputPath)

function Get-RelativePath {
    param([string]$Path)
    $root = $repoRoot.TrimEnd("\") + "\"
    return ([System.IO.Path]::GetFullPath($Path)).Substring($root.Length).Replace("\", "/")
}

function Get-FileInfoEntry {
    param([System.IO.FileInfo]$File)
    return [ordered]@{
        path = Get-RelativePath $File.FullName
        bytes = $File.Length
        sha256 = (Get-FileHash -Algorithm SHA256 -LiteralPath $File.FullName).Hash.ToLowerInvariant()
    }
}

$qupathExe = Join-Path $repoRoot "QuPath-v0.7.0-Windows\QuPath-0.7.0.exe"
$registryPath = Join-Path $repoRoot "QuPathExtensions\extensions\catalogs\registry.json"
$python = Join-Path $repoRoot "PythonEnvs\qupathenv\python.exe"

$catalogExtensions = @()
if (Test-Path -LiteralPath $registryPath -PathType Leaf) {
    $registry = Get-Content -LiteralPath $registryPath -Raw | ConvertFrom-Json
    foreach ($catalog in $registry.catalogs) {
        foreach ($extension in $catalog.extensions) {
            $catalogExtensions += [ordered]@{
                catalog = $catalog.name
                name = $extension.name
                installedVersion = $extension.installedVersion
                optionalDependenciesInstalled = [bool]$extension.optionalDependenciesInstalled
            }
        }
    }
}

$jars = Get-ChildItem -LiteralPath (Join-Path $repoRoot "QuPathExtensions\extensions") -Recurse -Filter "*.jar" -File |
    Sort-Object FullName |
    ForEach-Object { Get-FileInfoEntry $_ }

$modelFolders = foreach ($rel in @("stardist_models", "cellpose_models", "instanseg_models", "spotiflow_models")) {
    $path = Join-Path $repoRoot $rel
    $files = if (Test-Path -LiteralPath $path -PathType Container) {
        Get-ChildItem -LiteralPath $path -Recurse -File -ErrorAction SilentlyContinue
    } else {
        @()
    }
    [ordered]@{
        path = $rel
        fileCount = @($files).Count
        bytes = [int64](($files | Measure-Object -Property Length -Sum).Sum)
    }
}

$pythonPackages = @()
if (Test-Path -LiteralPath $python -PathType Leaf) {
    $json = & $python -m pip list --format=json 2>$null
    if ($LASTEXITCODE -eq 0 -and $json) {
        $pythonPackages = $json | ConvertFrom-Json | Sort-Object name | ForEach-Object {
            [ordered]@{ name = $_.name; version = $_.version }
        }
    }
}

$gitCommit = $null
try {
    $gitCommit = (git -C $repoRoot rev-parse HEAD 2>$null)
} catch {
    $gitCommit = $null
}

$manifest = [ordered]@{
    schemaVersion = 1
    generatedAt = (Get-Date).ToUniversalTime().ToString("o")
    platform = "windows"
    qupath = [ordered]@{
        version = "0.7.0"
        executablePresent = (Test-Path -LiteralPath $qupathExe -PathType Leaf)
    }
    git = [ordered]@{
        commit = $gitCommit
    }
    extensions = [ordered]@{
        catalog = $catalogExtensions
        jars = $jars
    }
    models = $modelFolders
    python = [ordered]@{
        executablePresent = (Test-Path -LiteralPath $python -PathType Leaf)
        packages = $pythonPackages
    }
}

$manifest | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $OutputPath -Encoding UTF8
Write-Host "[PASS] Wrote manifest: $OutputPath"
