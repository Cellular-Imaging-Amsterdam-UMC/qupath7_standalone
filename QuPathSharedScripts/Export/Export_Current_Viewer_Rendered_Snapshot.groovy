/*************************************************************
 * Export the current viewer as a rendered PNG snapshot.
 *
 * Output:
 *   <project>/exports/snapshots/<image>_viewer.png
 *
 * This captures the current QuPath viewer appearance, including visible overlays.
 *************************************************************/

import qupath.lib.gui.dialogs.Dialogs as GuiDialogs

def viewer = getCurrentViewer()
def imageData = getCurrentImageData()

if (viewer == null || imageData == null) {
    GuiDialogs.showErrorMessage("Snapshot export", "No image viewer is active.")
    return
}

def project = getProject()
if (project == null || project.getBaseDirectory() == null) {
    GuiDialogs.showErrorMessage("Snapshot export", "Open this image from a saved project first.")
    return
}

def baseDirObj = project.getBaseDirectory()
File baseDir = baseDirObj instanceof java.nio.file.Path ? baseDirObj.toFile() : new File(baseDirObj.toString())

def safeName = { String s ->
    s.replaceAll('[:<>"/\\\\|?*]', '_').replaceAll('\\s+', '_')
}

def imageName = getProjectEntry()?.getImageName() ?: imageData.getServer().getMetadata().getName()
def outDir = new File(baseDir, "exports/snapshots")
outDir.mkdirs()

def outFile = new File(outDir, "${safeName(imageName)}_viewer.png")
writeRenderedImage(viewer, outFile.absolutePath)

GuiDialogs.showInfoNotification("Snapshot export", "Viewer snapshot written to ${outFile.name}")
println "Viewer snapshot export complete: ${outFile.absolutePath}"
