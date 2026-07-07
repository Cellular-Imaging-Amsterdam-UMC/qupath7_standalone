/*************************************************************
 * Export annotations, detections, and cells from every image in the project
 * to project/exports/project_measurements.csv.
 *************************************************************/

import qupath.lib.gui.QuPathGUI
import qupath.lib.gui.dialogs.Dialogs as GuiDialogs

def gui = QuPathGUI.getInstance()
def project = gui == null ? null : gui.getProject()
if (project == null) {
    GuiDialogs.showErrorMessage("Export measurements", "No project is open.")
    return
}

def baseDir = project.getBaseDirectory()
if (baseDir == null) {
    GuiDialogs.showErrorMessage("Export measurements", "The project has no base directory.")
    return
}

def outDir = new File(baseDir, "exports")
outDir.mkdirs()
def outFile = new File(outDir, "project_measurements.csv")

def csv = { value ->
    if (value == null)
        return ""
    def s = value.toString()
    if (s.contains('"') || s.contains(',') || s.contains('\n') || s.contains('\r'))
        return '"' + s.replace('"', '""') + '"'
    return s
}

def rows = []
def measurementNames = new TreeSet<String>()

project.getImageList().each { entry ->
    def imageData = entry.readImageData()
    try {
        def objects = imageData.getHierarchy().getFlattenedObjectList(null).findAll {
            it.isAnnotation() || it.isDetection() || it.isCell()
        }
        objects.eachWithIndex { obj, index ->
            def names = obj.getMeasurementList()?.getNames() ?: []
            measurementNames.addAll(names)
            def roi = obj.getROI()
            rows << [
                image: entry.getImageName(),
                objectIndex: index,
                objectType: obj.isAnnotation() ? "annotation" : (obj.isCell() ? "cell" : "detection"),
                pathClass: obj.getPathClass()?.toString() ?: "",
                centroidX: roi == null ? "" : roi.getCentroidX(),
                centroidY: roi == null ? "" : roi.getCentroidY(),
                boundsX: roi == null ? "" : roi.getBoundsX(),
                boundsY: roi == null ? "" : roi.getBoundsY(),
                boundsWidth: roi == null ? "" : roi.getBoundsWidth(),
                boundsHeight: roi == null ? "" : roi.getBoundsHeight(),
                measurements: names.collectEntries { n -> [(n): obj.getMeasurementList().get(n)] }
            ]
        }
    } finally {
        imageData?.getServer()?.close()
    }
}

def headers = ["image", "objectIndex", "objectType", "pathClass", "centroidX", "centroidY", "boundsX", "boundsY", "boundsWidth", "boundsHeight"] + measurementNames.toList()
outFile.withPrintWriter("UTF-8") { pw ->
    pw.println(headers.collect(csv).join(","))
    rows.each { row ->
        def values = headers.collect { h ->
            if (row.containsKey(h))
                return row[h]
            return row.measurements[h]
        }
        pw.println(values.collect(csv).join(","))
    }
}

GuiDialogs.showInfoNotification("Export measurements", "Exported ${rows.size()} objects to ${outFile.name}")
println "Exported ${rows.size()} objects to ${outFile.absolutePath}"
