param(
    [Parameter(Mandatory)] [string] $LessonsPath,
    [Parameter(Mandatory)] [string] $ResultsPath,
    [string] $BundlePath = (Resolve-Path "$PSScriptRoot/..").Path,
    [switch] $SoftwareRendering
)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
$env:QUPATH_BASE = (Resolve-Path -LiteralPath $BundlePath).Path
$env:QUPATH_LESSONS = (Resolve-Path -LiteralPath $LessonsPath).Path
$env:QUPATH_LESSON_WORK = (New-Item -ItemType Directory -Path $ResultsPath).FullName
$env:STARDIST_LOCAL_MODELS_PATH = "$env:QUPATH_BASE/stardist_models"
$env:CELLPOSE_LOCAL_MODELS_PATH = "$env:QUPATH_BASE/cellpose_models"
$env:INSTANSEG_LOCAL_MODELS_PATH = "$env:QUPATH_BASE/instanseg_models"
$env:SPOTIFLOW_LOCAL_MODELS_PATH = "$env:QUPATH_BASE/spotiflow_models"
$env:SPOTIFLOW_CACHE_DIR = $env:SPOTIFLOW_LOCAL_MODELS_PATH
$env:CUDA_VISIBLE_DEVICES = '-1'
$env:PYTORCH_FLAVOR = 'cpu'
$env:DJL_CACHE_DIR = "$env:QUPATH_LESSON_WORK/djl-cache"
$env:OMP_NUM_THREADS = '2'
$env:MKL_NUM_THREADS = '2'
$env:PYTHONUTF8 = '1'
$env:PYTHONNOUSERSITE = '1'

$python = "$env:QUPATH_BASE/PythonEnvs/qupathenv/python.exe"
& $python -c "from importlib.metadata import distributions; import torch, cellpose, spotiflow; assert torch.version.cuda is None and not torch.cuda.is_available(); assert not any(d.metadata['Name'].lower().startswith('nvidia-') for d in distributions()); print('CPU PyTorch:', torch.__version__)"
if ($LASTEXITCODE -ne 0) { throw 'The CPU Python environment failed verification.' }

$qupath = "$env:QUPATH_BASE/QuPath-v0.7.0-Windows/QuPath-0.7.0 (console).exe"
$profile = "-Dqupath.prefs.name=io.github.qupath/lesson-diagnostics-$([guid]::NewGuid().ToString('N'))"
$options = @('-q', $profile)
if ($SoftwareRendering) { $options += '-Dprism.order=sw' }
$log = "$env:QUPATH_LESSON_WORK/lesson-console.log"
$bootstrap = @'
def prefs = qupath.lib.gui.prefs.PathPrefs.getUserPreferences()
prefs.put('userPath', new File(System.getenv('QUPATH_BASE'), 'QuPathExtensions').absolutePath)
prefs.flush()
println 'LESSON_PREFS_OK'
'@
$bootstrapOutput = & $qupath @options script -c $bootstrap 2>&1
$bootstrapOutput | Set-Content -LiteralPath $log
if ($LASTEXITCODE -ne 0 -or !($bootstrapOutput -match '^LESSON_PREFS_OK$')) { throw "Lesson preference setup failed. See $log" }
& $qupath @options script "$PSScriptRoot/TestLessonScripts.groovy" 2>&1 | Tee-Object -Append -FilePath $log
if ($LASTEXITCODE -ne 0 -or !(Select-String -Quiet -LiteralPath $log -Pattern '^LESSON_SCRIPTS_OK \d+$')) {
    throw "Lesson tests failed. See $log"
}
