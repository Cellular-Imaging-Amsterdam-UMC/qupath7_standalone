# GeoJSON Scripts

These scripts use QuPath 0.7's built-in GeoJSON export support.

- `Export_Current_Image_Objects_As_GeoJSON.groovy` exports annotations,
  detections, and cells from the current image to
  `exports/geojson/<image>_objects.geojson` in the project folder.

GeoJSON is recommended in the official QuPath documentation for exchanging
annotation shapes while preserving useful object properties.

Source/reference:

- QuPath 0.7 documentation, "Exporting annotations":
  https://qupath.readthedocs.io/en/stable/docs/advanced/exporting_annotations.html
