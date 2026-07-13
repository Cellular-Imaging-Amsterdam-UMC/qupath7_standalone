/*************************************************************
 * Convert detections/cells in the current image to annotations.
 *
 * This is useful before exporting annotations as GeoJSON, masks, or training
 * data, because some exporters and downstream tools expect annotations rather
 * than detection objects.
 *************************************************************/

import qupath.lib.gui.dialogs.Dialogs as GuiDialogs
import qupath.lib.objects.PathObjects

boolean SELECTED_OBJECTS_ONLY = false
boolean REMOVE_ORIGINAL_DETECTIONS = false

def imageData = getCurrentImageData()
if (imageData == null) {
    GuiDialogs.showErrorMessage("Convert objects", "No image is open.")
    return
}

def sourceObjects = SELECTED_OBJECTS_ONLY ?
        getSelectedObjects() :
        imageData.getHierarchy().getFlattenedObjectList(null)

def detections = sourceObjects.findAll { obj ->
    obj.hasROI() && (obj.isDetection() || obj.isCell())
}

if (detections.isEmpty()) {
    GuiDialogs.showErrorMessage("Convert objects", "No detections or cells found to convert.")
    return
}

def annotations = detections.collect { obj ->
    def annotation = PathObjects.createAnnotationObject(obj.getROI(), obj.getPathClass())
    annotation.setName(obj.getName())
    annotation.getMetadata().putAll(obj.getMetadata())
    return annotation
}

if (REMOVE_ORIGINAL_DETECTIONS)
    removeObjects(detections, true)

addObjects(annotations)
fireHierarchyUpdate()

GuiDialogs.showInfoNotification("Convert objects", "Created ${annotations.size()} annotations.")
println "Created ${annotations.size()} annotations from detections/cells."
