param(
    [string]$ZipPath = "",
    [switch]$DryRun
)

$ErrorActionPreference = "Stop"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = (Resolve-Path (Join-Path $scriptDir "..")).Path
$rootName = Split-Path -Leaf $repoRoot

if ([string]::IsNullOrWhiteSpace($ZipPath)) {
    $latest = Get-ChildItem -LiteralPath $scriptDir -Filter "*.zip" -File |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1
    if ($null -eq $latest) {
        throw "No zip file found in $scriptDir. Run createzip.cmd first, or pass -ZipPath."
    }
    $ZipPath = $latest.FullName
} elseif (-not [System.IO.Path]::IsPathRooted($ZipPath)) {
    $ZipPath = Join-Path (Get-Location).Path $ZipPath
}

$ZipPath = [System.IO.Path]::GetFullPath($ZipPath)
if (-not (Test-Path -LiteralPath $ZipPath)) {
    throw "Zip file not found: $ZipPath"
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
    throw "Cannot update portable zip; required path(s) missing:`n  $($missing -join "`n  ")"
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
    if (-not $IsDirectory -and $r -match "^PythonEnvs/qupathenv/.*\.pdb$") { return "Python debug symbols" }

    if ($r -match "^extensions_test/(qupath-extension-smoke-project|spotiflow-cli-test|spotiflow-temp|cideconvolve-smoke-test|cideconvolve-smoke-test-trial[^/]*)($|/)") {
        return "generated extension-test output"
    }
    if (-not $IsDirectory -and ($r -eq "extensions_test/segmentation_extension_montage.png" -or $r -eq "extensions_test/cideconvolve_extension_montage.png")) {
        return "generated extension-test montage"
    }

    return $null
}

function Test-EntryNeedsUpdate {
    param(
        [System.IO.Compression.ZipArchiveEntry]$Entry,
        [System.IO.FileInfo]$File
    )

    if ($Entry.Length -ne $File.Length) {
        return $true
    }

    # ZIP timestamps have limited precision and may round slightly.
    $fileTime = [System.DateTimeOffset]::new($File.LastWriteTime)
    $seconds = [Math]::Abs(($Entry.LastWriteTime - $fileTime).TotalSeconds)
    return $seconds -gt 2.0
}

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

Write-Host "[INFO] Repository : $repoRoot"
Write-Host "[INFO] Updating zip: $ZipPath"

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

Write-Host "[INFO] Collecting current files..."

$sourceByEntry = @{}
$allFiles = Get-ChildItem -LiteralPath $repoRoot -Recurse -Force -File
foreach ($file in $allFiles) {
    $rel = Get-RelativeZipPath $file.FullName
    if (Get-ExcludeReason $rel $false) {
        continue
    }
    $entryName = "$rootName/$rel"
    $sourceByEntry[$entryName] = $file
}

Write-Host ("[INFO] Current included files: {0}" -f $sourceByEntry.Count)

$mode = [System.IO.Compression.ZipArchiveMode]::Update
if ($DryRun) {
    $mode = [System.IO.Compression.ZipArchiveMode]::Read
}

$stream = [System.IO.File]::Open($ZipPath, [System.IO.FileMode]::Open, [System.IO.FileAccess]::ReadWrite)
if ($DryRun) {
    $stream.Dispose()
    $stream = [System.IO.File]::Open($ZipPath, [System.IO.FileMode]::Open, [System.IO.FileAccess]::Read)
}

$added = 0
$updated = 0
$removed = 0
$unchanged = 0
$changedBytes = 0L

try {
    $zip = [System.IO.Compression.ZipArchive]::new($stream, $mode)
    try {
        $archiveRootEntry = $zip.Entries | Where-Object { $_.FullName -like "*/" } | Select-Object -First 1
        if ($archiveRootEntry -and $archiveRootEntry.FullName -ne "$rootName/") {
            Write-Host "[WARN] Archive root appears to be '$($archiveRootEntry.FullName)', expected '$rootName/'."
        }

        $entriesByName = @{}
        foreach ($entry in $zip.Entries) {
            if ($entry.FullName.EndsWith("/")) {
                continue
            }
            $entriesByName[$entry.FullName] = $entry
        }

        $entriesToRemove = @()
        foreach ($name in $entriesByName.Keys) {
            if (-not $name.StartsWith("$rootName/", [System.StringComparison]::OrdinalIgnoreCase) -or -not $sourceByEntry.ContainsKey($name)) {
                $entriesToRemove += $entriesByName[$name]
            }
        }

        foreach ($entry in $entriesToRemove) {
            $removed++
            if (-not $DryRun) {
                $entry.Delete()
            }
        }

        $i = 0
        foreach ($name in ($sourceByEntry.Keys | Sort-Object)) {
            $i++
            if ($i -eq 1 -or $i % 500 -eq 0 -or $i -eq $sourceByEntry.Count) {
                Write-Progress -Activity "Updating portable QuPath zip" -Status "$i / $($sourceByEntry.Count)" -PercentComplete (($i / [double]$sourceByEntry.Count) * 100)
            }

            $file = $sourceByEntry[$name]
            $entry = $null
            if ($entriesByName.ContainsKey($name)) {
                $entry = $entriesByName[$name]
            }

            if ($null -eq $entry) {
                $added++
                $changedBytes += [int64]$file.Length
                if (-not $DryRun) {
                    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $file.FullName, $name, [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
                }
                continue
            }

            if (Test-EntryNeedsUpdate $entry $file) {
                $updated++
                $changedBytes += [int64]$file.Length
                if (-not $DryRun) {
                    $entry.Delete()
                    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $file.FullName, $name, [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
                }
            } else {
                $unchanged++
            }
        }
        Write-Progress -Activity "Updating portable QuPath zip" -Completed
    } finally {
        $zip.Dispose()
    }
} finally {
    $stream.Dispose()
}

Write-Host ("[INFO] Added     : {0}" -f $added)
Write-Host ("[INFO] Updated   : {0}" -f $updated)
Write-Host ("[INFO] Removed   : {0}" -f $removed)
Write-Host ("[INFO] Unchanged : {0}" -f $unchanged)
Write-Host ("[INFO] Repacked  : {0:N1} MB" -f ($changedBytes / 1MB))

if ($DryRun) {
    Write-Host "[DRYRUN] Zip update skipped."
} else {
    $zipFile = Get-Item -LiteralPath $ZipPath
    Write-Host ("[PASS] Updated zip is {0:N1} MB:" -f ($zipFile.Length / 1MB))
    Write-Host "       $ZipPath"
}
