/*************************************************************
 * Add nearest-neighbor measurements for detections/cells.
 *
 * Measurements added:
 *   Nearest neighbor distance um
 *   Neighbors within <radius> um
 *************************************************************/

import qupath.lib.gui.dialogs.Dialogs as GuiDialogs

double RADIUS_MICRONS = 20.0
int WARN_IF_MORE_THAN_OBJECTS = 10000

def imageData = getCurrentImageData()
def server = getCurrentServer()
if (imageData == null || server == null) {
    GuiDialogs.showErrorMessage("Nearest neighbors", "No image is open.")
    return
}

def cal = server.getPixelCalibration()
double pixelWidth = cal?.getPixelWidthMicrons() ?: Double.NaN
double pixelHeight = cal?.getPixelHeightMicrons() ?: Double.NaN
if (Double.isNaN(pixelWidth) || Double.isNaN(pixelHeight) || pixelWidth <= 0 || pixelHeight <= 0) {
    GuiDialogs.showErrorMessage("Nearest neighbors", "The image has no valid pixel size calibration.")
    return
}

def objects = imageData.getHierarchy().getFlattenedObjectList(null).findAll { obj ->
    obj.hasROI() && (obj.isDetection() || obj.isCell())
}

if (objects.size() < 2) {
    GuiDialogs.showErrorMessage("Nearest neighbors", "At least two detections/cells are required.")
    return
}

if (objects.size() > WARN_IF_MORE_THAN_OBJECTS) {
    def ok = GuiDialogs.showConfirmDialog(
            "Nearest neighbors",
            "This will compare ${objects.size()} objects pairwise and may take a while. Continue?")
    if (!ok)
        return
}

def coords = objects.collect { obj ->
    def roi = obj.getROI()
    [object: obj, x: roi.getCentroidX() * pixelWidth, y: roi.getCentroidY() * pixelHeight]
}

def radius2 = RADIUS_MICRONS * RADIUS_MICRONS
coords.eachWithIndex { current, i ->
    double nearest2 = Double.POSITIVE_INFINITY
    int neighbors = 0
    coords.eachWithIndex { other, j ->
        if (i == j)
            return
        double dx = current.x - other.x
        double dy = current.y - other.y
        double d2 = dx * dx + dy * dy
        if (d2 < nearest2)
            nearest2 = d2
        if (d2 <= radius2)
            neighbors++
    }
    current.object.getMeasurementList().put("Nearest neighbor distance um", Math.sqrt(nearest2))
    current.object.getMeasurementList().put("Neighbors within ${RADIUS_MICRONS} um", neighbors)
}

fireHierarchyUpdate()
GuiDialogs.showInfoNotification("Nearest neighbors", "Updated ${objects.size()} objects.")
println "Nearest-neighbor measurements added to ${objects.size()} objects."
