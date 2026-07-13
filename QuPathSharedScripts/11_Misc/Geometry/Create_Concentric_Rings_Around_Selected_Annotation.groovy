/*************************************************************
 * Create concentric ring annotations around one selected annotation.
 *
 * Inspired by Pete Bankhead's QuPath concentric-rings gist, rewritten here as a
 * standalone QuPath 0.7 helper.
 *************************************************************/

import qupath.lib.gui.dialogs.Dialogs as GuiDialogs
import qupath.lib.objects.PathObjects
import qupath.lib.roi.GeometryTools

int NUMBER_OF_RINGS = 5
double RING_WIDTH_MICRONS = 100.0
String RING_CLASS_PREFIX = "Ring"

def server = getCurrentServer()
if (server == null) {
    GuiDialogs.showErrorMessage("Concentric rings", "No image is open.")
    return
}

def selectedAnnotations = getSelectedObjects().findAll { it.isAnnotation() && it.hasROI() && it.getROI().isArea() }
if (selectedAnnotations.size() != 1) {
    GuiDialogs.showErrorMessage("Concentric rings", "Select exactly one area annotation.")
    return
}

def cal = server.getPixelCalibration()
double pixelSize = cal?.getAveragedPixelSizeMicrons() ?: Double.NaN
if (Double.isNaN(pixelSize) || pixelSize <= 0) {
    GuiDialogs.showErrorMessage("Concentric rings", "The image has no valid averaged pixel size calibration.")
    return
}

def annotation = selectedAnnotations[0]
def baseGeometry = annotation.getROI().getGeometry()
def plane = annotation.getROI().getImagePlane()
double ringWidthPixels = RING_WIDTH_MICRONS / pixelSize

def rings = []
def previous = baseGeometry
(1..NUMBER_OF_RINGS).each { i ->
    def expanded = baseGeometry.buffer(ringWidthPixels * i)
    def ringGeometry = expanded.difference(previous)
    if (!ringGeometry.isEmpty()) {
        def ringRoi = GeometryTools.geometryToROI(ringGeometry, plane)
        def ring = PathObjects.createAnnotationObject(ringRoi, getPathClass("${RING_CLASS_PREFIX} ${i}"))
        ring.setName("${RING_CLASS_PREFIX} ${i}: ${i * RING_WIDTH_MICRONS} um")
        rings << ring
    }
    previous = expanded
}

addObjects(rings)
fireHierarchyUpdate()
GuiDialogs.showInfoNotification("Concentric rings", "Created ${rings.size()} ring annotations.")
println "Created ${rings.size()} ring annotations."
