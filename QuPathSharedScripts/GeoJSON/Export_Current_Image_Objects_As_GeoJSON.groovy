/*************************************************************
 * Export objects from the current image as GeoJSON.
 *
 * Output:
 *   <project>/exports/geojson/<image>_objects.geojson
 *
 * GeoJSON is QuPath's preferred shape exchange format and is useful for
 * downstream work in Python, PathML, Shapely, GIS-style tools, and other
 * software that can read polygon features.
 *************************************************************/

import qupath.lib.gui.dialogs.Dialogs as GuiDialogs

boolean EXPORT_ANNOTATIONS = true
boolean EXPORT_DETECTIONS = true
boolean EXPORT_CELLS = true
boolean SELECTED_OBJECTS_ONLY = false

def imageData = getCurrentImageData()
if (imageData == null) {
    GuiDialogs.showErrorMessage("GeoJSON export", "No image is open.")
    return
}

def project = getProject()
if (project == null || project.getBaseDirectory() == null) {
    GuiDialogs.showErrorMessage("GeoJSON export", "Open this image from a saved project first.")
    return
}

def baseDirObj = project.getBaseDirectory()
File baseDir = baseDirObj instanceof java.nio.file.Path ? baseDirObj.toFile() : new File(baseDirObj.toString())

def safeName = { String s ->
    s.replaceAll('[:<>"/\\\\|?*]', '_').replaceAll('\\s+', '_')
}

def sourceObjects = SELECTED_OBJECTS_ONLY ?
        getSelectedObjects() :
        imageData.getHierarchy().getFlattenedObjectList(null)

def objects = sourceObjects.findAll { obj ->
    (EXPORT_ANNOTATIONS && obj.isAnnotation()) ||
            (EXPORT_CELLS && obj.isCell()) ||
            (EXPORT_DETECTIONS && obj.isDetection() && !obj.isCell())
}

if (objects.isEmpty()) {
    def scope = SELECTED_OBJECTS_ONLY ? "selected" : "matching"
    GuiDialogs.showErrorMessage("GeoJSON export", "No ${scope} objects found to export.")
    return
}

def outDir = new File(baseDir, "exports/geojson")
outDir.mkdirs()

def imageName = getProjectEntry()?.getImageName() ?: imageData.getServer().getMetadata().getName()
def suffix = SELECTED_OBJECTS_ONLY ? "selected_objects" : "objects"
def outFile = new File(outDir, "${safeName(imageName)}_${suffix}.geojson")

exportObjectsToGeoJson(objects, outFile.absolutePath, "FEATURE_COLLECTION")

GuiDialogs.showInfoNotification("GeoJSON export", "Exported ${objects.size()} objects to ${outFile.name}")
println "Exported ${objects.size()} objects to ${outFile.absolutePath}"
