param(
    [string]$OutputPath = "",
    [switch]$DryRun
)

$ErrorActionPreference = "Stop"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = (Resolve-Path (Join-Path $scriptDir "..")).Path
$rootName = Split-Path -Leaf $repoRoot

if ([string]::IsNullOrWhiteSpace($OutputPath)) {
    $stamp = Get-Date -Format "yyyyMMdd_HHmmss"
    $OutputPath = Join-Path $scriptDir ("{0}_portable_{1}.zip" -f $rootName, $stamp)
} elseif (-not [System.IO.Path]::IsPathRooted($OutputPath)) {
    $OutputPath = Join-Path (Get-Location).Path $OutputPath
}

$OutputPath = [System.IO.Path]::GetFullPath($OutputPath)
$outputDir = Split-Path -Parent $OutputPath
if (-not (Test-Path -LiteralPath $outputDir)) {
    New-Item -ItemType Directory -Path $outputDir | Out-Null
}

if (Test-Path -LiteralPath $OutputPath) {
    throw "Output zip already exists: $OutputPath"
}

$requiredPaths = @(
    "RunQuPath7.0.cmd",
    "RunDiagnostics.cmd",
    "QuPath-v0.7.0-Windows\QuPath-0.7.0.exe",
    "QuPathPrefs\QuPathPlus.xml",
    "QuPathExtensions",
    "QuPathSharedScripts",
    "QuPathSharedScripts\README.md",
    "PythonEnvs\qupathenv\python.exe",
    "PythonEnvs\requirements-cuda.txt",
    "PythonEnvs\requirements-cpu.txt",
    "tools\RunDiagnostics.ps1",
    "tools\CheckExtensionCatalog.ps1",
    "tools\BuildManifest.ps1"
)

$missing = foreach ($rel in $requiredPaths) {
    if (-not (Test-Path -LiteralPath (Join-Path $repoRoot $rel))) {
        $rel
    }
}

if ($missing) {
    throw "Cannot create portable zip; required path(s) missing:`n  $($missing -join "`n  ")"
}

function Get-RelativeZipPath {
    param([string]$FullName)
    $rootWithSeparator = $repoRoot.TrimEnd("\") + "\"
    $fullPath = [System.IO.Path]::GetFullPath($FullName)
    if (-not $fullPath.StartsWith($rootWithSeparator, [System.StringComparison]::OrdinalIgnoreCase)) {
        throw "Path is outside repository root: $FullName"
    }
    return $fullPath.Substring($rootWithSeparator.Length).Replace("\", "/")
}

function Get-ExcludeReason {
    param(
        [string]$RelativePath,
        [bool]$IsDirectory
    )

    $r = $RelativePath.Replace("\", "/").TrimEnd("/")

    if ($r -eq ".git" -or $r.StartsWith(".git/")) { return "git metadata" }
    if ($r -eq ".gitignore") { return "git metadata" }
    if ($r -eq "createzip" -or $r.StartsWith("createzip/")) { return "zip tooling/output" }
    if ($r -eq "releases_zips" -or $r.StartsWith("releases_zips/")) { return "release output" }
    if ($r -eq "QuPath-Course.zip") { return "old release zip" }
    if ($r -eq "spotiflow_cache" -or $r.StartsWith("spotiflow_cache/")) { return "old Spotiflow cache" }

    if ($r -eq "PythonEnvs/cellpose3_spotiflow" -or $r.StartsWith("PythonEnvs/cellpose3_spotiflow/")) {
        return "old Python environment"
    }

    if ($r -match "(^|/)__pycache__(/|$)") { return "Python bytecode cache" }
    if (-not $IsDirectory -and $r -match "\.(pyc|pyo)$") { return "Python bytecode" }

    # Python debug symbols are large and not needed to run the portable environment.
    if (-not $IsDirectory -and $r -match "^PythonEnvs/qupathenv/.*\.pdb$") { return "Python debug symbols" }

    if ($r -match "^extensions_test/(qupath-extension-smoke-project|spotiflow-cli-test|spotiflow-temp|cideconvolve-smoke-test|cideconvolve-smoke-test-trial[^/]*)($|/)") {
        return "generated extension-test output"
    }
    if (-not $IsDirectory -and ($r -eq "extensions_test/segmentation_extension_montage.png" -or $r -eq "extensions_test/cideconvolve_extension_montage.png")) {
        return "generated extension-test montage"
    }

    return $null
}

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

Write-Host "[INFO] Repository : $repoRoot"
Write-Host "[INFO] Output zip : $OutputPath"

$manifestScript = Join-Path $repoRoot "tools\BuildManifest.ps1"
if (Test-Path -LiteralPath $manifestScript -PathType Leaf) {
    if ($DryRun) {
        Write-Host "[DRYRUN] Manifest refresh skipped."
    } else {
        Write-Host "[INFO] Refreshing manifest..."
        & powershell -NoProfile -ExecutionPolicy Bypass -File $manifestScript
        if ($LASTEXITCODE -ne 0) {
            throw "Manifest generation failed with exit code $LASTEXITCODE"
        }
    }
}

Write-Host "[INFO] Collecting files..."

$allFiles = Get-ChildItem -LiteralPath $repoRoot -Recurse -Force -File
$filesToZip = New-Object System.Collections.Generic.List[System.IO.FileInfo]
$skippedBytes = 0L
$skippedCounts = @{}

foreach ($file in $allFiles) {
    $rel = Get-RelativeZipPath $file.FullName
    $reason = Get-ExcludeReason $rel $false
    if ($reason) {
        $skippedBytes += [int64]$file.Length
        if ($skippedCounts.ContainsKey($reason)) {
            $skippedCounts[$reason] = 1 + $skippedCounts[$reason]
        } else {
            $skippedCounts[$reason] = 1
        }
        continue
    }
    $filesToZip.Add($file)
}

$totalBytes = ($filesToZip | Measure-Object -Property Length -Sum).Sum
if ($null -eq $totalBytes) { $totalBytes = 0L }

Write-Host ("[INFO] Files included : {0}" -f $filesToZip.Count)
Write-Host ("[INFO] Source size    : {0:N1} MB" -f ($totalBytes / 1MB))
Write-Host ("[INFO] Skipped size   : {0:N1} MB" -f ($skippedBytes / 1MB))

if ($skippedCounts.Count -gt 0) {
    Write-Host "[INFO] Skipped groups :"
    foreach ($key in ($skippedCounts.Keys | Sort-Object)) {
        Write-Host ("       {0}: {1}" -f $key, $skippedCounts[$key])
    }
}

if ($DryRun) {
    Write-Host "[DRYRUN] Zip creation skipped."
    exit 0
}

$fileSet = [System.Collections.Generic.HashSet[string]]::new([System.StringComparer]::OrdinalIgnoreCase)
foreach ($file in $filesToZip) {
    [void]$fileSet.Add((Get-RelativeZipPath $file.FullName))
}

$zipStream = [System.IO.File]::Open($OutputPath, [System.IO.FileMode]::CreateNew)
try {
    $zip = [System.IO.Compression.ZipArchive]::new($zipStream, [System.IO.Compression.ZipArchiveMode]::Create)
    try {
        [void]$zip.CreateEntry("$rootName/")

        $dirs = Get-ChildItem -LiteralPath $repoRoot -Recurse -Force -Directory
        foreach ($dir in $dirs) {
            $rel = Get-RelativeZipPath $dir.FullName
            if (Get-ExcludeReason $rel $true) { continue }
            $prefix = "$rel/"
            $hasIncludedFile = $false
            foreach ($fileRel in $fileSet) {
                if ($fileRel.StartsWith($prefix, [System.StringComparison]::OrdinalIgnoreCase)) {
                    $hasIncludedFile = $true
                    break
                }
            }
            if (-not $hasIncludedFile) {
                [void]$zip.CreateEntry("$rootName/$prefix")
            }
        }

        $i = 0
        foreach ($file in $filesToZip) {
            $i++
            if ($i -eq 1 -or $i % 500 -eq 0 -or $i -eq $filesToZip.Count) {
                Write-Progress -Activity "Creating portable QuPath zip" -Status "$i / $($filesToZip.Count)" -PercentComplete (($i / [double]$filesToZip.Count) * 100)
            }
            $rel = Get-RelativeZipPath $file.FullName
            $entryName = "$rootName/$rel"
            [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $file.FullName, $entryName, [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
        }
        Write-Progress -Activity "Creating portable QuPath zip" -Completed
    } finally {
        $zip.Dispose()
    }
} catch {
    $zipStream.Dispose()
    if (Test-Path -LiteralPath $OutputPath) {
        Remove-Item -LiteralPath $OutputPath -Force
    }
    throw
} finally {
    $zipStream.Dispose()
}

$zipFile = Get-Item -LiteralPath $OutputPath
Write-Host ("[PASS] Created {0:N1} MB zip:" -f ($zipFile.Length / 1MB))
Write-Host "       $OutputPath"
Write-Host ""
Write-Host "Unzip it on another Windows computer and run:"
Write-Host "       $rootName\RunQuPath7.0.cmd"
