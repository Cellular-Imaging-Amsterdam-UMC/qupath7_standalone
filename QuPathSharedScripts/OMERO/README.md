# OMERO Scripts and References

This folder intentionally does not bundle the BIOP OMERO Fiji scripts directly.
They are useful, but they are written for Fiji/ImageJ with the
`simple-omero-client` API and SciJava script parameters, not for QuPath's script
runtime.

Useful OMERO resources:

- QuPath 0.7 OMERO documentation:
  https://qupath.readthedocs.io/en/stable/docs/advanced/omero.html
- QuPath OMERO extension repository:
  https://github.com/qupath/qupath-extension-omero
- BIOP OMERO scripts for Fiji/ImageJ workflows:
  https://github.com/BIOP/OMERO-scripts

In QuPath, OMERO-specific sample scripts are available from:

`Extensions > OMERO > Sample scripts`

The BIOP scripts are still worth knowing about for OMERO administration and
Fiji-based workflows, especially downloading images from OMERO containers,
listing image/container hierarchy, transferring annotations between OMERO
images, and managing tags or key-value pairs.
