param(
    [switch]$Quick,
    [switch]$Full
)

$ErrorActionPreference = "Stop"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = (Resolve-Path (Join-Path $scriptDir "..")).Path

$failures = New-Object System.Collections.Generic.List[string]
$warnings = New-Object System.Collections.Generic.List[string]

function Write-Check {
    param(
        [string]$Status,
        [string]$Message
    )
    $prefix = "[INFO]"
    if ($Status -eq "PASS") { $prefix = "[PASS]" }
    elseif ($Status -eq "WARN") { $prefix = "[WARN]" }
    elseif ($Status -eq "FAIL") { $prefix = "[FAIL]" }
    Write-Host "$prefix $Message"
}

function Add-Fail {
    param([string]$Message)
    [void]$failures.Add($Message)
    Write-Check "FAIL" $Message
}

function Add-Warn {
    param([string]$Message)
    [void]$warnings.Add($Message)
    Write-Check "WARN" $Message
}

function Test-RequiredPath {
    param(
        [string]$RelativePath,
        [string]$Label,
        [switch]$Directory
    )
    $path = Join-Path $repoRoot $RelativePath
    $exists = if ($Directory) { Test-Path -LiteralPath $path -PathType Container } else { Test-Path -LiteralPath $path -PathType Leaf }
    if ($exists) {
        Write-Check "PASS" "$Label found: $RelativePath"
        return $true
    }
    Add-Fail "$Label missing: $RelativePath"
    return $false
}

function Test-NonEmptyDirectory {
    param(
        [string]$RelativePath,
        [string]$Label
    )
    $path = Join-Path $repoRoot $RelativePath
    if (-not (Test-Path -LiteralPath $path -PathType Container)) {
        Add-Fail "$Label folder missing: $RelativePath"
        return
    }
    $first = Get-ChildItem -LiteralPath $path -Force | Select-Object -First 1
    if ($null -eq $first) {
        Add-Fail "$Label folder is empty: $RelativePath"
        return
    }
    Write-Check "PASS" "$Label folder has content: $RelativePath"
}

function Test-ExpectedJar {
    param(
        [string]$Pattern,
        [string]$Label
    )
    $matches = Get-ChildItem -LiteralPath (Join-Path $repoRoot "QuPathExtensions\extensions") -Recurse -Filter $Pattern -File -ErrorAction SilentlyContinue
    if ($matches.Count -gt 0) {
        Write-Check "PASS" "$Label jar found: $($matches[0].FullName.Substring($repoRoot.Length + 1))"
    } else {
        Add-Fail "$Label jar missing: $Pattern"
    }
}

Write-Host "========== QuPath standalone diagnostics =========="
Write-Host "Base: $repoRoot"
Write-Host "Mode: $(if ($Full) { 'full' } elseif ($Quick) { 'quick' } else { 'standard' })"
Write-Host ""

Write-Host "---- Core paths ----"
Test-RequiredPath "RunQuPath7.0.cmd" "Launcher" | Out-Null
Test-RequiredPath "QuPath-v0.7.0-Windows\QuPath-0.7.0.exe" "QuPath GUI" | Out-Null
Test-RequiredPath "QuPath-v0.7.0-Windows\QuPath-0.7.0 (console).exe" "QuPath console" | Out-Null
Test-RequiredPath "QuPathPrefs\QuPathPlus.xml" "Preferences XML" | Out-Null
Test-RequiredPath "QuPathPrefs\BootstrapAndImportPrefs.groovy" "Preference bootstrap" | Out-Null
Test-RequiredPath "QuPathExtensions\extensions" "Extension folder" -Directory | Out-Null
Test-RequiredPath "QuPathSharedScripts" "Shared scripts folder" -Directory | Out-Null
Test-RequiredPath "PythonEnvs\qupathenv\python.exe" "Portable Python" | Out-Null

Write-Host ""
Write-Host "---- Model folders ----"
Test-NonEmptyDirectory "stardist_models" "StarDist models"
Test-NonEmptyDirectory "cellpose_models" "Cellpose models"
Test-NonEmptyDirectory "instanseg_models" "InstanSeg models"
Test-NonEmptyDirectory "spotiflow_models\models\general" "Spotiflow general model"

Write-Host ""
Write-Host "---- Extension jars ----"
Test-ExpectedJar "qupath-extension-stardist-0.6.0.jar" "StarDist"
Test-ExpectedJar "qupath-ci-pixel-classifier-0.3.2.jar" "CI Pixel Classifier"
Test-ExpectedJar "qupath-extension-cellpose-0.12.1.jar" "Cellpose"
Test-ExpectedJar "qupath-extension-instanseg-0.1.7.jar" "InstanSeg"
Test-ExpectedJar "qupath-extension-spotiflow-0.4.1.jar" "Spotiflow"
Test-ExpectedJar "qupath-extension-cideconvolve-0.4.0.jar" "CI-Deconvolve"
Test-ExpectedJar "qupath-extension-omero-0.2.4.jar" "OMERO"
Test-ExpectedJar "qupath-extension-align-0.5.0.jar" "Align"
Test-ExpectedJar "qupath-extension-stitching-0.2.1.jar" "Stitching"
Test-ExpectedJar "qupath-extension-snapshots-0.1.0.jar" "Snapshots"
Test-ExpectedJar "qupath-extension-abba-0.5.0.jar" "ABBA"
Test-ExpectedJar "qupath-extension-warpy-0.5.0.jar" "Warpy"

Write-Host ""
Write-Host "---- Smoke-test readiness ----"
Test-RequiredPath "extensions_test\ci_pixel_classifier_test.cmd" "CI Pixel Classifier smoke-test launcher" | Out-Null
Test-RequiredPath "extensions_test\Test_ci_pixel_classifier.groovy" "CI Pixel Classifier smoke-test script" | Out-Null
Test-RequiredPath "extensions_test\extensions_test.cmd" "Segmentation smoke-test launcher" | Out-Null
Test-RequiredPath "extensions_test\Test_segmentation_extensions.groovy" "Segmentation smoke-test script" | Out-Null
Test-RequiredPath "extensions_test\cideconvolve_test.cmd" "CI-Deconvolve smoke-test launcher" | Out-Null
Test-RequiredPath "extensions_test\Test_cideconvolve_extension.groovy" "CI-Deconvolve smoke-test script" | Out-Null
Test-RequiredPath "extensions_test\lipids.ome.tif" "Segmentation test image" | Out-Null
Test-RequiredPath "extensions_test\DNAcropSmall.ome.tiff" "CI-Deconvolve test image" | Out-Null

Write-Host ""
Write-Host "---- Python imports ----"
$python = Join-Path $repoRoot "PythonEnvs\qupathenv\python.exe"
if (Test-Path -LiteralPath $python -PathType Leaf) {
    $code = "import torch, cellpose, spotiflow, ci_deconvolve; print('torch=' + torch.__version__); print('cuda_available=' + str(torch.cuda.is_available()))"
    & $python -c $code
    if ($LASTEXITCODE -eq 0) {
        Write-Check "PASS" "Python backend imports succeeded"
    } else {
        Add-Fail "Python backend imports failed"
    }
} else {
    Add-Warn "Python import checks skipped because Python is missing"
}

if ($Full) {
    Write-Host ""
    Write-Host "---- Full smoke tests ----"
    $tests = @(
        "extensions_test\ci_pixel_classifier_test.cmd",
        "extensions_test\extensions_test.cmd",
        "extensions_test\cideconvolve_test.cmd"
    )
    foreach ($test in $tests) {
        $testPath = Join-Path $repoRoot $test
        if (Test-Path -LiteralPath $testPath -PathType Leaf) {
            Write-Check "INFO" "Running $test /nopause"
            & $testPath /nopause
            if ($LASTEXITCODE -eq 0) {
                Write-Check "PASS" "$test passed"
            } else {
                Add-Fail "$test failed with exit code $LASTEXITCODE"
            }
        }
    }
}

Write-Host ""
Write-Host "========== Summary =========="
Write-Host ("Failures: {0}" -f $failures.Count)
Write-Host ("Warnings: {0}" -f $warnings.Count)

if ($failures.Count -gt 0) {
    exit 1
}
exit 0
