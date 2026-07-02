/*************************************************************
 * Cellpose cells + Cellpose nuclei + Spotiflow spots per cell
 * QuPath 0.6.x
 * V4: exports separate __cell and __spots CSV files with linked IDs
 *
 * Purpose
 * 1) Run Cellpose on cyto channel + DAPI channel to get cell masks.
 * 2) Optionally run Cellpose on DAPI channel to get nuclei masks.
 * 3) Optionally combine each cell mask with the largest nucleus inside it into a QuPath Cell object.
 * 4) Run Spotiflow on channel 2 in each cell bounding box.
 * 5) Add point detections as children of cells and write spot counts to measurements.
 * 6) Export final cell/cell-object measurements to <image>__cell.csv in the project folder.
 * 7) Export every imported spot, all spot measurements, and linked cell ID to <image>__spots.csv.
 *
 * Assumptions for your images
 * - Channel 1 = DAPI / nuclei
 * - Channel 2 = spots / foci
 * - Channel 3 = cytoplasmic / cell staining
 *
 * Requirements
 * - QuPath 0.6.x
 * - qupath-extension-cellpose / BIOP Cellpose extension
 * - qupath-extension-biop-spotiflow
 * - CELLPOSE_LOCAL_MODELS_PATH environment variable points to your local Cellpose models
 * - Spotiflow Python path configured in QuPath:
 *   Extensions > Spotiflow settings
 *
 * Run
 * - Select parent annotations/ROIs, then run the script.
 * - If nothing is selected, the script creates one full-image parent annotation.
 *************************************************************/

import qupath.ext.biop.cellpose.Cellpose2D
import qupath.opencv.ops.ImageOps

import qupath.lib.gui.dialogs.Dialogs as GuiDialogs
import qupath.lib.objects.PathObjects
import qupath.lib.objects.PathObject
import qupath.lib.objects.classes.PathClass
import qupath.lib.regions.RegionRequest
import qupath.lib.regions.ImagePlane
import qupath.lib.images.writers.TileExporter
import qupath.lib.roi.ROIs

import java.io.FilenameFilter
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.charset.StandardCharsets
import javax.imageio.ImageIO

// ============================================================
// USER SETTINGS - edit these only
// ============================================================

// Channels are Cellpose CLI style, 1-based indices.
// Your images: channel 1 = DAPI, channel 2 = spots, channel 3 = cyto.
int DAPI_CHANNEL_INDEX  = 1
int SPOTS_CHANNEL_INDEX = 2
int CYTO_CHANNEL_INDEX  = 3

// Main workflow switches.
// RUN_NUCLEI_DETECTION=false: skip the second Cellpose run on DAPI.
// CONVERT_TO_CELL_OBJECTS=false: keep the Cellpose cell masks as detection objects instead of making QuPath Cell objects.
// If CONVERT_TO_CELL_OBJECTS=true and RUN_NUCLEI_DETECTION=false, cells are created without nucleus ROIs.
boolean RUN_NUCLEI_DETECTION   = false
boolean CONVERT_TO_CELL_OBJECTS = false

// Export final tables to project folder as <image name>__cell.csv and <image name>__spots.csv.
boolean EXPORT_FINAL_TABLE_CSV = true
boolean EXPORT_SPOTS_TABLE_CSV = true
String CELL_CSV_SUFFIX = "__cell"
String SPOTS_CSV_SUFFIX = "__spots"

// Model file names in CELLPOSE_LOCAL_MODELS_PATH.
// Set these to the exact filenames you want.
// If a name is not found, the script falls back to a best-effort search.
String CELL_MODEL_NAME   = "cyto3"      // cyto model, uses chan=3 and chan2=1
String NUCLEI_MODEL_NAME = "nucleitorch_0"     // nuclei model, uses chan=1

// Cellpose parameters for cytoplasmic/cell mask detection.
double CELL_DIAMETER_UM          = 25.0
double CELLPROB_THRESHOLD_CELLS  = 0.0
double FLOW_THRESHOLD_CELLS      = 0.4
int    TILE_SIZE_CELLS           = 4096
double CELL_CONSTRAIN_SCALE      = 1.5
boolean EXCLUDE_BORDER_OBJECTS   = true

// Cellpose parameters for nuclei detection.
double NUCLEUS_DIAMETER_UM       = 12.0
double CELLPROB_THRESHOLD_NUCLEI = 0.0
double FLOW_THRESHOLD_NUCLEI     = 0.4
int    TILE_SIZE_NUCLEI          = 4096

// Optional preprocessing.
// Keep at 0 unless you know you need smoothing.
int MEAN_FILTER_RADIUS_PX     = 0
int GAUSSIAN_FILTER_RADIUS_PX = 0

// Spotiflow parameters.
String FOCI_CLASS_NAME       = "Spotiflow spots"
String SPOTIFLOW_DEVICE      = "auto"       // auto | cuda | cpu | mps
String SPOTIFLOW_MODEL       = "general"    // general | hybiss | synth_complex | fluo_live | synth_3d | smfish_3d
String SPOTIFLOW_PEAK_MODE   = "fast"       // fast | skimage
Double SPOTIFLOW_PROB_THRESH = null         // null = model-specific default

// Optional fixed-radius measurement around each Spotiflow peak on the exported spots-channel patch.
// This keeps Spotiflow as peak detector, but measures a small disk around each peak.
boolean MEASURE_SPOT_INTENSITY_IN_RADIUS = true
double  SPOT_MEASUREMENT_RADIUS_UM       = 0.6

// Cleanup controls.
// Usually keep true, otherwise you will also keep intermediate raw Cellpose detections.
boolean REMOVE_INTERMEDIATE_CELLPOSE_OBJECTS = true
boolean REMOVE_EXISTING_FINAL_CELLS_AND_SPOTS = true

// Output names.
String RAW_CELL_CLASS_NAME     = "_tmp_cellpose_cell_masks"
String RAW_NUCLEUS_CLASS_NAME  = "_tmp_cellpose_nuclei_masks"
String FINAL_CELL_CLASS_NAME   = "Cells"

String MEAS_EXPORT_CELL_ID     = "Export: Cell ID"
String MEAS_EXPORT_SPOT_ID     = "Export: Spot ID"
String MEAS_SPOT_LINKED_CELL_ID = "Export: Linked cell ID"
String MEAS_SPOT_IN_NUCLEUS    = "Export: Spot in nucleus"

String MEAS_SPOT_COUNT         = "Spotiflow: Spot count"
String MEAS_SPOT_COUNT_NUCLEUS = "Spotiflow: Spot count in nucleus"
String MEAS_SPOT_RADIUS_UM     = "Spotiflow spot: measurement radius um"
String MEAS_SPOT_AREA_UM2      = "Spotiflow spot: measurement disk area um^2"
String MEAS_SPOT_PIXELS        = "Spotiflow spot: measurement pixels"
String MEAS_SPOT_MEAN_INT      = "Spotiflow spot: mean intensity"
String MEAS_SPOT_TOTAL_INT     = "Spotiflow spot: total intensity"
String MEAS_SPOT_MAX_INT       = "Spotiflow spot: max intensity"
String MEAS_CELL_SPOT_TOTAL_INT = "Spotiflow: summed spot total intensity"
String MEAS_CELL_SPOT_MEAN_OF_MEANS_INT = "Spotiflow: mean spot mean intensity"
String MEAS_CELL_SPOT_MAX_INT  = "Spotiflow: max spot intensity"
String MEAS_CELL_SPOT_TOTAL_AREA_UM2 = "Spotiflow: total spot disk area um^2"
String MEAS_NUCLEUS_AREA_UM2   = "Cellpose nucleus: Area um^2"
String MEAS_CELL_AREA_UM2      = "Cellpose cell: Area um^2"
String MEAS_HAS_NUCLEUS        = "Cellpose nucleus: Present"

// ============================================================
// Setup
// ============================================================

def imageData = getCurrentImageData()
def server = getCurrentServer()
if (imageData == null || server == null) {
    GuiDialogs.showErrorMessage("Combined Cellpose + Spotiflow", "No image is open.")
    return
}

def cal = server.getPixelCalibration()
double umPerPx = cal?.getAveragedPixelSizeMicrons()
if (Double.isNaN(umPerPx) || umPerPx <= 0) {
    throw new IllegalStateException("Invalid or missing pixel calibration: ${umPerPx} µm/px")
}

def hierarchy = imageData.getHierarchy()

def getChannelNames = {
    def md = server.getMetadata()
    def channels = md?.getChannels()
    def names = (channels != null && !channels.isEmpty()) ?
            channels.collect { it?.getName() ?: "" } : []
    if (names.isEmpty()) {
        int sizeC = md?.getSizeC() ?: 1
        names = (0..<sizeC).collect { "Channel ${it+1}" }
    }
    return names
}

def channelNames = getChannelNames()
if (channelNames.size() < Math.max(Math.max(DAPI_CHANNEL_INDEX, SPOTS_CHANNEL_INDEX), CYTO_CHANNEL_INDEX)) {
    throw new IllegalArgumentException("Image has ${channelNames.size()} channels, but script expects at least ${Math.max(Math.max(DAPI_CHANNEL_INDEX, SPOTS_CHANNEL_INDEX), CYTO_CHANNEL_INDEX)}.")
}
String spotsChannelName = channelNames[SPOTS_CHANNEL_INDEX - 1]

// Parent objects: use selected annotations if present; otherwise create full-image annotation.
def parentObjects = getSelectedObjects()
if (parentObjects == null || parentObjects.isEmpty()) {
    println "No parent object selected; creating full-image parent annotation."
    def plane = ImagePlane.getDefaultPlane()
    def fullRoi = ROIs.createRectangleROI(0, 0, server.getWidth(), server.getHeight(), plane)
    def parent = PathObjects.createAnnotationObject(fullRoi, PathClass.fromString("Analysis region"))
    addObject(parent)
    parentObjects = [parent]
}

removeDetections()

println "\n========== Combined Cellpose + Spotiflow =========="
println "DAPI channel index:  ${DAPI_CHANNEL_INDEX}"
println "Spots channel index: ${SPOTS_CHANNEL_INDEX} (${spotsChannelName})"
println "Cyto channel index:  ${CYTO_CHANNEL_INDEX}"
println "Parent objects:      ${parentObjects.size()}"

// ============================================================
// Helper functions
// ============================================================

def classNameOf = { obj -> obj?.getPathClass()?.toString() ?: "" }

def roiAreaPx = { roi ->
    if (roi == null) return 0.0
    try {
        return roi.getArea()
    } catch (Throwable ignored) {
        return Math.max(0.0, roi.getBoundsWidth() * roi.getBoundsHeight())
    }
}

def areaUm2 = { roi ->
    return roiAreaPx(roi) * umPerPx * umPerPx
}

def measurementNamesOf = { obj ->
    if (obj == null) return []
    try {
        return obj.getMeasurementList().getMeasurementNames() as List
    } catch (Throwable ignored) {
        try {
            return obj.getMeasurements().keySet() as List
        } catch (Throwable ignored2) {
            return []
        }
    }
}

def measurementValueOf = { obj, String name ->
    if (obj == null || name == null) return Double.NaN
    try {
        return obj.getMeasurementList().get(name)
    } catch (Throwable ignored) {
        try {
            def v = obj.getMeasurements().get(name)
            return v == null ? Double.NaN : v
        } catch (Throwable ignored2) {
            return Double.NaN
        }
    }
}

def putMeasurement = { obj, String name, double value ->
    try {
        obj.getMeasurementList().put(name, value)
    } catch (Throwable ignored) {
        obj.getMeasurements().put(name, value)
    }
}

def copyMeasurements = { source, target, String prefix ->
    measurementNamesOf(source).each { String name ->
        def v = measurementValueOf(source, name)
        if (v instanceof Number)
            putMeasurement(target, (prefix ?: "") + name, v as double)
    }
}

def nucleusRoiOf = { obj ->
    if (obj == null) return null
    try {
        return obj.getNucleusROI()
    } catch (Throwable ignored) {
        return null
    }
}

def csvEscape = { value ->
    if (value == null) return ""
    String text
    if (value instanceof Number) {
        double d = (value as Number).doubleValue()
        text = Double.isNaN(d) ? "" : d.toString()
    } else {
        text = value.toString()
    }
    if (text.contains('"') || text.contains(',') || text.contains('\n') || text.contains('\r'))
        return '"' + text.replace('"', '""') + '"'
    return text
}

def getProjectFolder = {
    try {
        def project = getProject()
        def path = project?.getPath()
        if (path != null) {
            def f = path.toFile()
            if (f.isDirectory())
                return f
            if (f.getParentFile() != null)
                return f.getParentFile()
        }
    } catch (Throwable ignored) {}
    return null
}

def exportObjectsToCsv = { List objs, File outFile ->
    def measurementNames = new TreeSet<String>()
    objs.each { obj -> measurementNames.addAll(measurementNamesOf(obj).collect { it.toString() }) }

    def fixedColumns = [
            "Object ID", "Object type", "Path class",
            "ROI type", "Centroid X px", "Centroid Y px",
            "Bounds X px", "Bounds Y px", "Bounds width px", "Bounds height px",
            "Nucleus centroid X px", "Nucleus centroid Y px"
    ]
    def header = fixedColumns + measurementNames.toList()

    outFile.withWriter("UTF-8") { writer ->
        writer.writeLine(header.collect { csvEscape(it) }.join(','))
        objs.eachWithIndex { obj, idx ->
            def roi = obj.getROI()
            def nucRoi = nucleusRoiOf(obj)
            def fixedValues = [
                    idx + 1,
                    obj.getClass().getSimpleName(),
                    classNameOf(obj),
                    roi == null ? "" : roi.getRoiName(),
                    roi == null ? "" : roi.getCentroidX(),
                    roi == null ? "" : roi.getCentroidY(),
                    roi == null ? "" : roi.getBoundsX(),
                    roi == null ? "" : roi.getBoundsY(),
                    roi == null ? "" : roi.getBoundsWidth(),
                    roi == null ? "" : roi.getBoundsHeight(),
                    nucRoi == null ? "" : nucRoi.getCentroidX(),
                    nucRoi == null ? "" : nucRoi.getCentroidY()
            ]
            def row = fixedValues + measurementNames.collect { String name -> measurementValueOf(obj, name) }
            writer.writeLine(row.collect { csvEscape(it) }.join(','))
        }
    }
}

// Export one row per imported spot.  The columns "Spot ID" and
// "Linked cell Object ID" are the join keys to the cell CSV.
def exportSpotsToCsv = { List spotRecords, File outFile ->
    def measurementNames = new TreeSet<String>()
    spotRecords.each { rec ->
        def spot = rec.spot
        measurementNames.addAll(measurementNamesOf(spot).collect { it.toString() })
    }

    def fixedColumns = [
            "Spot ID", "Linked cell Object ID", "Linked cell Export ID",
            "Spot object type", "Spot path class", "Spot ROI type",
            "Spot centroid X px", "Spot centroid Y px",
            "Spot bounds X px", "Spot bounds Y px", "Spot bounds width px", "Spot bounds height px",
            "Spot relative X px in exported patch", "Spot relative Y px in exported patch",
            "Spot in nucleus",
            "Linked cell object type", "Linked cell path class",
            "Linked cell centroid X px", "Linked cell centroid Y px",
            "Linked cell bounds X px", "Linked cell bounds Y px", "Linked cell bounds width px", "Linked cell bounds height px"
    ]
    def header = fixedColumns + measurementNames.toList()

    outFile.withWriter("UTF-8") { writer ->
        writer.writeLine(header.collect { csvEscape(it) }.join(','))
        spotRecords.each { rec ->
            def spot = rec.spot
            def cell = rec.cell
            def roi = spot?.getROI()
            def cellRoi = cell?.getROI()
            def fixedValues = [
                    rec.spotId,
                    rec.cellId,
                    measurementValueOf(cell, MEAS_EXPORT_CELL_ID),
                    spot == null ? "" : spot.getClass().getSimpleName(),
                    classNameOf(spot),
                    roi == null ? "" : roi.getRoiName(),
                    roi == null ? "" : roi.getCentroidX(),
                    roi == null ? "" : roi.getCentroidY(),
                    roi == null ? "" : roi.getBoundsX(),
                    roi == null ? "" : roi.getBoundsY(),
                    roi == null ? "" : roi.getBoundsWidth(),
                    roi == null ? "" : roi.getBoundsHeight(),
                    rec.relX,
                    rec.relY,
                    rec.inNucleus,
                    cell == null ? "" : cell.getClass().getSimpleName(),
                    classNameOf(cell),
                    cellRoi == null ? "" : cellRoi.getCentroidX(),
                    cellRoi == null ? "" : cellRoi.getCentroidY(),
                    cellRoi == null ? "" : cellRoi.getBoundsX(),
                    cellRoi == null ? "" : cellRoi.getBoundsY(),
                    cellRoi == null ? "" : cellRoi.getBoundsWidth(),
                    cellRoi == null ? "" : cellRoi.getBoundsHeight()
            ]
            def row = fixedValues + measurementNames.collect { String name -> measurementValueOf(spot, name) }
            writer.writeLine(row.collect { csvEscape(it) }.join(','))
        }
    }
}

def removeByClassNames = { List<String> classNames ->
    def classSet = classNames as Set
    def toRemove = getDetectionObjects().findAll { classSet.contains(classNameOf(it)) }
    toRemove.addAll(getCellObjects().findAll { classSet.contains(classNameOf(it)) })
    if (!toRemove.isEmpty()) {
        removeObjects(toRemove, true)
        println "Removed ${toRemove.size()} existing objects with classes: ${classNames.join(', ')}"
    }
}

def removeBorderDetections = { Collection objs ->
    if (!EXCLUDE_BORDER_OBJECTS) return objs as List
    def toRemove = objs.findAll { obj ->
        def roi = obj.getROI()
        if (roi == null) return false
        return roi.getBoundsX() <= 0 ||
               roi.getBoundsY() <= 0 ||
               roi.getBoundsX() + roi.getBoundsWidth() >= server.getWidth() ||
               roi.getBoundsY() + roi.getBoundsHeight() >= server.getHeight()
    }
    if (!toRemove.isEmpty())
        removeObjects(toRemove, true)
    return (objs as List) - toRemove
}

def envDir = System.getenv("CELLPOSE_LOCAL_MODELS_PATH")
if (!envDir)
    throw new RuntimeException("Environment variable CELLPOSE_LOCAL_MODELS_PATH is not set.")
def envDirFile = new File(envDir)
if (!envDirFile.isDirectory())
    throw new RuntimeException("CELLPOSE_LOCAL_MODELS_PATH does not point to a valid folder: " + envDir)

def modelFiles = envDirFile.listFiles()?.findAll { f ->
    if (!f.isFile()) return false
    def lower = f.name.toLowerCase()
    def excluded = (lower == "cpsam") ||
                   (lower == "cpsam.pb") ||
                   lower.startsWith("size_") ||
                   lower.startsWith("_-")
    return !excluded
} ?: []
if (modelFiles.isEmpty())
    throw new RuntimeException("No usable Cellpose models found in ${envDir}")

def resolveModelFile = { String requestedName, List<String> preferredTokens ->
    def exact = modelFiles.find { it.name.equalsIgnoreCase(requestedName) }
    if (exact != null) return exact

    def containsRequested = modelFiles.find { it.name.toLowerCase().contains(requestedName.toLowerCase()) }
    if (containsRequested != null) return containsRequested

    for (String token in preferredTokens) {
        def hit = modelFiles.find { it.name.toLowerCase().contains(token.toLowerCase()) }
        if (hit != null) return hit
    }

    return modelFiles.sort { it.name.toLowerCase() }.first()
}

def cellModelFile = resolveModelFile(CELL_MODEL_NAME, ["cyto3", "cyto", "cell"])
def nucleiModelFile = RUN_NUCLEI_DETECTION ? resolveModelFile(NUCLEI_MODEL_NAME, ["nuclei", "nucleus", "dapi"]) : null

println "Cell Cellpose model:   ${cellModelFile.name}"
println "Nuclei detection:      ${RUN_NUCLEI_DETECTION ? 'enabled, model: ' + nucleiModelFile.name : 'disabled'}"
println "Convert to Cell objects: ${CONVERT_TO_CELL_OBJECTS}"

def buildCellpose = { File modelFile,
                      double diameterUm,
                      double cellprobThreshold,
                      double flowThreshold,
                      int tileSize,
                      String className,
                      int chan,
                      int chan2 ->
    double diameterPx = diameterUm > 0 ? diameterUm / umPerPx : 0.0

    def builder = Cellpose2D
            .builder(modelFile.absolutePath)
            .pixelSize(umPerPx)
            .tileSize(tileSize)
            .cellprobThreshold(cellprobThreshold)
            .flowThreshold(flowThreshold)
            .diameter(diameterPx)
            .cellExpansion(0.0)
            .cellConstrainScale(CELL_CONSTRAIN_SCALE)
            .measureShape()
            .measureIntensity()
            .classify(className)
            .cellposeChannels(chan, chan2)

    if (MEAN_FILTER_RADIUS_PX > 0)
        builder.preprocess(ImageOps.Filters.mean(MEAN_FILTER_RADIUS_PX))

    if (GAUSSIAN_FILTER_RADIUS_PX > 0)
        builder.preprocess(ImageOps.Filters.gaussianBlur(GAUSSIAN_FILTER_RADIUS_PX as double))

    return builder.build()
}

def newDetectionsFromRun = { Closure runClosure, String className ->
    def before = getDetectionObjects() as Set
    runClosure.call()
    def after = getDetectionObjects()
    return after.findAll { !before.contains(it) && classNameOf(it) == className }
}

def pointInSamePlane = { roiA, roiB ->
    if (roiA == null || roiB == null) return true
    def pA = roiA.getImagePlane()
    def pB = roiB.getImagePlane()
    return pA == null || pB == null || pA == pB || (pA.getZ() == pB.getZ() && pA.getT() == pB.getT())
}

// Spotiflow helper utilities, adapted from the example script.
def safeName = { String s -> (s ?: "image").replaceAll('[\\/:*?"<>|]', '_') }

def listTifs = { File dir ->
    (dir.listFiles({ d, n -> n.toLowerCase().endsWith('.tif') } as FilenameFilter)?.toList() ?: [])
}

def moveOrCopy = { File src, File dst ->
    if (!src.exists())
        throw new IOException("Source file missing: ${src}")
    if (src.absolutePath.equalsIgnoreCase(dst.absolutePath))
        return
    try {
        Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
    } catch (Throwable moveErr) {
        Files.copy(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
        src.delete()
    }
}

def deleteRecursive
deleteRecursive = { File f ->
    if (f == null || !f.exists())
        return
    if (f.isDirectory())
        f.listFiles()?.each { deleteRecursive(it) }
    f.delete()
}

def getSpotiflowPythonExe = {
    def setupClass = Class.forName("qupath.ext.biop.spotiflow.SpotiflowSetup")
    def setup = setupClass.getMethod("getInstance").invoke(null)
    def pythonPath = setupClass.getMethod("getSpotiflowPythonPath").invoke(setup)?.toString()
    if (!pythonPath)
        throw new IllegalStateException("Spotiflow python path is not configured. Set it via Extensions > Spotiflow settings.")
    def exe = new File(pythonPath.trim())
    if (!exe.exists())
        throw new IllegalStateException("Configured Spotiflow python interpreter does not exist: ${exe.absolutePath}")
    return exe
}

def exportCellPatches = { File datasetDir, List cellObjs, String channelName ->
    def records = []
    cellObjs.eachWithIndex { cell, idx ->
        def roi = cell.getROI()
        if (roi == null)
            return
        def plane = roi.getImagePlane()
        int bx = Math.max(0, Math.floor(roi.getBoundsX()) as int)
        int by = Math.max(0, Math.floor(roi.getBoundsY()) as int)
        int bw = Math.max(1, Math.ceil(roi.getBoundsWidth()) as int)
        int bh = Math.max(1, Math.ceil(roi.getBoundsHeight()) as int)

        // Clip bbox to image.
        if (bx + bw > server.getWidth())  bw = server.getWidth() - bx
        if (by + bh > server.getHeight()) bh = server.getHeight() - by
        if (bw <= 0 || bh <= 0)
            return

        def region = RegionRequest.createInstance(server.getPath(), 1.0, bx, by, bw, bh,
                plane?.getZ() ?: 0, plane?.getT() ?: 0)

        def before = listTifs(datasetDir).collect { it.absolutePath } as Set
        new TileExporter(imageData)
                .region(region)
                .channels(channelName)
                .tileSize(bw, bh)
                .overlap(0)
                .includePartialTiles(true)
                .imageExtension(".tif")
                .writeTiles(datasetDir.absolutePath)

        def created = listTifs(datasetDir).findAll { !before.contains(it.absolutePath) }
        if (created.isEmpty()) {
            println "WARN: Failed to export patch for cell ${idx + 1}."
            return
        }

        def chosen = created.max { it.lastModified() }
        def baseName = String.format("cell_%05d_x%d_y%d_w%d_h%d", idx + 1, bx, by, bw, bh)
        def renamed = new File(datasetDir, baseName + ".tif")
        moveOrCopy(chosen, renamed)
        records << [cell: cell, baseName: baseName, boundsX: bx as double, boundsY: by as double, plane: plane]
    }
    return records
}

def runSpotiflowPredictPython = { File pythonExe, File datasetDir ->
    def cmd = [pythonExe.absolutePath, "-m", "spotiflow.cli.predict", datasetDir.absolutePath,
               "--out-dir", datasetDir.absolutePath,
               "--device", SPOTIFLOW_DEVICE,
               "--pretrained-model", SPOTIFLOW_MODEL,
               "--peak-mode", SPOTIFLOW_PEAK_MODE,
               "--verbose"]

    if (SPOTIFLOW_PROB_THRESH != null)
        cmd << "--probability-threshold" << SPOTIFLOW_PROB_THRESH.toString()

    println "Executing Spotiflow python command:\n${cmd.join(' ')}"
    def pb = new ProcessBuilder(cmd)
    pb.redirectErrorStream(true)
    pb.environment().put("PYTHONIOENCODING", "utf-8")
    pb.environment().put("PYTHONUTF8", "1")
    def process = pb.start()
    process.inputStream.withReader { reader -> reader.eachLine { println "SPOTIFLOW> ${it}" } }
    int exitCode = process.waitFor()
    if (exitCode != 0)
        throw new IllegalStateException("Spotiflow python process exited with code ${exitCode}")
}

def measureDiskIntensityInPatch = { File tifFile, double relX, double relY, double radiusPx ->
    if (!MEASURE_SPOT_INTENSITY_IN_RADIUS)
        return [n: Double.NaN, mean: Double.NaN, total: Double.NaN, max: Double.NaN]
    if (tifFile == null || !tifFile.exists())
        return [n: 0.0, mean: Double.NaN, total: Double.NaN, max: Double.NaN]

    def img = ImageIO.read(tifFile)
    if (img == null)
        return [n: 0.0, mean: Double.NaN, total: Double.NaN, max: Double.NaN]

    def raster = img.getRaster()
    int w = raster.getWidth()
    int h = raster.getHeight()
    int band = 0

    double r = Math.max(0.5, radiusPx)
    double r2 = r * r
    int x0 = Math.max(0, Math.floor(relX - r) as int)
    int x1 = Math.min(w - 1, Math.ceil(relX + r) as int)
    int y0 = Math.max(0, Math.floor(relY - r) as int)
    int y1 = Math.min(h - 1, Math.ceil(relY + r) as int)

    double total = 0.0
    double maxVal = Double.NEGATIVE_INFINITY
    int n = 0

    for (int yy = y0; yy <= y1; yy++) {
        double dy = yy + 0.5 - relY
        for (int xx = x0; xx <= x1; xx++) {
            double dx = xx + 0.5 - relX
            if (dx * dx + dy * dy <= r2) {
                double v = raster.getSampleDouble(xx, yy, band)
                total += v
                if (v > maxVal)
                    maxVal = v
                n++
            }
        }
    }

    if (n == 0)
        return [n: 0.0, mean: Double.NaN, total: Double.NaN, max: Double.NaN]

    return [n: n as double, mean: total / n, total: total, max: maxVal]
}

def loadSpotiflowDetections = { List records, File datasetDir ->
    def detectionsByCell = [:].withDefault { [] }
    records.each { rec ->
        def csvFile = new File(datasetDir, rec.baseName + ".csv")
        if (!csvFile.exists())
            return
        csvFile.withReader { reader ->
            int lineIdx = 0
            reader.eachLine { line ->
                lineIdx++
                def trimmed = line?.trim()
                if (!trimmed)
                    return
                if (lineIdx == 1 && trimmed.toLowerCase().contains("y"))
                    return
                def parts = trimmed.split(/[;,\s]+/)
                if (parts.length < 2)
                    return
                try {
                    double relY = Double.parseDouble(parts[0])
                    double relX = Double.parseDouble(parts[1])
                    double globalX = rec.boundsX + relX
                    double globalY = rec.boundsY + relY
                    double radiusPx = SPOT_MEASUREMENT_RADIUS_UM / umPerPx
                    def patchFile = new File(datasetDir, rec.baseName + ".tif")
                    def disk = measureDiskIntensityInPatch(patchFile, relX, relY, radiusPx)
                    detectionsByCell[rec.cell] << [x: globalX, y: globalY, relX: relX, relY: relY, plane: rec.plane, disk: disk]
                } catch (NumberFormatException ignored) {}
            }
        }
    }
    return detectionsByCell
}

// ============================================================
// Optional cleanup of previous final objects
// ============================================================

if (REMOVE_EXISTING_FINAL_CELLS_AND_SPOTS) {
    removeByClassNames([FINAL_CELL_CLASS_NAME, FOCI_CLASS_NAME])
}

// ============================================================
// 1) Cellpose for cell/cyto masks
// ============================================================

println "\n========== Running Cellpose for cell masks =========="
def cellposeCells = buildCellpose(
        cellModelFile,
        CELL_DIAMETER_UM,
        CELLPROB_THRESHOLD_CELLS,
        FLOW_THRESHOLD_CELLS,
        TILE_SIZE_CELLS,
        RAW_CELL_CLASS_NAME,
        CYTO_CHANNEL_INDEX,
        DAPI_CHANNEL_INDEX
)

def rawCellMasks = newDetectionsFromRun({
    cellposeCells.detectObjects(imageData, parentObjects)
}, RAW_CELL_CLASS_NAME)

rawCellMasks = removeBorderDetections(rawCellMasks)
println "Cell masks detected: ${rawCellMasks.size()}"

// ============================================================
// 2) Optional Cellpose for nuclei masks
// ============================================================

def rawNucleiMasks = []
if (RUN_NUCLEI_DETECTION) {
    println "\n========== Running Cellpose for nuclei masks =========="
    def cellposeNuclei = buildCellpose(
            nucleiModelFile,
            NUCLEUS_DIAMETER_UM,
            CELLPROB_THRESHOLD_NUCLEI,
            FLOW_THRESHOLD_NUCLEI,
            TILE_SIZE_NUCLEI,
            RAW_NUCLEUS_CLASS_NAME,
            DAPI_CHANNEL_INDEX,
            0
    )

    rawNucleiMasks = newDetectionsFromRun({
        cellposeNuclei.detectObjects(imageData, parentObjects)
    }, RAW_NUCLEUS_CLASS_NAME)

    rawNucleiMasks = removeBorderDetections(rawNucleiMasks)
    println "Nuclei masks detected: ${rawNucleiMasks.size()}"
} else {
    println "\n========== Skipping nuclei Cellpose run =========="
}

// ============================================================
// 3) Create final cell detections or Cell objects
// ============================================================

println "\n========== Creating final cell objects/detections =========="
def finalCellClass = PathClass.fromString(FINAL_CELL_CLASS_NAME)
def finalCells = []

rawCellMasks.each { cellMask ->
    def cellRoi = cellMask.getROI()
    if (cellRoi == null)
        return

    def bestNucleus = null
    def nucleusRoi = null

    if (RUN_NUCLEI_DETECTION) {
        def candidateNuclei = rawNucleiMasks.findAll { nuc ->
            def nucRoi = nuc.getROI()
            if (nucRoi == null) return false
            if (!pointInSamePlane(cellRoi, nucRoi)) return false
            double cx = nucRoi.getCentroidX()
            double cy = nucRoi.getCentroidY()
            return cellRoi.contains(cx, cy)
        }

        bestNucleus = candidateNuclei ? candidateNuclei.max { roiAreaPx(it.getROI()) } : null
        nucleusRoi = bestNucleus?.getROI()
    }

    def finalObj
    if (CONVERT_TO_CELL_OBJECTS) {
        finalObj = PathObjects.createCellObject(cellRoi, nucleusRoi, finalCellClass, null)
        copyMeasurements(cellMask, finalObj, "Cellpose cell: ")
        if (bestNucleus != null)
            copyMeasurements(bestNucleus, finalObj, "Cellpose nucleus: ")
    } else {
        finalObj = cellMask
        finalObj.setPathClass(finalCellClass)
    }

    putMeasurement(finalObj, MEAS_CELL_AREA_UM2, areaUm2(cellRoi))
    putMeasurement(finalObj, MEAS_NUCLEUS_AREA_UM2, nucleusRoi == null ? Double.NaN : areaUm2(nucleusRoi))
    putMeasurement(finalObj, MEAS_HAS_NUCLEUS, nucleusRoi == null ? 0.0 : 1.0)
    putMeasurement(finalObj, MEAS_SPOT_COUNT, 0.0)
    putMeasurement(finalObj, MEAS_SPOT_COUNT_NUCLEUS, nucleusRoi == null ? Double.NaN : 0.0)
    putMeasurement(finalObj, MEAS_CELL_SPOT_TOTAL_INT, 0.0)
    putMeasurement(finalObj, MEAS_CELL_SPOT_MEAN_OF_MEANS_INT, Double.NaN)
    putMeasurement(finalObj, MEAS_CELL_SPOT_MAX_INT, Double.NaN)
    putMeasurement(finalObj, MEAS_CELL_SPOT_TOTAL_AREA_UM2, 0.0)

    finalCells << finalObj
}

if (CONVERT_TO_CELL_OBJECTS)
    addObjects(finalCells)

println "Final ${CONVERT_TO_CELL_OBJECTS ? 'QuPath Cell objects' : 'Cellpose cell detections'} created: ${finalCells.size()}"
println "Cells with nucleus: ${finalCells.count { measurementValueOf(it, MEAS_HAS_NUCLEUS) == 1.0 }}"
println "Cells without nucleus: ${finalCells.count { measurementValueOf(it, MEAS_HAS_NUCLEUS) == 0.0 }}"

if (REMOVE_INTERMEDIATE_CELLPOSE_OBJECTS) {
    def toRemove = []
    if (CONVERT_TO_CELL_OBJECTS)
        toRemove.addAll(rawCellMasks)
    toRemove.addAll(rawNucleiMasks)
    if (!toRemove.isEmpty()) {
        removeObjects(toRemove, true)
        println "Removed intermediate Cellpose detections: ${toRemove.size()}"
    }
}

fireHierarchyUpdate()

if (finalCells.isEmpty()) {
    GuiDialogs.showErrorMessage("Combined Cellpose + Spotiflow", "No final cell objects were created; stopping before Spotiflow.")
    return
}

// Assign stable export IDs before Spotiflow, so __cell.csv and __spots.csv can be joined reliably.
def cellExportIds = [:]
finalCells.eachWithIndex { cell, idx ->
    int exportId = idx + 1
    cellExportIds[cell] = exportId
    putMeasurement(cell, MEAS_EXPORT_CELL_ID, exportId as double)
}

// ============================================================
// 4) Run Spotiflow on channel 2 patches per cell
// ============================================================

def tempRoot = Files.createTempDirectory("qupath-cell-spotiflow").toFile()
def imgLabel = getProjectEntry()?.getImageName() ?: (server.getMetadata()?.getName() ?: "image")
def datasetDir = new File(tempRoot, safeName(imgLabel) + "_cell_patches")
datasetDir.mkdirs()

println "\n========== Preparing Spotiflow cell patches =========="
println "Spotiflow channel: ${spotsChannelName}"
def exportRecords = exportCellPatches(datasetDir, finalCells, spotsChannelName)

if (exportRecords.isEmpty()) {
    deleteRecursive(tempRoot)
    GuiDialogs.showErrorMessage("Combined Cellpose + Spotiflow", "Failed to export cell patches for Spotiflow.")
    return
}
println "Exported ${exportRecords.size()} cell patches."

println "\n========== Running Spotiflow =========="
try {
    def pythonExe = getSpotiflowPythonExe()
    runSpotiflowPredictPython(pythonExe, datasetDir)
    println "Spotiflow python command finished successfully."
} catch (Exception e) {
    deleteRecursive(tempRoot)
    GuiDialogs.showErrorMessage("Spotiflow", e.getMessage())
    println "Error during Spotiflow execution: ${e.getMessage()}"
    return
}

// ============================================================
// 5) Import points, attach to cells, count spots per cell
// ============================================================

println "\n========== Importing Spotiflow detections and counting per cell =========="
def detectionsByCell = loadSpotiflowDetections(exportRecords, datasetDir)
def fociClass = PathClass.fromString(FOCI_CLASS_NAME)

int totalImportedSpots = 0
int cellsWithSpots = 0
def spotExportRecords = []

finalCells.each { cell ->
    def cellRoi = cell.getROI()
    def nucleusRoi = nucleusRoiOf(cell)
    int cellExportId = (cellExportIds[cell] ?: (finalCells.indexOf(cell) + 1)) as int
    int count = 0
    int nucleusCount = 0
    double spotTotalIntensitySum = 0.0
    double spotMeanIntensitySum = 0.0
    double spotMaxIntensity = Double.NEGATIVE_INFINITY
    int spotsWithIntensity = 0
    double spotDiskAreaUm2 = Math.PI * SPOT_MEASUREMENT_RADIUS_UM * SPOT_MEASUREMENT_RADIUS_UM

    def pts = detectionsByCell[cell] ?: []
    pts.each { pt ->
        if (cellRoi != null && !cellRoi.contains(pt.x, pt.y))
            return

        def plane = pt.plane ?: (cellRoi?.getImagePlane() ?: ImagePlane.getDefaultPlane())
        def roiSpot
        if (MEASURE_SPOT_INTENSITY_IN_RADIUS) {
            double radiusPx = SPOT_MEASUREMENT_RADIUS_UM / umPerPx
            roiSpot = ROIs.createEllipseROI(pt.x - radiusPx, pt.y - radiusPx, 2.0 * radiusPx, 2.0 * radiusPx, plane)
        } else {
            roiSpot = ROIs.createPointsROI(pt.x, pt.y, plane)
        }

        def spotObj = PathObjects.createDetectionObject(roiSpot, fociClass)
        int spotExportId = totalImportedSpots + 1
        boolean spotInNucleus = nucleusRoi != null && nucleusRoi.contains(pt.x, pt.y)

        def disk = pt.disk ?: [n: Double.NaN, mean: Double.NaN, total: Double.NaN, max: Double.NaN]
        putMeasurement(spotObj, MEAS_EXPORT_SPOT_ID, spotExportId as double)
        putMeasurement(spotObj, MEAS_SPOT_LINKED_CELL_ID, cellExportId as double)
        putMeasurement(spotObj, MEAS_SPOT_IN_NUCLEUS, spotInNucleus ? 1.0 : 0.0)
        putMeasurement(spotObj, MEAS_SPOT_RADIUS_UM, MEASURE_SPOT_INTENSITY_IN_RADIUS ? SPOT_MEASUREMENT_RADIUS_UM : Double.NaN)
        putMeasurement(spotObj, MEAS_SPOT_AREA_UM2, MEASURE_SPOT_INTENSITY_IN_RADIUS ? spotDiskAreaUm2 : Double.NaN)
        putMeasurement(spotObj, MEAS_SPOT_PIXELS, (disk.n ?: Double.NaN) as double)
        putMeasurement(spotObj, MEAS_SPOT_MEAN_INT, (disk.mean ?: Double.NaN) as double)
        putMeasurement(spotObj, MEAS_SPOT_TOTAL_INT, (disk.total ?: Double.NaN) as double)
        putMeasurement(spotObj, MEAS_SPOT_MAX_INT, (disk.max ?: Double.NaN) as double)

        if (!Double.isNaN((disk.total ?: Double.NaN) as double)) {
            spotTotalIntensitySum += (disk.total as double)
            spotMeanIntensitySum += (disk.mean as double)
            if ((disk.max as double) > spotMaxIntensity)
                spotMaxIntensity = (disk.max as double)
            spotsWithIntensity++
        }

        cell.addChildObject(spotObj)
        count++
        if (spotInNucleus)
            nucleusCount++
        totalImportedSpots++

        spotExportRecords << [
                spot: spotObj,
                cell: cell,
                spotId: spotExportId,
                cellId: cellExportId,
                relX: pt.relX,
                relY: pt.relY,
                inNucleus: spotInNucleus ? 1 : 0
        ]
    }

    putMeasurement(cell, MEAS_SPOT_COUNT, (double) count)
    putMeasurement(cell, MEAS_SPOT_COUNT_NUCLEUS, nucleusRoi == null ? Double.NaN : (double) nucleusCount)
    putMeasurement(cell, MEAS_CELL_SPOT_TOTAL_INT, spotTotalIntensitySum)
    putMeasurement(cell, MEAS_CELL_SPOT_MEAN_OF_MEANS_INT, spotsWithIntensity > 0 ? spotMeanIntensitySum / spotsWithIntensity : Double.NaN)
    putMeasurement(cell, MEAS_CELL_SPOT_MAX_INT, spotsWithIntensity > 0 ? spotMaxIntensity : Double.NaN)
    putMeasurement(cell, MEAS_CELL_SPOT_TOTAL_AREA_UM2, count * spotDiskAreaUm2)
    if (count > 0)
        cellsWithSpots++
}

deleteRecursive(tempRoot)

// ============================================================

// 6) Export final cell and spot measurements to CSV in project folder
// ============================================================

def exportedCellCsvFile = null
def exportedSpotsCsvFile = null
if (EXPORT_FINAL_TABLE_CSV || EXPORT_SPOTS_TABLE_CSV) {
    def projectFolder = getProjectFolder()
    if (projectFolder == null) {
        println "WARN: Could not determine project folder, so no CSV was exported."
    } else {
        def imageName = safeName(imgLabel)
        if (EXPORT_FINAL_TABLE_CSV) {
            exportedCellCsvFile = new File(projectFolder, imageName + CELL_CSV_SUFFIX + ".csv")
            exportObjectsToCsv(finalCells, exportedCellCsvFile)
            println "Exported final cell table CSV: ${exportedCellCsvFile.absolutePath}"
        }
        if (EXPORT_SPOTS_TABLE_CSV) {
            exportedSpotsCsvFile = new File(projectFolder, imageName + SPOTS_CSV_SUFFIX + ".csv")
            exportSpotsToCsv(spotExportRecords, exportedSpotsCsvFile)
            println "Exported final spots table CSV: ${exportedSpotsCsvFile.absolutePath}"
        }
    }
}

fireHierarchyUpdate()

println "\n========== Done =========="
println "Final cells/detections: ${finalCells.size()}"
println "Total spots imported:   ${totalImportedSpots}"
println "Cells with spots:       ${cellsWithSpots}"
println "Measurement columns:    ${MEAS_SPOT_COUNT}, ${MEAS_SPOT_COUNT_NUCLEUS}, ${MEAS_CELL_SPOT_TOTAL_INT}, ${MEAS_CELL_SPOT_MAX_INT}"
if (exportedCellCsvFile != null)
    println "Cell CSV file:          ${exportedCellCsvFile.absolutePath}"
if (exportedSpotsCsvFile != null)
    println "Spots CSV file:         ${exportedSpotsCsvFile.absolutePath}"
println "Open QuPath Measurements > Show detection measurements / cell measurements to see the per-cell spot counts."
