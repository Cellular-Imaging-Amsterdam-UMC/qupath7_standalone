# QuPath Course – Portable QuPath 0.6.0 (Windows)

This repository contains a portable setup to run QuPath 0.6.0 with local StarDist/Cellpose models and optional Spotiflow support, without installing anything system-wide. You unzip QuPath into this folder, create a small Python environment for Cellpose and Spotiflow, optionally add the OMERO extension, and start QuPath via the provided launcher.

## What you’ll get

- A self-contained QuPath workspace you can copy to a USB drive or share with others
- Pre-wired local model folders for StarDist and Cellpose
- A one-click launcher (`RunQuPath6.0.cmd`) that imports prefs and starts QuPath
- Optional Spotiflow support via the same Python environment

## Requirements

- Windows 10/11
- A recent Miniconda/Anaconda installation (for the Python environment)
- Permissions to run unsigned apps (you may need to “Allow” in Windows SmartScreen)

## Folder overview (important parts)

- `QuPath-v0.6.0-Windows/` — QuPath app (you download this; see below)
- `RunQuPath6.0.cmd` — the launcher (imports prefs, then starts QuPath)
- `QuPathPrefs/` — preset preferences and bootstrap script
  - `BootstrapAndImportPrefs.groovy` — imports `QuPathPlus.xml` on first run
  - `QuPathPlus.xml` — presets paths (extensions, scripts, Python paths, etc.)
- `QuPathExtensions/` — your user extensions folder (QuPath will look here)
  - `extensions/` — place .jar extensions here (OMERO is installed via the manager)
- `QuPathSharedScripts/` — shared scripts the launcher points QuPath to
- `stardist_models/` — local StarDist models folder
- `cellpose_models/` — local Cellpose models folder
- `instanseg_models/` — local InstanSeg model folders
- `spotiflow_models/` — local Spotiflow model cache folder
- `PythonEnvs/` — where the portable Python environment lives

## Quick setup (5–10 minutes)

### Step 1 — Download QuPath 0.6.0 (Windows)

- Get the official zip from the QuPath GitHub releases: [QuPath-v0.6.0-Windows.zip](https://github.com/qupath/qupath/releases/download/v0.6.0/QuPath-v0.6.0-Windows.zip)
- Unzip it and place the resulting folder `QuPath-v0.6.0-Windows` directly inside this `QuPath-Course` folder, so you end up with:
  `QuPath-Course/QuPath-v0.6.0-Windows/QuPath-0.6.0.exe`

### Step 2 — Create the Python environment for Cellpose + Spotiflow

- Open “Anaconda Prompt” (or a cmd where conda is available)
- Replace <PATH_TO_COURSE> with the full path to this folder. Example: `C:\QuPath-Course`

```cmd
set QCOURSE=<PATH_TO_COURSE>
conda create -y -p "%QCOURSE%\PythonEnvs\cellpose3_spotiflow" python=3.11
conda activate "%QCOURSE%\PythonEnvs\cellpose3_spotiflow"
pip install "cellpose[gui]==3.1.1.2"
pip install spotiflow
```

Notes

- These commands mirror `PythonEnvs\install.txt` and create a portable, path-pinned environment under `PythonEnvs/cellpose3_spotiflow`.
- The provided prefs file (`QuPathPrefs/QuPathPlus.xml`) expects the Python executable at `PythonEnvs\cellpose3_spotiflow\python.exe` relative to this folder.

Optional: NVIDIA GPU acceleration (Windows)

If your PC has an NVIDIA GPU and you want faster inference/training, install a CUDA-enabled PyTorch into the same environment before using Cellpose/Spotiflow. Always follow the instructions from the official PyTorch site for your CUDA/driver version:

- PyTorch install selector: [pytorch.org/get-started/locally](https://pytorch.org/get-started/locally/)

Example workflow (adjust the PyTorch command per the website):

```cmd
set QCOURSE=<PATH_TO_COURSE>
conda activate "%QCOURSE%\PythonEnvs\cellpose3_spotiflow"

REM Install CUDA-enabled PyTorch per your system (example below uses the PyTorch-provided index URL)
REM Replace the URL with the one recommended by the PyTorch selector for your CUDA version
pip install torch torchvision torchaudio --index-url https://download.pytorch.org/whl/cu121

REM (Re)install user packages afterwards if needed
pip install "cellpose[gui]==3.1.1.2"
pip install spotiflow

REM Quick check
"%QCOURSE%\PythonEnvs\cellpose3_spotiflow\python.exe" -c "import torch; print('CUDA available:', torch.cuda.is_available()); print('CUDA version:', getattr(torch.version, 'cuda', None)); print('GPU count:', torch.cuda.device_count())"
```

Notes for GPU

- Ensure you have recent NVIDIA drivers installed.
- The exact wheel you install depends on your CUDA version; always use the PyTorch website to pick the correct command.
- Keeping the same environment path means you do not need to change any QuPath preferences.

### Step 3 — Start QuPath from this folder

- Double-click `RunQuPath6.0.cmd` (or run it from cmd):

```cmd
"RunQuPath6.0.cmd"
```

What the launcher does

- Sets `QUPATH_BASE` to this folder and environment variables for local model paths:
  - `STARDIST_LOCAL_MODELS_PATH` -> `stardist_models`
  - `CELLPOSE_LOCAL_MODELS_PATH` -> `cellpose_models`
  - `INSTANSEG_LOCAL_MODELS_PATH` -> `instanseg_models`
  - `SPOTIFLOW_LOCAL_MODELS_PATH` -> `spotiflow_models`
  - `SPOTIFLOW_CACHE_DIR` -> `spotiflow_models`
- Runs QuPath console once to import `QuPathPrefs/QuPathPlus.xml` via the bootstrap script
- Starts the QuPath 0.6.0 GUI

### Step 4 — Add the OMERO extension (manually in QuPath)

- Open QuPath 0.6.0
- Go to Extensions > Manage extensions
- Search for “OMERO” and click Install
- Restart QuPath when prompted

## Verification checklist

- In QuPath: Edit > Preferences …
  - Check that “User path” points to `.../QuPathExtensions`
  - Check that “Scripts path” points to `.../QuPathSharedScripts`
  - Cellpose and Spotiflow Python paths: both should point to `.../PythonEnvs/cellpose3_spotiflow/python.exe`
- Tools > Cellpose/StarDist should discover the local model folders (if not, see Troubleshooting)
- OMERO: Extensions > Manage extensions should list the installed OMERO extension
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
  - Ensure the folder is exactly `QuPath-v0.6.0-Windows` and sits directly in this `QuPath-Course` folder
  - You should have `QuPath-v0.6.0-Windows\QuPath-0.6.0.exe`

- Cellpose/Spotiflow not detected in QuPath
  - Verify the Python exe exists at `PythonEnvs\cellpose3_spotiflow\python.exe`
  - If you created the env elsewhere, re-create it using the exact path above or update the paths in `QuPathPrefs/QuPathPlus.xml` and re-run the launcher
  - Use an Anaconda Prompt to run the conda commands; ensure they complete without errors

- Models aren’t listed
  - Check that `stardist_models/`, `cellpose_models/`, `instanseg_models/`, and `spotiflow_models/` exist and contain the expected model folders/files
  - Close and re-open QuPath after adding models

- OMERO extension missing
  - Install it via Extensions > Manage extensions (search “OMERO”) and restart QuPath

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

- QuPath version: If you use a different QuPath version, update paths in `RunQuPath6.0.cmd` accordingly
- Python: If you need different package versions, adjust `PythonEnvs\install.txt` and recreate the env
- Extensions: Put .jar files under `QuPathExtensions\extensions\`
- Scripts: Put custom scripts under `QuPathSharedScripts\`

## License and third‑party notices

- This repository’s code, scripts, and documentation are licensed under the [MIT License](./LICENSE).

Have fun exploring QuPath! If anything here is unclear or breaks on your system, feel free to open an issue or reach out.
