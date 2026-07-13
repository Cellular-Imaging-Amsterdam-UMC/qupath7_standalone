# Export Scripts

These scripts wrap QuPath 0.7's documented export APIs for common handoff and
machine-learning workflows.

- `Export_Current_Image_Tiles.groovy` exports image tiles from the current image
  to `exports/tiles/<image>/`.
- `Export_Current_Image_Tiles_With_Annotation_Masks.groovy` exports image tiles
  plus labeled annotation masks to `exports/tiles_with_masks/<image>/`.
- `Export_Selected_Region_Image.groovy` exports the selected ROI as an image to
  `exports/regions/`.
- `Export_Current_Viewer_Rendered_Snapshot.groovy` exports the current QuPath
  viewer, including visible overlays, to `exports/snapshots/`.

Sources/references:

- QuPath 0.7 documentation, "Exporting images":
  https://qupath.readthedocs.io/en/stable/docs/advanced/exporting_images.html
- QuPath 0.7 documentation, "Exporting annotations":
  https://qupath.readthedocs.io/en/stable/docs/advanced/exporting_annotations.html
- QuPath TileExporter Javadocs:
  https://qupath.github.io/javadoc/docs/qupath/lib/images/writers/TileExporter.html
