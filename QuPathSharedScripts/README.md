# QuPath Shared Scripts

These scripts are available from QuPath because `RunQuPath7.0.cmd` points the
QuPath scripts path to this folder.

## Segmentation and training

- `Cellpose/` contains the standard Cellpose run and training scripts.
- `Export/` contains general export helpers for tiles, annotation masks, selected
  regions, and rendered viewer snapshots.
- `GeoJSON/` contains object export scripts for moving QuPath annotations,
  detections, and cells into downstream tools.
- `Multiomics/` contains notes linking to BIOP's complete multiomics QuPath
  workflow for Comet Images.
- `Objects/` contains reusable object conversion and spatial measurement
  helpers.
- `OMERO/` contains notes and links for OMERO-related scripts that should be run
  through QuPath's OMERO extension or Fiji/ImageJ rather than directly copied
  into this QuPath script folder.
- `Stardist/` contains the standard StarDist nucleus detection script.
- `Spotiflow/` contains the standard Spotiflow run and training scripts.
- `LipidDetectionV4.groovy` is the lipid-detection workflow script and is kept
  at the root for quick access.

## Test and utility scripts

- `00_test/` contains setup checks, export helpers, and utility scripts that are
  useful for validation or troubleshooting but are kept out of the main workflow
  list.
- `00_test/00_CheckStandaloneSetup.groovy` checks the portable paths, model
  folders, Python path, and core extension jars from inside QuPath.
- `00_test/10_ExportProjectMeasurements.groovy` writes all project object measurements to
  `exports/project_measurements.csv` in the project folder.
- `00_test/11_ExportObjectSummary.groovy` writes annotation/detection ROI
  summaries for the current image to `exports/<image>_objects.csv`.
- `00_test/12_ProjectImageSanityCheck.groovy` writes image dimensions, channel
  counts, calibration, object counts, and load failures to
  `exports/project_image_sanity.csv`.
- `00_test/13_InitializeCommonClasses.groovy` replaces the QuPath user
  PathClass list with common classes used by the bundled workflows after
  confirmation.

Run export and sanity scripts from a saved QuPath project so they have a stable
project folder for outputs.
