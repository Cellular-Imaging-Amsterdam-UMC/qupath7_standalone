# QuPath Test and Utility Scripts

These scripts are available from QuPath under the `00_test` submenu because the
launcher points QuPath to the parent `QuPathSharedScripts` folder.

- `00_CheckStandaloneSetup.groovy` checks portable paths, model folders, Python,
  and the bundled extension jars from inside QuPath.
- `10_ExportProjectMeasurements.groovy` exports all project object measurements
  to `exports/project_measurements.csv`.
- `11_ExportObjectSummary.groovy` exports annotation/detection/cell ROI summaries
  for the current image to `exports/<image>_objects.csv`.
- `12_ProjectImageSanityCheck.groovy` writes a project image sanity report to
  `exports/project_image_sanity.csv`.
- `13_InitializeCommonClasses.groovy` initializes common user PathClasses after
  confirmation.

Run export and sanity scripts from a saved QuPath project so their output folder
is stable.
