# QuPath Shared Scripts

These scripts are available from QuPath because `RunQuPath7.0.cmd` points the
QuPath scripts path to this folder.

## Setup and diagnostics

- `00_CheckStandaloneSetup.groovy` checks the portable paths, model folders,
  Python path, and core extension jars from inside QuPath.

## Segmentation and training

- `Cellpose.groovy` runs bundled Cellpose models on selected parent objects.
- `Cellpose_custom_model.groovy` runs a project-trained Cellpose model.
- `Stardist.groovy` runs StarDist nucleus detection.
- `Spotiflow.groovy` runs Spotiflow spot detection.
- `LipidDetectionV4.groovy` is the lipid-detection workflow script.
- `Train_cellpose_custom_model.groovy` trains a Cellpose model from project data.
- `Train_Spotiflow.groovy` exports Spotiflow training patches and can start training.

## Project utility scripts

- `10_ExportProjectMeasurements.groovy` writes all project object measurements to
  `exports/project_measurements.csv` in the project folder.
- `11_ExportObjectSummary.groovy` writes annotation/detection ROI summaries for
  the current image to `exports/<image>_objects.csv`.
- `12_ProjectImageSanityCheck.groovy` writes image dimensions, channel counts,
  calibration, object counts, and load failures to
  `exports/project_image_sanity.csv`.
- `13_InitializeCommonClasses.groovy` replaces the QuPath user PathClass list
  with common classes used by the bundled workflows after confirmation.

Run export and sanity scripts from a saved QuPath project so they have a stable
project folder for outputs.
