/*************************************************************
 * Write a project image sanity report to project/exports/project_image_sanity.csv.
 * The report is useful before sharing a project or running batch scripts.
 *************************************************************/

import qupath.lib.gui.QuPathGUI
import qupath.lib.gui.dialogs.Dialogs as GuiDialogs

def gui = QuPathGUI.getInstance()
def project = gui == null ? null : gui.getProject()
if (project == null) {
    GuiDialogs.showErrorMessage("Project sanity", "No project is open.")
    return
}

def baseDir = project.getBaseDirectory()
if (baseDir == null) {
    GuiDialogs.showErrorMessage("Project sanity", "The project has no base directory.")
    return
}

def outDir = new File(baseDir, "exports")
outDir.mkdirs()
def outFile = new File(outDir, "project_image_sanity.csv")

def csv = { value ->
    if (value == null)
        return ""
    def s = value.toString()
    if (s.contains('"') || s.contains(',') || s.contains('\n') || s.contains('\r'))
        return '"' + s.replace('"', '""') + '"'
    return s
}

def headers = ["image", "status", "width", "height", "channels", "pixelWidthMicrons", "pixelHeightMicrons", "annotations", "detections", "message"]
def rows = []

project.getImageList().each { entry ->
    try {
        def imageData = entry.readImageData()
        try {
            def server = imageData.getServer()
            def cal = server.getPixelCalibration()
            def hierarchy = imageData.getHierarchy()
            rows << [
                entry.getImageName(),
                "PASS",
                server.getWidth(),
                server.getHeight(),
                server.nChannels(),
                cal?.getPixelWidthMicrons() ?: "",
                cal?.getPixelHeightMicrons() ?: "",
                hierarchy.getAnnotationObjects().size(),
                hierarchy.getDetectionObjects().size(),
                ""
            ]
        } finally {
            imageData?.getServer()?.close()
        }
    } catch (Throwable t) {
        rows << [entry.getImageName(), "FAIL", "", "", "", "", "", "", "", "${t.getClass().getSimpleName()}: ${t.getMessage()}"]
    }
}

outFile.withPrintWriter("UTF-8") { pw ->
    pw.println(headers.collect(csv).join(","))
    rows.each { pw.println(it.collect(csv).join(",")) }
}

def failures = rows.count { it[1] == "FAIL" }
if (failures)
    GuiDialogs.showErrorMessage("Project sanity", "Report written with ${failures} failing image(s): ${outFile.name}")
else
    GuiDialogs.showInfoNotification("Project sanity", "All images passed. Report: ${outFile.name}")

println "Project sanity report: ${outFile.absolutePath}"
