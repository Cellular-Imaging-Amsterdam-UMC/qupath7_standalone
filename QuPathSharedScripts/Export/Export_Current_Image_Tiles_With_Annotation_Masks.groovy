/*************************************************************
 * Export image tiles plus annotation masks from the current image.
 *
 * Output:
 *   <project>/exports/tiles_with_masks/<image>/
 *     images/  original image tiles
 *     masks/   labeled annotation masks
 *     labels.csv
 *
 * Each annotation class gets an integer label. Unclassified annotations are
 * skipped so the label map is predictable.
 *************************************************************/

import qupath.lib.common.ColorTools
import qupath.lib.gui.dialogs.Dialogs as GuiDialogs
import qupath.lib.images.servers.LabeledImageServer
import qupath.lib.images.writers.TileExporter

double REQUESTED_PIXEL_SIZE_MICRONS = 2.0
double FALLBACK_DOWNSAMPLE = 4.0
int TILE_SIZE = 512
int OVERLAP = 64
boolean ANNOTATED_TILES_ONLY = true
boolean INCLUDE_PARTIAL_TILES = true
boolean MULTICHANNEL_BINARY_OUTPUT = false
String IMAGE_EXTENSION = ".tif"
String MASK_EXTENSION = ".png"

def imageData = getCurrentImageData()
if (imageData == null) {
    GuiDialogs.showErrorMessage("Mask tile export", "No image is open.")
    return
}

def project = getProject()
if (project == null || project.getBaseDirectory() == null) {
    GuiDialogs.showErrorMessage("Mask tile export", "Open this image from a saved project first.")
    return
}

def annotations = getAnnotationObjects().findAll { it.hasROI() && it.getPathClass() != null }
def classNames = annotations.collect { it.getPathClass().toString() }.unique().sort()
if (classNames.isEmpty()) {
    GuiDialogs.showErrorMessage("Mask tile export", "No classified annotations found.")
    return
}
if (classNames.size() > 255) {
    GuiDialogs.showErrorMessage("Mask tile export", "Too many annotation classes (${classNames.size()}); maximum is 255.")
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
def outDir = new File(baseDir, "exports/tiles_with_masks/${safeName(imageName)}")
outDir.mkdirs()

def labelBuilder = new LabeledImageServer.Builder(imageData)
        .backgroundLabel(0, ColorTools.WHITE)
        .downsample(downsample)
        .multichannelOutput(MULTICHANNEL_BINARY_OUTPUT)

classNames.eachWithIndex { name, i ->
    labelBuilder.addLabel(name, i + 1)
}
def labelServer = labelBuilder.build()

def labelFile = new File(outDir, "labels.csv")
labelFile.withPrintWriter("UTF-8") { pw ->
    pw.println("label,class")
    classNames.eachWithIndex { name, i ->
        pw.println("${i + 1},\"${name.replace('"', '""')}\"")
    }
}

new TileExporter(imageData)
        .downsample(downsample)
        .tileSize(TILE_SIZE)
        .overlap(OVERLAP)
        .annotatedTilesOnly(ANNOTATED_TILES_ONLY)
        .includePartialTiles(INCLUDE_PARTIAL_TILES)
        .imageExtension(IMAGE_EXTENSION)
        .imageSubDir("images")
        .labeledServer(labelServer)
        .labeledImageExtension(MASK_EXTENSION)
        .labeledImageSubDir("masks")
        .labeledImageId("_mask")
        .exportJson(true)
        .writeTiles(outDir.absolutePath)

GuiDialogs.showInfoNotification("Mask tile export", "Image tiles and masks written to ${outDir.name}")
println "Mask tile export complete: ${outDir.absolutePath}"
println "Labels: ${labelFile.absolutePath}"
println "Downsample: ${downsample}"
