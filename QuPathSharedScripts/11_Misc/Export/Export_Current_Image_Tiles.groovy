/*************************************************************
 * Export image tiles from the current image.
 *
 * Output:
 *   <project>/exports/tiles/<image>/
 *
 * Useful for downstream image analysis, ML patch review, or sharing smaller
 * crops from very large whole-slide images.
 *************************************************************/

import qupath.lib.gui.dialogs.Dialogs as GuiDialogs
import qupath.lib.images.writers.TileExporter

double REQUESTED_PIXEL_SIZE_MICRONS = 2.0
double FALLBACK_DOWNSAMPLE = 4.0
int TILE_SIZE = 512
int OVERLAP = 64
boolean ANNOTATED_TILES_ONLY = true
boolean INCLUDE_PARTIAL_TILES = true
String IMAGE_EXTENSION = ".tif"

def imageData = getCurrentImageData()
if (imageData == null) {
    GuiDialogs.showErrorMessage("Tile export", "No image is open.")
    return
}

def project = getProject()
if (project == null || project.getBaseDirectory() == null) {
    GuiDialogs.showErrorMessage("Tile export", "Open this image from a saved project first.")
    return
}

def baseDirObj = project.getBaseDirectory()
File baseDir = baseDirObj instanceof java.nio.file.Path ? baseDirObj.toFile() : new File(baseDirObj.toString())

def safeName = { String s ->
    s.replaceAll('[:<>"/\\\\|?*]', '_').replaceAll('\\s+', '_')
}

def server = imageData.getServer()
def pixelSize = server.getPixelCalibration()?.getAveragedPixelSizeMicrons()
double downsample = FALLBACK_DOWNSAMPLE
if (pixelSize != null && pixelSize > 0 && !Double.isNaN(pixelSize) && !Double.isInfinite(pixelSize))
    downsample = REQUESTED_PIXEL_SIZE_MICRONS / pixelSize

def imageName = getProjectEntry()?.getImageName() ?: server.getMetadata().getName()
def outDir = new File(baseDir, "exports/tiles/${safeName(imageName)}")
outDir.mkdirs()

new TileExporter(imageData)
        .downsample(downsample)
        .tileSize(TILE_SIZE)
        .overlap(OVERLAP)
        .annotatedTilesOnly(ANNOTATED_TILES_ONLY)
        .includePartialTiles(INCLUDE_PARTIAL_TILES)
        .imageExtension(IMAGE_EXTENSION)
        .exportJson(true)
        .writeTiles(outDir.absolutePath)

GuiDialogs.showInfoNotification("Tile export", "Tiles written to ${outDir.name}")
println "Tile export complete: ${outDir.absolutePath}"
println "Downsample: ${downsample}"
