# Object Utility Scripts

These scripts provide small, reusable object-processing helpers inspired by
common BIOP QuPath workflows, but written here as standalone scripts for this
portable QuPath setup.

- `Convert_Detections_To_Annotations.groovy` converts detections/cells to
  annotations for export or training-data preparation.
- `Measure_Nearest_Neighbor_Distances.groovy` adds nearest-neighbor distance and
  neighbor-count measurements to detections/cells.
- `Measure_Distance_To_Selected_Annotation_Border.groovy` measures child
  detections/cells against the border of one selected annotation.
- `Count_Point_Detections_Per_Cell.groovy` counts point-like detections, such as
  Spotiflow spots, inside cells by point class.

References:

- BIOP `qupath-extension-biop` curated script collection:
  https://github.com/BIOP/qupath-extension-biop/tree/main/src/main/resources/biop-scripts
- BIOP `multiomics-image-analysis` workflow:
  https://github.com/BIOP/multiomics-image-analysis
