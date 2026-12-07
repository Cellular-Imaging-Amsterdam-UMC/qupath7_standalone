# QuPath Standalone - Portable QuPath 0.7.0 (Windows)

This repository contains a portable setup to run QuPath 0.7.0 with local StarDist, Cellpose, InstanSeg, Spotiflow, and CI-Deconvolve support. You unzip QuPath into this folder, create the Python environment under `PythonEnvs`, and start QuPath via the provided launcher.

## What you’ll get

- A self-contained QuPath workspace you can copy to a USB drive or share with others
- Pre-wired local model folders for StarDist, Cellpose, InstanSeg, and Spotiflow
- A one-click launcher (`RunQuPath7.0.cmd`) that imports prefs and starts QuPath
- Cellpose, Spotiflow, and CI-Deconvolve Python support via the same environment
- Diagnostics, catalog checks, and release manifests for easier handoff/support

## Requirements

- Windows 10/11
- A recent mamba, micromamba, conda, uv, or Python 3.12 installation
- Permissions to run unsigned apps (you may need to “Allow” in Windows SmartScreen)

## Folder overview (important parts)

- `QuPath-v0.7.0-Windows/` — QuPath app (you download this; see below)
- `RunQuPath7.0.cmd` — the launcher (imports prefs, then starts QuPath)
- `RunDiagnostics.cmd` — validates the portable setup from the command line
- `QuPathPrefs/` — preset preferences and bootstrap script
  - `BootstrapAndImportPrefs.groovy` — imports `QuPathPlus.xml` on first run
  - `QuPathPlus.xml` — presets paths (extensions, scripts, Python paths, etc.)
- `QuPathExtensions/` — your user extensions folder (QuPath will look here)
  - `extensions/` — bundled/cached extension jars and catalog-managed installs
- `QuPathSharedScripts/` — shared workflow scripts the launcher points QuPath to; standard scripts are grouped by tool, and test/diagnostic helpers live under `QuPathSharedScripts/00_test/`
- `stardist_models/` — local StarDist models folder
- `cellpose_models/` — local Cellpose models folder
- `instanseg_models/` — local InstanSeg model folders
- `spotiflow_models/` — local Spotiflow model cache folder
- `PythonEnvs/` — where the portable Python environment lives

## Quick setup

### Step 1 - Download QuPath 0.7.0 (Windows)

- Get the official zip from the QuPath GitHub releases: [QuPath-v0.7.0-Windows.zip](https://github.com/qupath/qupath/releases/download/v0.7.0/QuPath-v0.7.0-Windows.zip)
- Unzip it and place the resulting folder `QuPath-v0.7.0-Windows` directly inside this repository folder, so you end up with:
  `QuPath7-StandAlone/QuPath-v0.7.0-Windows/QuPath-0.7.0.exe`

### Step 2 - Create the Python environment

- Open a command prompt where mamba, micromamba, conda, uv, or Python 3.12 is available.
- Run the installer from the repository root:

```cmd
PythonEnvs\install.cmd
```

Notes

- The installer creates a portable, path-pinned environment under `PythonEnvs\qupathenv`.
- CUDA package requirements live in `PythonEnvs\requirements-cuda.txt`.
- CPU-only package requirements live in `PythonEnvs\requirements-cpu.txt`.
- The Python requirements specify `ci-deconvolve>=3.1.0` for [CI-Deconvolve 0.4.0](https://github.com/Cellular-Imaging-Amsterdam-UMC/qupath-extension-cideconvolve/releases/tag/v0.4.0).
- `PythonEnvs\install.cmd` defaults to CUDA mode, equivalent to `PythonEnvs\install.cmd /cuda`.
- For a CPU-only installation, run `PythonEnvs\install.cmd /cpu` in a fresh environment. The launcher then uses CPU backends for both Python and DJL.
- The provided prefs file (`QuPathPrefs/QuPathPlus.xml`) expects the Python executable at `PythonEnvs\qupathenv\python.exe` relative to this folder.

Optional: NVIDIA GPU acceleration (Windows)

The default requirements install CUDA 12.6 PyTorch wheels. The installer prints a quick CUDA check after installation:

```cmd
PythonEnvs\qupathenv\python.exe -c "import torch; print('CUDA available:', torch.cuda.is_available()); print('CUDA version:', getattr(torch.version, 'cuda', None)); print('GPU count:', torch.cuda.device_count())"
```

### Step 3 - Start QuPath from this folder

- Double-click `RunQuPath7.0.cmd` (or run it from cmd):

```cmd
"RunQuPath7.0.cmd"
```

What the launcher does

- Sets `QUPATH_BASE` to this folder and environment variables for local model paths:
  - `STARDIST_LOCAL_MODELS_PATH` -> `stardist_models`
  - `CELLPOSE_LOCAL_MODELS_PATH` -> `cellpose_models`
  - `INSTANSEG_LOCAL_MODELS_PATH` -> `instanseg_models`
  - `SPOTIFLOW_LOCAL_MODELS_PATH` -> `spotiflow_models`
  - `SPOTIFLOW_CACHE_DIR` -> `spotiflow_models`
- Runs QuPath console once to import `QuPathPrefs/QuPathPlus.xml` via the bootstrap script
- Starts the QuPath 0.7.0 GUI

### Step 4 - Run diagnostics

From the repository root:

```cmd
RunDiagnostics.cmd /quick
```

`RunDiagnostics.cmd /full` also loads the bundled CI Pixel Classifier in QuPath,
trains it on two synthetic color classes, and checks both predictions outside
the training regions. Run `extensions_test\ci_pixel_classifier_test.cmd /nopause`
to check just this extension.

The bundled `qupath-ci-pixel-classifier-0.3.2.jar` and its GPL-3.0-or-later source
are available from the [CI Pixel Classifier v0.3.2 release](https://github.com/Cellular-Imaging-Amsterdam-UMC/qupath-ci-pixel-classifier/releases/tag/v0.3.2).

Useful maintenance commands:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools\CheckExtensionCatalog.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools\BuildManifest.ps1
```

## Verification checklist

- In QuPath: Edit > Preferences …
  - Check that “User path” points to `.../QuPathExtensions`
  - Check that “Scripts path” points to `.../QuPathSharedScripts`
  - Cellpose and Spotiflow Python paths: both should point to `.../PythonEnvs\qupathenv\python.exe`
- Tools > Cellpose/StarDist should discover the local model folders (if not, see Troubleshooting)
- OMERO: Extensions > Manage extensions should list OMERO as installed from the local cached catalog
- Optional GPU: Run the quick check command above and confirm “CUDA available: True”

## Using local models

- StarDist models: place or keep them in `stardist_models/`
- Cellpose models: place or keep them in `cellpose_models/`
- InstanSeg models: place or keep extracted BioImage.IO model folders in `instanseg_models/`
- Spotiflow models/cache: place or keep Spotiflow pretrained model zips and extracted folders in `spotiflow_models/`
  (`SPOTIFLOW_LOCAL_MODELS_PATH` is used by scripts; `SPOTIFLOW_CACHE_DIR` is used by the Spotiflow Python package.)

These locations are pre-wired by the launcher using environment variables so QuPath and related tools can find them.

## Troubleshooting

- QuPath doesn’t start or the launcher can’t find QuPath
  - Ensure the folder is exactly `QuPath-v0.7.0-Windows` and sits directly in this repository folder
  - You should have `QuPath-v0.7.0-Windows\QuPath-0.7.0.exe`

- Cellpose/Spotiflow not detected in QuPath
  - Verify the Python exe exists at `PythonEnvs\qupathenv\python.exe`
  - If you created the env elsewhere, re-create it using `PythonEnvs\install.cmd` or update the paths in `QuPathPrefs/QuPathPlus.xml` and re-run the launcher
  - Use a prompt where mamba, micromamba, conda, uv, or Python 3.12 is available

- Models aren’t listed
  - Check that `stardist_models/`, `cellpose_models/`, `instanseg_models/`, and `spotiflow_models/` exist and contain the expected model folders/files
  - Close and re-open QuPath after adding models

- OMERO extension missing
  - Run `RunDiagnostics.cmd /quick`
  - Check that `QuPathExtensions\extensions\catalogs\QuPath catalog\QuPath OMERO extension\v0.2.4` exists
  - If it was removed, reinstall it via Extensions > Manage extensions and restart QuPath

- Windows SmartScreen / antivirus warnings
  - Click “More info” > “Run anyway” if you trust QuPath; alternatively, unblock the downloaded zip before extracting (Right-click zip > Properties > Unblock)

## References

### Project links

- QuPath: [qupath.github.io](https://qupath.github.io/) (Docs & downloads), source: [github.com/qupath/qupath](https://github.com/qupath/qupath)
- StarDist: [github.com/stardist/stardist](https://github.com/stardist/stardist) (Models and documentation)
- Cellpose: [cellpose.org](https://www.cellpose.org/) (Project site), source: [github.com/MouseLand/cellpose](https://github.com/MouseLand/cellpose)
- Spotiflow: [github.com/weigertlab/spotiflow](https://github.com/weigertlab/spotiflow)
- OMERO for QuPath: [QuPath docs on OMERO](https://qupath.readthedocs.io/en/stable/docs/intro/extensions.html#omero) and OMERO project: [openmicroscopy.org/omero](https://www.openmicroscopy.org/omero/)

### Citations

- Bankhead, P., Loughrey, M. B., Fernández, J. A., Dombrowski, Y., McArt, D. G., Dunne, P. D., et al. QuPath: Open source software for digital pathology image analysis. Scientific Reports, 7, 16878 (2017). [https://doi.org/10.1038/s41598-017-17204-5](https://doi.org/10.1038/s41598-017-17204-5)

- Schmidt, U., Weigert, M., Broaddus, C., & Myers, G. Cell detection with star-convex polygons. In: Medical Image Computing and Computer-Assisted Intervention – MICCAI 2018. Springer, Cham (2018). [https://doi.org/10.1007/978-3-030-00934-2_30](https://doi.org/10.1007/978-3-030-00934-2_30)

- Weigert, M., Schmidt, U., Haase, R., Sugawara, K., & Myers, G. Star-convex polyhedra for 3D object detection and segmentation in microscopy. In: Computer Vision – ECCV Workshops (2020). [https://doi.org/10.1007/978-3-030-59725-2_3](https://doi.org/10.1007/978-3-030-59725-2_3)

- Stringer, C., Wang, T., Michaelos, M., & Pachitariu, M. Cellpose: a generalist algorithm for cellular segmentation. Nature Methods, 18, 100–106 (2021). [https://doi.org/10.1038/s41592-020-01018-x](https://doi.org/10.1038/s41592-020-01018-x)

- Pachitariu, M., & Stringer, C. Cellpose 2.0: how to train your own models. Nature Methods, 19, 1634–1641 (2022). [https://doi.org/10.1038/s41592-022-01663-4](https://doi.org/10.1038/s41592-022-01663-4)

- Dominguez Mantes, A., Herrera, A., Khven, I., Schlaeppi, A., Kyriacou, E., Tsissios, G., et al. Spotiflow: accurate and efficient spot detection for fluorescence microscopy with stereographic flow regression. Nature Methods (2025). [https://doi.org/10.1038/s41592-025-02662-x](https://doi.org/10.1038/s41592-025-02662-x)

- Allan, C., Burel, J.-M., Moore, J., Blackburn, C., Linkert, M., Loynton, S., et al. OMERO: flexible, model-driven data management for experimental biology. Nature Methods, 9, 245–253 (2012). [https://doi.org/10.1038/nmeth.1896](https://doi.org/10.1038/nmeth.1896)

## Updating or customizing

- QuPath version: If you use a different QuPath version, update paths in `RunQuPath7.0.cmd` accordingly
- Python: If you need different package versions, adjust `PythonEnvs\requirements-cuda.txt` or `PythonEnvs\requirements-cpu.txt` and recreate the env
- Extensions: Put .jar files under `QuPathExtensions\extensions\`
- Scripts: Put custom scripts under `QuPathSharedScripts\`
- Release zip: `createzip\createzip.ps1` refreshes `manifest.json` and includes root docs, diagnostics, tools, scripts, models, extensions, and the Python environment
- Self-extracting release: `createzip\createsfx.ps1` builds `QuPath7-StandAlone_self_extracting_<timestamp>.exe`; when run, the user chooses a destination folder and the distro extracts as `QuPath7-StandAlone` inside it
- SFX tooling: install 7-Zip with `7z.exe` and `7z.sfx`, or place both files under `tools\7zip`

## License and third‑party notices

- This repository’s code, scripts, and documentation are licensed under the [MIT License](./LICENSE).

Have fun exploring QuPath! If anything here is unclear or breaks on your system, feel free to open an issue or reach out.
