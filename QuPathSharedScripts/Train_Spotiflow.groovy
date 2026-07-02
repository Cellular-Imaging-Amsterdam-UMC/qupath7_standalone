/**
 * QuPath 0.7.x — Project-wide rectangle patch export + spot points for Spotiflow
 * --------------------------------------------------------------------------------
 * 
 * SPOTIFLOW Extension
 *   - Be sure you have the BIOP https://github.com/BIOP/qupath-extension-spotiflow/ installed
 *     and set the python.exe path correctly in the settings
 * 
 * PURPOSE
 *   - For every image in the current QuPath project, export rectangular ROIs
 *     labeled as "training" or "validation" (case-insensitive) as single-tile
 *     .tif patches for a specified channel (e.g., "mCherry").
 *   - For each exported patch, also write a CSV file with "y,x" columns listing
 *     the centroid coordinates of all point objects of class "spotiflow"
 *     (case-insensitive) that fall inside the rectangle. Coordinates are stored
 *     RELATIVE to the top-left corner of the rectangle.
 *   - Split a subset of validation patches into a test set (configurable fraction).
 *   - Optionally run a Spotiflow training session using a temporary Python script
 *     that is written into the dataset root.
 *
 * OUTPUT STRUCTURE (created under the current project base directory)
 *   <project_base>/spotiflow-datasets/Project_YYYYMMDD_HHMMSS/
 *     ├─ train/
 *     │   ├─ <image>_rect####[x=...,y=...,w=...,h=...].tif
 *     │   └─ <image>_rect####[x=...,y=...,w=...,h=...].csv   (columns: y,x; relative)
 *     ├─ val/
 *     │   ├─ *.tif / *.csv   (same naming and CSV format as train/)
 *     ├─ test/               (subset moved from val/ according to TEST_FRACTION)
 *     │   ├─ *.tif / *.csv
 *     └─ train_spotiflow_api.py (generated helper script)
 *     └─ trained_model/         (created if RUN_TRAINING=true; Spotiflow outputs/logs)
 *
 * CSV FORMAT
 *   - Header line: "y,x"
 *   - Each subsequent line: centroid coordinates of a spot (point ROI), relative
 *     to the rectangle’s top-left corner. Units are in pixels with double precision.
 *
 * USER SETTINGS (see the "USER SETTINGS" section below)
 *   - CHANNEL_NAME:       The channel to export from the QuPath server (must exist).
 *   - Z_INDEX / T_INDEX:  Which Z/T plane to request for the tile export.
 *   - RECT_CLASSES:       Annotation classes that mark export rectangles
 *                         (e.g., ["training", "validation"]).
 *   - SPOT_CLASS:         Class name for point objects to be exported as spots (e.g., "spotiflow").
 *   - INCLUDE_NEGATIVES:  If true, export rectangles even if they contain zero spots
 *                         (CSV will then be empty). If false, rectangles without spots
 *                         are skipped.
 *   - TEST_FRACTION:      Fraction of validation records to move into "test" (0..1).
 *   - RANDOM_SEED:        Seed used to shuffle validation records before splitting.
 *
 * TRAINING (optional)
 *   - RUN_TRAINING:         If true, writes a small Python script and launches it with
 *                           the Python executable located next to SPOTIFLOW_TRAIN_EXE.
 *   - NUM_EPOCHS, LR, IN_CHANNELS, DEVICE: Training parameters passed to Spotiflow.
 *     DEVICE can be "auto", "cuda", "cpu", or "mps".
 *
 * NAMING
 *   - Each exported patch is named:
 *       <safe_image_name>_rect####[x=<int>,y=<int>,w=<int>,h=<int>].tif
 *     where #### is an incrementing counter per source image and coordinates are the
 *     integer-rounded rectangle bounds.
 *
 * ERROR HANDLING & LOGGING
 *   - The script logs progress with "INFO:" and warns on recoverable issues with "WARN:".
 *   - Per-image and per-rectangle exceptions are caught and logged; processing continues.
 *   - At the end, prints the final counts for train/val/test patches.
 *
 * REQUIREMENTS & ASSUMPTIONS
 *   - QuPath 0.7.x scripting environment (Groovy).
 *   - The requested channel (CHANNEL_NAME) must exist for each exported region.
 *   - Rectangle ROIs must be true rectangles (RectangleROI).
 *   - The script uses QuPath’s TileExporter with:
 *       * region = rectangle bounds
 *       * tile size = rectangle size
 *       * includePartialTiles = true
 *       * imageExtension = ".tif"
 *   - Dataset splitting is deterministic given RANDOM_SEED.
 *
 * HOW TO USE
 *   1) Open your QuPath project with images and annotations.
 *   2) Adjust "USER SETTINGS" below to your preferences (channel, classes, training).
 *   3) Run this script from QuPath’s script editor.
 *   4) After completion, see the dataset under "spotiflow-datasets/Project_<timestamp>/".
 *   5) If RUN_TRAINING=false, you can run the generated Python script manually:
 *        python train_spotiflow_api.py
 *
 * LIMITATIONS
 *   - Only rectangular ROIs are exported; other shapes are ignored.
 *   - Only one specified channel is exported per patch.
 *   - If INCLUDE_NEGATIVES=false, rectangles with zero spots are skipped entirely.
 *   - Large ROIs generate large tiles; ensure enough disk space and memory.
 *
 * This script preserves the original behavior; only comments and log messages have
 * been translated into English.
 */

/*************************************************************
 * Project-wide rectangle patch export + spot points for Spotiflow
 * QuPath 0.7.x — version:
 *************************************************************/

import qupath.lib.gui.QuPathGUI
import qupath.lib.gui.dialogs.Dialogs as GuiDialogs
import qupath.lib.roi.RectangleROI
import qupath.lib.regions.RegionRequest
import qupath.lib.images.writers.TileExporter

import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicInteger

try {

// ============== USER SETTINGS ==============
def CHANNEL_NAME        = "mCherry"
def Z_INDEX             = 0
def T_INDEX             = 0

def RECT_CLASSES        = ["training", "validation"]  // case-insensitive
def SPOT_CLASS          = "spotiflow"                 // case-insensitive

def INCLUDE_NEGATIVES   = false
def TEST_FRACTION       = 0.15
def RANDOM_SEED         = 1337

// Training (optional)
def RUN_TRAINING          = true
def NUM_EPOCHS            = 2
def LR                    = 0.001
def IN_CHANNELS           = 1
def DEVICE                = "auto"    // "auto"|"cuda"|"cpu"|"mps"

// ============== PREP ==============
println "INFO: Starting script at " + new Date()

def project = QuPathGUI.getInstance().getProject()
if (project == null) {
    GuiDialogs.showErrorMessage("Spotiflow Export", "No project open.")
    return
}
def baseDirObj = project.getBaseDirectory()
File baseDir = (baseDirObj instanceof java.nio.file.Path) ? baseDirObj.toFile() :
               (baseDirObj instanceof File) ? (File)baseDirObj : new File(baseDirObj.toString())

def stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
def datasetRoot = new File(baseDir, "spotiflow-datasets/Project_${stamp}")
def trainDir = new File(datasetRoot, "train"); trainDir.mkdirs()
def valDir   = new File(datasetRoot, "val");   valDir.mkdirs()
def testDir  = new File(datasetRoot, "test");  testDir.mkdirs()
println "INFO: Dataset root: ${datasetRoot}"

// ============== HELPERS ==============
def isClass = { pc, name -> pc != null && pc.toString()?.equalsIgnoreCase(name) }
def isAnyClass = { pc, names -> pc != null && names.any { n -> pc.toString()?.equalsIgnoreCase(n) } }

def writeCsv = { File csvFile, List<Map> rows ->
    csvFile.withPrintWriter { pw ->
        pw.println("y,x")
        rows.each { p -> pw.println("${(p.y as double)},${(p.x as double)}") }
    }
}
def toYXRelative = { objs, double x0, double y0 ->
    objs.collect { o ->
        def r = o.getROI()
        [y: (r.getCentroidY() - y0), x: (r.getCentroidX() - x0)]
    }
}
def safeName = { String s -> s.replaceAll('[:<>"/\\\\|?*]', '_') }
def listTifs = { File dir -> (dir.listFiles({ d, n -> n.toLowerCase().endsWith(".tif") } as FilenameFilter)?.toList() ?: []) }
def moveOrCopy = { File src, File dst ->
    if (src.getAbsolutePath().equalsIgnoreCase(dst.getAbsolutePath())) return
    try {
        Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
    } catch (Throwable e) {
        try {
            Files.copy(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
            src.delete()
        } catch (Throwable e2) {
            println "ERROR: Could not move or copy: ${src} → ${dst} (${e2.getMessage()})"
            throw e2
        }
    }
}

def rng = new Random(RANDOM_SEED as long)
def idxCounters = [:].withDefault{ new AtomicInteger(0) }
def recsTrain = []; def recsVal = []

// ============== LOOP OVER PROJECT ENTRIES ==============
def entries = project.getImageList()
if (entries == null || entries.isEmpty()) {
    GuiDialogs.showErrorMessage("Spotiflow Export", "Project contains no images.")
    return
}

entries.each { entry ->
    try {
        def imageData
        try {
            imageData = entry.readImageData()
        } catch (Throwable eRead) {
            println "ERROR: Skipping '${entry.getImageName()}' — readImageData failed: ${eRead.getClass().getSimpleName()}: ${eRead.getMessage()}"
            return
        }
        if (imageData == null) {
            println "WARN: Skipping '${entry.getImageName()}' — imageData is null."
            return
        }

        try {
            def server  = imageData.getServer()
            def rawName = entry.getImageName()
            def imgName = safeName(rawName)
            println "INFO: Processing image: ${rawName}"

            def hierarchy = imageData.getHierarchy()
            def allObjs = hierarchy.getFlattenedObjectList(null)

            def rects = allObjs.findAll { o ->
                o.isAnnotation() &&
                isAnyClass(o.getPathClass(), RECT_CLASSES) &&
                (o.getROI() instanceof RectangleROI)
            }
            if (rects.isEmpty()) {
                println "INFO: No training/validation rectangles in ${rawName}."
                return
            }

            def points = allObjs.findAll { o ->
                (o.isDetection() || o.isAnnotation()) &&
                isClass(o.getPathClass(), SPOT_CLASS) &&
                o.getROI()?.isPoint()
            }
            if (points.isEmpty() && !INCLUDE_NEGATIVES) {
                println "INFO: No 'spotiflow' points in ${rawName}; negatives disabled -> skipping."
                return
            }

            rects.each { rectObj ->
                try {
                    def roi = rectObj.getROI() as RectangleROI
                    double rx = roi.getBoundsX()
                    double ry = roi.getBoundsY()
                    double rw = roi.getBoundsWidth()
                    double rh = roi.getBoundsHeight()

                    def pts = points.findAll { p ->
                        def r = p.getROI()
                        def cx = r.getCentroidX()
                        def cy = r.getCentroidY()
                        (cx >= rx) && (cx < rx + rw) && (cy >= ry) && (cy < ry + rh)
                    }
                    if (pts.isEmpty() && !INCLUDE_NEGATIVES) return

                    def req = RegionRequest.createInstance(
                            server.getPath(), 1.0,
                            (int)Math.floor(rx), (int)Math.floor(ry),
                            (int)Math.ceil(rw),  (int)Math.ceil(rh),
                            Z_INDEX, T_INDEX
                    )

                    def count = idxCounters[imgName].incrementAndGet()
                    def bn = "${imgName}_rect${String.format('%04d', count)}[x=${(int)rx},y=${(int)ry},w=${(int)rw},h=${(int)rh}]"

                    def outDir = isClass(rectObj.getPathClass(), "training") ? trainDir : valDir
                    outDir.mkdirs()

                    // Compare directory contents before/after write to identify created file
                    def before = new HashSet<String>(listTifs(outDir).collect { it.getAbsolutePath() })

                    new TileExporter(imageData)
                            .region(req)
                            .channels(CHANNEL_NAME)
                            .tileSize((int)Math.ceil(rw), (int)Math.ceil(rh))
                            .overlap(0)
                            .includePartialTiles(true)
                            .imageExtension(".tif")
                            .writeTiles(outDir.getAbsolutePath())

                    def after = listTifs(outDir)
                    def created = after.findAll { f -> !before.contains(f.getAbsolutePath()) }

                    File createdTif
                    if (created.size() == 1) {
                        createdTif = created[0]
                    } else if (created.isEmpty()) {
                        println "WARN: No TIF written for ROI in ${rawName} (channel '${CHANNEL_NAME}' present?)."
                        return
                    } else {
                        createdTif = created.max { it.lastModified() }
                    }

                    def outTif = new File(outDir, "${bn}.tif")
                    moveOrCopy(createdTif, outTif)

                    def outCsv = new File(outDir, "${bn}.csv")
                    def rows = toYXRelative(pts, rx as double, ry as double)
                    writeCsv(outCsv, rows)

                    if (outDir == trainDir)
                        recsTrain << [tif: outTif, csv: outCsv]
                    else
                        recsVal   << [tif: outTif, csv: outCsv]

                } catch (Throwable eRect) {
                    println "ERROR: Skipping one rectangle in '${entry.getImageName()}': ${eRect.getClass().getSimpleName()}: ${eRect.getMessage()}"
                }
            }

        } catch (Throwable eProc) {
            println "ERROR: Skipping '${entry.getImageName()}' during processing: ${eProc.getClass().getSimpleName()}: ${eProc.getMessage()}"
        } finally {
            try { imageData.close() } catch (Throwable ignore) {}
        }

    } catch (Throwable eEntry) {
        println "ERROR: Skipping entry '${entry.getImageName()}': ${eEntry.getClass().getSimpleName()}: ${eEntry.getMessage()}"
    }
}

// ============== VAL → TEST SPLIT (subset) ==============
Collections.shuffle(recsVal, rng)
int nTest = Math.max(0, Math.round(recsVal.size() * TEST_FRACTION) as int)
def testSubset = recsVal.take(nTest)

testSubset.each { r ->
    try {
        def newTif = new File(testDir, r.tif.getName())
        def newCsv = new File(testDir, r.csv.getName())
        moveOrCopy(r.tif, newTif)
        moveOrCopy(r.csv, newCsv)
    } catch (Throwable eMove) {
        println "ERROR: Could not move val→test for ${r.tif.getName()}: ${eMove.getClass().getSimpleName()}: ${eMove.getMessage()}"
    }
}
println "INFO: Patches: train=${recsTrain.size()}, val=${recsVal.size() - testSubset.size()}, test=${testSubset.size()}"

// ============== TRAINING via Spotiflow API ==============
if (RUN_TRAINING) {
    def modelOut = new File(datasetRoot, "trained_model"); modelOut.mkdirs()

    def cls = Class.forName("qupath.ext.biop.spotiflow.SpotiflowSetup")
    def setup = cls.getMethod("getInstance").invoke(null)
    def pathStr = cls.getMethod("getSpotiflowPythonPath").invoke(setup) as String
    if (pathStr && !pathStr.trim().isEmpty()) {
        pyExe = new File(pathStr.trim())
    }
    
    def pyScript = new File(datasetRoot, "train_spotiflow_api.py")
    pyScript.text = """
from pathlib import Path
try:
    import torch
    if hasattr(torch, "set_float32_matmul_precision"):
        torch.set_float32_matmul_precision("medium")
except Exception:
    pass
from spotiflow.utils import get_data
from spotiflow.model import Spotiflow
from spotiflow.model.config import SpotiflowModelConfig
from lightning.pytorch.loggers import CSVLogger

data_dir = Path(r"${datasetRoot.getAbsolutePath()}")
out_dir  = Path(r"${modelOut.getAbsolutePath()}")
num_epochs = ${NUM_EPOCHS}
learning_rate = ${LR}
in_channels = ${IN_CHANNELS}
device = "${DEVICE}"

print("[PY] Loading dataset from {}".format(data_dir))
out = get_data(data_dir)

if isinstance(out, (list, tuple)):
    if len(out) == 4:
        train_imgs, train_spots, val_imgs, val_spots = out
        test_imgs, test_spots = None, None
    elif len(out) == 6:
        train_imgs, train_spots, val_imgs, val_spots, test_imgs, test_spots = out
    else:
        raise RuntimeError("Unexpected number of outputs from get_data: {}".format(len(out)))
else:
    raise RuntimeError("Unexpected type from get_data: {}".format(type(out)))

msg = "[PY] Train: {} | Val: {}".format(len(train_imgs), len(val_imgs))
if 'test_imgs' in locals() and test_imgs is not None:
    msg += " | Test: {}".format(len(test_imgs))
print(msg)

print("[PY] Building model (in_channels={})".format(in_channels))
model = Spotiflow(SpotiflowModelConfig(in_channels=in_channels))

train_cfg = {"num_epochs": num_epochs, "lr": learning_rate}
csv_logger = CSVLogger(save_dir=str(out_dir), name="logs")

print("[PY] Training for {} epochs (lr={}) -> {}".format(num_epochs, learning_rate, str(out_dir)))
try:
    model.fit(
        train_imgs, train_spots, val_imgs, val_spots,
        save_dir=str(out_dir),
        train_config=train_cfg,
        device=device,
        logger=csv_logger,
    )
except ValueError as e:
    if "Invalid training config" in str(e) and "'lr'" in str(e):
        print("[PY] Retrying with 'learning_rate' in train_config")
        train_cfg = {"num_epochs": num_epochs, "learning_rate": learning_rate}
        model.fit(
            train_imgs, train_spots, val_imgs, val_spots,
            save_dir=str(out_dir),
            train_config=train_cfg,
            device=device,
            logger=csv_logger,
        )
    else:
        raise
print("[PY] Done")
""".stripIndent()

    println "INFO: Starting Spotiflow training… (this may take a while...)"
    def pb = new ProcessBuilder(pyExe.getAbsolutePath(), pyScript.getAbsolutePath())
    pb.redirectErrorStream(true)
    pb.environment().put("PYTHONIOENCODING", "utf-8")
    pb.environment().put("PYTHONUTF8", "1")
    try {
        def p = pb.start()
        p.inputStream.withReader { r -> r.eachLine { line -> println "INFO: Spotiflow: ${line}" } }
        p.waitFor()
        println "INFO: Training finished with exit code ${p.exitValue()}."
        println "INFO: Model directory: ${new File(datasetRoot, "trained_model")}"
    } catch (Exception e) {
        GuiDialogs.showErrorMessage("Spotiflow Train", "Starting API training failed:\n${e.getMessage()}")
    }
} else {
    println "INFO: Dataset ready in: ${datasetRoot}"
    println "Run manually in venv:  python train_spotiflow_api.py"
}

println "INFO: Done."

} catch (Throwable eAll) {
    // swallow any last uncaught issue so the script doesn't dump a stack trace
    println "ERROR: Uncaught script error (swallowed): ${eAll.getClass().getSimpleName()}: ${eAll.getMessage()}"
}
