/*************************************************************
 * Measure distance from detections/cells to the selected annotation border.
 *
 * Select one annotation before running. Child detections/cells are measured.
 * Distances are reported in microns when pixel calibration is available.
 *************************************************************/

import org.locationtech.jts.geom.Coordinate
import qupath.lib.gui.dialogs.Dialogs as GuiDialogs

String MEASUREMENT_NAME = "Distance to selected annotation border um"

def imageData = getCurrentImageData()
def server = getCurrentServer()
if (imageData == null || server == null) {
    GuiDialogs.showErrorMessage("Border distance", "No image is open.")
    return
}

def selectedAnnotations = getSelectedObjects().findAll { it.isAnnotation() && it.hasROI() }
if (selectedAnnotations.size() != 1) {
    GuiDialogs.showErrorMessage("Border distance", "Select exactly one annotation.")
    return
}

def cal = server.getPixelCalibration()
double pixelSize = cal?.getAveragedPixelSizeMicrons() ?: Double.NaN
if (Double.isNaN(pixelSize) || pixelSize <= 0) {
    GuiDialogs.showErrorMessage("Border distance", "The image has no valid averaged pixel size calibration.")
    return
}

def annotation = selectedAnnotations[0]
def annotationGeometry = annotation.getROI().getGeometry()
def boundary = annotationGeometry.getBoundary()
def geometryFactory = annotationGeometry.getFactory()

def objects = annotation.getChildObjects().findAll { obj ->
    obj.hasROI() && (obj.isDetection() || obj.isCell())
}

if (objects.isEmpty()) {
    GuiDialogs.showErrorMessage("Border distance", "The selected annotation has no child detections/cells.")
    return
}

objects.each { obj ->
    def roi = obj.getROI()
    def point = geometryFactory.createPoint(new Coordinate(roi.getCentroidX(), roi.getCentroidY()))
    double distanceMicrons = boundary.distance(point) * pixelSize
    obj.getMeasurementList().put(MEASUREMENT_NAME, distanceMicrons)
}

fireHierarchyUpdate()
GuiDialogs.showInfoNotification("Border distance", "Updated ${objects.size()} objects.")
println "Added '${MEASUREMENT_NAME}' to ${objects.size()} objects."
