/*************************************************************
 * Export the currently selected ROI as an image region.
 *
 * Output:
 *   <project>/exports/regions/<image>_selected_region.tif
 *************************************************************/

import qupath.lib.gui.dialogs.Dialogs as GuiDialogs
import qupath.lib.regions.RegionRequest

double DOWNSAMPLE = 1.0
String IMAGE_EXTENSION = ".tif"

def imageData = getCurrentImageData()
def server = getCurrentServer()
def roi = getSelectedROI()

if (imageData == null || server == null) {
    GuiDialogs.showErrorMessage("Region export", "No image is open.")
    return
}
if (roi == null) {
    GuiDialogs.showErrorMessage("Region export", "Select one annotation or ROI first.")
    return
}

def project = getProject()
if (project == null || project.getBaseDirectory() == null) {
    GuiDialogs.showErrorMessage("Region export", "Open this image from a saved project first.")
    return
}

def baseDirObj = project.getBaseDirectory()
File baseDir = baseDirObj instanceof java.nio.file.Path ? baseDirObj.toFile() : new File(baseDirObj.toString())

def safeName = { String s ->
    s.replaceAll('[:<>"/\\\\|?*]', '_').replaceAll('\\s+', '_')
}

def imageName = getProjectEntry()?.getImageName() ?: server.getMetadata().getName()
def outDir = new File(baseDir, "exports/regions")
outDir.mkdirs()

def outFile = new File(outDir, "${safeName(imageName)}_selected_region${IMAGE_EXTENSION}")
def request = RegionRequest.createInstance(server.getPath(), DOWNSAMPLE, roi)
writeImageRegion(server, request, outFile.absolutePath)

GuiDialogs.showInfoNotification("Region export", "Selected region written to ${outFile.name}")
println "Selected region export complete: ${outFile.absolutePath}"
