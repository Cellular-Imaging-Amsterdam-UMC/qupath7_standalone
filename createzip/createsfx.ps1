param(
    [string]$OutputPath = "",
    [string]$PayloadPath = "",
    [string]$SevenZipPath = "",
    [string]$SfxModulePath = "",
    [switch]$KeepPayload,
    [switch]$DryRun
)

$ErrorActionPreference = "Stop"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = (Resolve-Path (Join-Path $scriptDir "..")).Path
$repoParent = Split-Path -Parent $repoRoot
$rootName = Split-Path -Leaf $repoRoot

if ([string]::IsNullOrWhiteSpace($OutputPath)) {
    $stamp = Get-Date -Format "yyyyMMdd_HHmmss"
    $OutputPath = Join-Path $scriptDir ("{0}_self_extracting_{1}.exe" -f $rootName, $stamp)
} elseif (-not [System.IO.Path]::IsPathRooted($OutputPath)) {
    $OutputPath = Join-Path (Get-Location).Path $OutputPath
}
$OutputPath = [System.IO.Path]::GetFullPath($OutputPath)
$outputDir = Split-Path -Parent $OutputPath
if (-not (Test-Path -LiteralPath $outputDir)) {
    New-Item -ItemType Directory -Path $outputDir | Out-Null
}

if ([string]::IsNullOrWhiteSpace($PayloadPath)) {
    $baseName = [System.IO.Path]::GetFileNameWithoutExtension($OutputPath)
    $PayloadPath = Join-Path $outputDir "$baseName.payload.7z"
} elseif (-not [System.IO.Path]::IsPathRooted($PayloadPath)) {
    $PayloadPath = Join-Path (Get-Location).Path $PayloadPath
}
$PayloadPath = [System.IO.Path]::GetFullPath($PayloadPath)

if (Test-Path -LiteralPath $OutputPath) {
    throw "Output SFX already exists: $OutputPath"
}
if ((Test-Path -LiteralPath $PayloadPath) -and -not $DryRun) {
    throw "Payload archive already exists: $PayloadPath"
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
    throw "Cannot create self-extracting archive; required path(s) missing:`n  $($missing -join "`n  ")"
}

function Get-RelativeRepoPath {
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

function Resolve-SevenZip {
    param([string]$ExplicitPath)

    $candidates = New-Object System.Collections.Generic.List[string]
    if (-not [string]::IsNullOrWhiteSpace($ExplicitPath)) {
        $candidates.Add($ExplicitPath)
    }

    foreach ($cmd in @("7z", "7za")) {
        $found = Get-Command $cmd -ErrorAction SilentlyContinue
        if ($found) {
            $candidates.Add($found.Source)
        }
    }

    foreach ($candidate in @(
        (Join-Path $repoRoot "tools\7zip\7z.exe"),
        (Join-Path $repoRoot "tools\7-Zip\7z.exe"),
        (Join-Path $scriptDir "7z.exe"),
        (Join-Path $env:ProgramFiles "7-Zip\7z.exe"),
        $(if (${env:ProgramFiles(x86)}) { Join-Path ${env:ProgramFiles(x86)} "7-Zip\7z.exe" })
    )) {
        if ($candidate) {
            $candidates.Add($candidate)
        }
    }

    foreach ($candidate in $candidates) {
        if ($candidate -and (Test-Path -LiteralPath $candidate -PathType Leaf)) {
            return (Resolve-Path -LiteralPath $candidate).Path
        }
    }
    return $null
}

function Resolve-SfxModule {
    param(
        [string]$ExplicitPath,
        [string]$ResolvedSevenZip
    )

    $candidates = New-Object System.Collections.Generic.List[string]
    if (-not [string]::IsNullOrWhiteSpace($ExplicitPath)) {
        $candidates.Add($ExplicitPath)
    }

    if ($ResolvedSevenZip) {
        $sevenZipDir = Split-Path -Parent $ResolvedSevenZip
        $candidates.Add((Join-Path $sevenZipDir "7z.sfx"))
    }

    foreach ($candidate in @(
        (Join-Path $repoRoot "tools\7zip\7z.sfx"),
        (Join-Path $repoRoot "tools\7-Zip\7z.sfx"),
        (Join-Path $scriptDir "7z.sfx"),
        (Join-Path $env:ProgramFiles "7-Zip\7z.sfx"),
        $(if (${env:ProgramFiles(x86)}) { Join-Path ${env:ProgramFiles(x86)} "7-Zip\7z.sfx" })
    )) {
        if ($candidate) {
            $candidates.Add($candidate)
        }
    }

    foreach ($candidate in $candidates) {
        if ($candidate -and (Test-Path -LiteralPath $candidate -PathType Leaf)) {
            return (Resolve-Path -LiteralPath $candidate).Path
        }
    }
    return $null
}

function Copy-ConcatenatedFiles {
    param(
        [string[]]$InputPaths,
        [string]$DestinationPath
    )

    $outStream = [System.IO.File]::Open($DestinationPath, [System.IO.FileMode]::CreateNew, [System.IO.FileAccess]::Write)
    try {
        foreach ($inputPath in $InputPaths) {
            $inStream = [System.IO.File]::OpenRead($inputPath)
            try {
                $inStream.CopyTo($outStream)
            } finally {
                $inStream.Dispose()
            }
        }
    } finally {
        $outStream.Dispose()
    }
}

Write-Host "[INFO] Repository : $repoRoot"
Write-Host "[INFO] Output SFX : $OutputPath"
Write-Host "[INFO] Payload 7z : $PayloadPath"
Write-Host "[INFO] Archive root: $rootName/"

$sevenZip = Resolve-SevenZip $SevenZipPath
$sfxModule = Resolve-SfxModule $SfxModulePath $sevenZip

if ($sevenZip) {
    Write-Host "[INFO] 7-Zip      : $sevenZip"
} else {
    Write-Host "[WARN] 7z.exe was not found. Install 7-Zip or place 7z.exe under tools\7zip."
}

if ($sfxModule) {
    Write-Host "[INFO] SFX module : $sfxModule"
} else {
    Write-Host "[WARN] 7z.sfx was not found. Install 7-Zip with SFX modules or place 7z.sfx under tools\7zip."
}

if ((-not $sevenZip -or -not $sfxModule) -and -not $DryRun) {
    throw "Cannot create self-extracting archive without both 7z.exe and 7z.sfx. Pass -SevenZipPath/-SfxModulePath or place them under tools\7zip."
}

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
$filesToArchive = New-Object System.Collections.Generic.List[System.IO.FileInfo]
$skippedBytes = 0L
$skippedCounts = @{}

foreach ($file in $allFiles) {
    $rel = Get-RelativeRepoPath $file.FullName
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
    $filesToArchive.Add($file)
}

$totalBytes = ($filesToArchive | Measure-Object -Property Length -Sum).Sum
if ($null -eq $totalBytes) { $totalBytes = 0L }

Write-Host ("[INFO] Files included : {0}" -f $filesToArchive.Count)
Write-Host ("[INFO] Source size    : {0:N1} MB" -f ($totalBytes / 1MB))
Write-Host ("[INFO] Skipped size   : {0:N1} MB" -f ($skippedBytes / 1MB))

if ($skippedCounts.Count -gt 0) {
    Write-Host "[INFO] Skipped groups :"
    foreach ($key in ($skippedCounts.Keys | Sort-Object)) {
        Write-Host ("       {0}: {1}" -f $key, $skippedCounts[$key])
    }
}

if ($DryRun) {
    Write-Host "[DRYRUN] SFX creation skipped."
    if (-not $sevenZip -or -not $sfxModule) {
        Write-Host "[DRYRUN] A real build would fail until 7z.exe and 7z.sfx are available."
    }
    exit 0
}

$listFile = [System.IO.Path]::GetTempFileName()
try {
    $fileSet = [System.Collections.Generic.HashSet[string]]::new([System.StringComparer]::OrdinalIgnoreCase)
    $archiveEntries = New-Object System.Collections.Generic.List[string]

    foreach ($file in $filesToArchive) {
        $rel = Get-RelativeRepoPath $file.FullName
        $entry = Join-Path $rootName ($rel.Replace("/", "\"))
        [void]$fileSet.Add($rel)
        $archiveEntries.Add($entry)
    }

    $dirs = Get-ChildItem -LiteralPath $repoRoot -Recurse -Force -Directory
    foreach ($dir in $dirs) {
        $rel = Get-RelativeRepoPath $dir.FullName
        if (Get-ExcludeReason $rel $true) { continue }
        $prefix = $rel.TrimEnd("/") + "/"
        $hasIncludedFile = $false
        foreach ($fileRel in $fileSet) {
            if ($fileRel.StartsWith($prefix, [System.StringComparison]::OrdinalIgnoreCase)) {
                $hasIncludedFile = $true
                break
            }
        }
        if (-not $hasIncludedFile) {
            $archiveEntries.Add((Join-Path $rootName ($rel.Replace("/", "\"))) + "\")
        }
    }

    $archiveEntries | Sort-Object -Unique | Set-Content -LiteralPath $listFile -Encoding UTF8

    Write-Host "[INFO] Creating 7z payload..."
    Push-Location $repoParent
    try {
        & $sevenZip a -t7z $PayloadPath "@$listFile" -mx=7 -mmt=on -scsUTF-8 "-w$outputDir" -bd | Write-Host
        if ($LASTEXITCODE -ne 0) {
            throw "7-Zip payload creation failed with exit code $LASTEXITCODE"
        }
    } finally {
        Pop-Location
    }

    Write-Host "[INFO] Testing 7z payload..."
    & $sevenZip t $PayloadPath -bd | Write-Host
    if ($LASTEXITCODE -ne 0) {
        throw "7-Zip payload test failed with exit code $LASTEXITCODE"
    }

    Write-Host "[INFO] Validating payload root..."
    $listOutput = & $sevenZip l -slt $PayloadPath
    if ($LASTEXITCODE -ne 0) {
        throw "7-Zip payload listing failed with exit code $LASTEXITCODE"
    }

    $payloadFull = [System.IO.Path]::GetFullPath($PayloadPath)
    $payloadName = [System.IO.Path]::GetFileName($PayloadPath)
    $outputName = [System.IO.Path]::GetFileName($OutputPath)
    $outputBase = [System.IO.Path]::GetFileNameWithoutExtension($OutputPath)

    $paths = $listOutput |
        Where-Object { $_ -like "Path = *" } |
        ForEach-Object { $_.Substring(7).Trim() } |
        Where-Object {
            $_ -and
            $_ -ne $payloadFull -and
            $_ -ne $payloadName -and
            $_ -ne $PayloadPath
        }

    if (-not $paths) {
        throw "Could not find payload entries while validating archive root."
    }

    $badRoot = $paths | Where-Object {
        $_ -ne $rootName -and
        -not $_.StartsWith("$rootName\", [System.StringComparison]::OrdinalIgnoreCase) -and
        -not $_.StartsWith("$rootName/", [System.StringComparison]::OrdinalIgnoreCase)
    } | Select-Object -First 10
    if ($badRoot) {
        throw "Payload contains entries outside $rootName/:`n  $($badRoot -join "`n  ")"
    }

    $badExeRoot = $paths | Where-Object {
        $_.StartsWith("$outputBase\", [System.StringComparison]::OrdinalIgnoreCase) -or
        $_.StartsWith("$outputBase/", [System.StringComparison]::OrdinalIgnoreCase) -or
        $_.StartsWith("$outputName\", [System.StringComparison]::OrdinalIgnoreCase) -or
        $_.StartsWith("$outputName/", [System.StringComparison]::OrdinalIgnoreCase)
    } | Select-Object -First 10
    if ($badExeRoot) {
        throw "Payload appears to use the SFX filename as a root folder:`n  $($badExeRoot -join "`n  ")"
    }

    Write-Host "[INFO] Creating self-extracting executable..."
    Copy-ConcatenatedFiles -InputPaths @($sfxModule, $PayloadPath) -DestinationPath $OutputPath

    $exe = Get-Item -LiteralPath $OutputPath
    Write-Host ("[PASS] Created {0:N1} MB self-extracting archive:" -f ($exe.Length / 1MB))
    Write-Host "       $OutputPath"
    Write-Host ""
    Write-Host "When run, choose a destination folder. It will extract to:"
    Write-Host "       <chosen folder>\$rootName"
} finally {
    if (Test-Path -LiteralPath $listFile) {
        Remove-Item -LiteralPath $listFile -Force
    }
    if (-not $KeepPayload -and (Test-Path -LiteralPath $PayloadPath)) {
        Remove-Item -LiteralPath $PayloadPath -Force
    }
}
