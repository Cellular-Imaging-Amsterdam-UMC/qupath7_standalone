/*************************************************************
 * Convert line/polyline annotations into narrow polygon annotations.
 *
 * This can make hand-drawn lines usable with exporters or area-based workflows.
 * Inspired by Pete Bankhead's polyline-to-polygon gist, rewritten for this
 * portable setup.
 *************************************************************/

import qupath.lib.gui.dialogs.Dialogs as GuiDialogs
import qupath.lib.objects.PathObjects
import qupath.lib.roi.GeometryTools

double LINE_WIDTH_MICRONS = 20.0
boolean SELECTED_OBJECTS_ONLY = true
boolean REMOVE_ORIGINAL_LINES = false

def server = getCurrentServer()
if (server == null) {
    GuiDialogs.showErrorMessage("Line conversion", "No image is open.")
    return
}

def cal = server.getPixelCalibration()
double pixelSize = cal?.getAveragedPixelSizeMicrons() ?: Double.NaN
if (Double.isNaN(pixelSize) || pixelSize <= 0) {
    GuiDialogs.showErrorMessage("Line conversion", "The image has no valid averaged pixel size calibration.")
    return
}

def source = SELECTED_OBJECTS_ONLY ? getSelectedObjects() : getAnnotationObjects()
def lineAnnotations = source.findAll { it.isAnnotation() && it.hasROI() && it.getROI().isLine() }
if (lineAnnotations.isEmpty()) {
    GuiDialogs.showErrorMessage("Line conversion", "No line/polyline annotations found.")
    return
}

double radiusPixels = (LINE_WIDTH_MICRONS / pixelSize) / 2.0
def polygons = lineAnnotations.collect { obj ->
    def geometry = obj.getROI().getGeometry().buffer(radiusPixels)
    def roi = GeometryTools.geometryToROI(geometry, obj.getROI().getImagePlane())
    def annotation = PathObjects.createAnnotationObject(roi, obj.getPathClass())
    annotation.setName((obj.getName() ?: "Line") + " polygon")
    annotation.getMetadata().putAll(obj.getMetadata())
    return annotation
}

if (REMOVE_ORIGINAL_LINES)
    removeObjects(lineAnnotations, true)

addObjects(polygons)
fireHierarchyUpdate()
GuiDialogs.showInfoNotification("Line conversion", "Created ${polygons.size()} polygon annotations.")
println "Created ${polygons.size()} polygon annotations from lines."
