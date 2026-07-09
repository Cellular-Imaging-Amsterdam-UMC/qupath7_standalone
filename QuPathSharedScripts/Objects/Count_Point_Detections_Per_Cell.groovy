/*************************************************************
 * Count point-like detections, such as Spotiflow spots, inside each cell.
 *
 * Measurements are added per cell:
 *   Points: <class>
 *
 * Resolve the hierarchy before running if spots are not already children of
 * cells or tissue annotations.
 *************************************************************/

import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.index.strtree.STRtree
import qupath.lib.gui.dialogs.Dialogs as GuiDialogs

String MEASUREMENT_PREFIX = "Points"
boolean INCLUDE_UNCLASSIFIED_POINTS = true

def imageData = getCurrentImageData()
if (imageData == null) {
    GuiDialogs.showErrorMessage("Point counts", "No image is open.")
    return
}

def hierarchy = imageData.getHierarchy()
def allObjects = hierarchy.getFlattenedObjectList(null)
def cells = allObjects.findAll { it.hasROI() && it.isCell() }
def points = allObjects.findAll { obj ->
    obj.hasROI() &&
            obj.isDetection() &&
            !obj.isCell() &&
            obj.getROI().getClass().getSimpleName().toLowerCase().contains("point") &&
            (INCLUDE_UNCLASSIFIED_POINTS || obj.getPathClass() != null)
}

if (cells.isEmpty()) {
    GuiDialogs.showErrorMessage("Point counts", "No cells found.")
    return
}
if (points.isEmpty()) {
    GuiDialogs.showErrorMessage("Point counts", "No point detections found.")
    return
}

def tree = new STRtree()
def cellGeometries = [:]
cells.each { cell ->
    def geometry = cell.getROI().getGeometry()
    cellGeometries[cell] = geometry
    tree.insert(geometry.getEnvelopeInternal(), cell)
}
tree.build()

def pointClasses = points.collect { it.getPathClass()?.toString() ?: "Unclassified" }.unique().sort()
cells.each { cell ->
    pointClasses.each { cls ->
        cell.getMeasurementList().put("${MEASUREMENT_PREFIX}: ${cls}", 0)
    }
}

int assigned = 0
points.each { pointObject ->
    def roi = pointObject.getROI()
    def pointClass = pointObject.getPathClass()?.toString() ?: "Unclassified"
    def point = cellGeometries.values().iterator().next().getFactory()
            .createPoint(new Coordinate(roi.getCentroidX(), roi.getCentroidY()))
    def candidates = tree.query(point.getEnvelopeInternal())
    def parentCell = candidates.find { cell ->
        cellGeometries[cell].covers(point)
    }
    if (parentCell != null) {
        def name = "${MEASUREMENT_PREFIX}: ${pointClass}"
        def measurements = parentCell.getMeasurementList()
        measurements.put(name, (measurements.get(name) ?: 0) + 1)
        pointObject.getMetadata().put("Assigned cell ID", parentCell.getID().toString())
        assigned++
    }
}

fireHierarchyUpdate()
GuiDialogs.showInfoNotification("Point counts", "Assigned ${assigned} of ${points.size()} point detections.")
println "Assigned ${assigned} of ${points.size()} point detections to ${cells.size()} cells."
