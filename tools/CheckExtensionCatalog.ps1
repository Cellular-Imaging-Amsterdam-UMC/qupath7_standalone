param(
    [switch]$FailOnOutdated
)

$ErrorActionPreference = "Stop"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$repoRoot = (Resolve-Path (Join-Path $scriptDir "..")).Path
$registryPath = Join-Path $repoRoot "QuPathExtensions\extensions\catalogs\registry.json"

if (-not (Test-Path -LiteralPath $registryPath -PathType Leaf)) {
    throw "Registry not found: $registryPath"
}

$catalogUris = @{
    "QuPath catalog" = "https://raw.githubusercontent.com/qupath/qupath-catalog/refs/heads/main/catalog.json"
    "QuPath-BIOP catalog" = "https://raw.githubusercontent.com/BIOP/qupath-biop-catalog/main/catalog.json"
}

function Get-LatestCompatibleRelease {
    param(
        [object]$Extension,
        [string]$QuPathVersion = "v0.7.0"
    )
    foreach ($release in $Extension.releases) {
        $min = $release.version_range.min
        $max = $release.version_range.max
        if ($min -and ([version]($QuPathVersion.TrimStart("v")) -lt [version]($min.TrimStart("v").Split("-")[0]))) {
            continue
        }
        if ($max -and ([version]($QuPathVersion.TrimStart("v")) -gt [version]($max.TrimStart("v").Split("-")[0]))) {
            continue
        }
        return $release
    }
    return $null
}

$registry = Get-Content -LiteralPath $registryPath -Raw | ConvertFrom-Json
$liveCatalogs = @{}
foreach ($name in $catalogUris.Keys) {
    Write-Host "[INFO] Fetching $name"
    $liveCatalogs[$name] = Invoke-RestMethod -Uri $catalogUris[$name]
}

$rows = New-Object System.Collections.Generic.List[object]
foreach ($catalog in $registry.catalogs) {
    $live = $liveCatalogs[$catalog.name]
    if ($null -eq $live) {
        foreach ($installed in $catalog.extensions) {
            $rows.Add([pscustomobject]@{
                Catalog = $catalog.name
                Extension = $installed.name
                Installed = $installed.installedVersion
                LatestCompatible = ""
                Status = "UNKNOWN_CATALOG"
            })
        }
        continue
    }

    foreach ($installed in $catalog.extensions) {
        $liveExtension = $live.extensions | Where-Object { $_.name -eq $installed.name } | Select-Object -First 1
        if ($null -eq $liveExtension) {
            $status = "NOT_IN_LIVE_CATALOG"
            $latest = ""
        } else {
            $release = Get-LatestCompatibleRelease $liveExtension
            $latest = if ($release) { $release.name } else { "" }
            if (-not $release) {
                $status = "NO_COMPATIBLE_RELEASE"
            } elseif ($latest -eq $installed.installedVersion) {
                $status = "CURRENT"
            } else {
                $status = "OUTDATED"
            }
        }
        $rows.Add([pscustomobject]@{
            Catalog = $catalog.name
            Extension = $installed.name
            Installed = $installed.installedVersion
            LatestCompatible = $latest
            Status = $status
        })
    }
}

$rows | Sort-Object Catalog, Extension | Format-Table -AutoSize

$outdated = $rows | Where-Object { $_.Status -eq "OUTDATED" }
if ($outdated.Count -gt 0) {
    Write-Host ("[WARN] Outdated bundled catalog extensions: {0}" -f $outdated.Count)
    if ($FailOnOutdated) {
        exit 1
    }
}

exit 0
