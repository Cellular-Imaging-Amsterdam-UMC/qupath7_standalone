/*************************************************************
 * Export annotation/detection ROI summaries for the current image.
 *
 * Output: project/exports/<image>_objects.csv
 *************************************************************/

import qupath.lib.gui.QuPathGUI
import qupath.lib.gui.dialogs.Dialogs as GuiDialogs

def imageData = getCurrentImageData()
if (imageData == null) {
    GuiDialogs.showErrorMessage("Export objects", "No image is open.")
    return
}

def gui = QuPathGUI.getInstance()
def project = gui == null ? null : gui.getProject()
if (project == null || project.getBaseDirectory() == null) {
    GuiDialogs.showErrorMessage("Export objects", "Open this image from a saved project first.")
    return
}

def safeName = { String s -> s.replaceAll('[:<>"/\\\\|?*]', '_') }
def outDir = new File(project.getBaseDirectory(), "exports")
outDir.mkdirs()
def imageName = safeName(getProjectEntry()?.getImageName() ?: imageData.getServer().getMetadata().getName())
def outFile = new File(outDir, "${imageName}_objects.csv")

def csv = { value ->
    if (value == null)
        return ""
    def s = value.toString()
    if (s.contains('"') || s.contains(',') || s.contains('\n') || s.contains('\r'))
        return '"' + s.replace('"', '""') + '"'
    return s
}

def headers = ["objectType", "pathClass", "parentClass", "roiType", "centroidX", "centroidY", "boundsX", "boundsY", "boundsWidth", "boundsHeight", "areaPixels", "lengthPixels"]
def objects = imageData.getHierarchy().getFlattenedObjectList(null).findAll {
    it.isAnnotation() || it.isDetection() || it.isCell()
}

outFile.withPrintWriter("UTF-8") { pw ->
    pw.println(headers.collect(csv).join(","))
    objects.each { obj ->
        def roi = obj.getROI()
        def parent = obj.getParent()
        def values = [
            obj.isAnnotation() ? "annotation" : (obj.isCell() ? "cell" : "detection"),
            obj.getPathClass()?.toString() ?: "",
            parent?.getPathClass()?.toString() ?: "",
            roi?.getRoiName() ?: "",
            roi == null ? "" : roi.getCentroidX(),
            roi == null ? "" : roi.getCentroidY(),
            roi == null ? "" : roi.getBoundsX(),
            roi == null ? "" : roi.getBoundsY(),
            roi == null ? "" : roi.getBoundsWidth(),
            roi == null ? "" : roi.getBoundsHeight(),
            roi == null || !roi.isArea() ? "" : roi.getArea(),
            roi == null || !roi.isLine() ? "" : roi.getLength()
        ]
        pw.println(values.collect(csv).join(","))
    }
}

GuiDialogs.showInfoNotification("Export objects", "Exported ${objects.size()} objects to ${outFile.name}")
println "Exported ${objects.size()} objects to ${outFile.absolutePath}"
