/*************************************************************
 * Smoke-test segmentation extensions on extensions_test/lipids.ome.tif
 *
 * Channels expected in the test image:
 *   1 = Nuclei
 *   2 = Lipid spots
 *   3 = Cytoplasm
 *
 * Runs:
 *   - StarDist on channel 1
 *   - Cellpose on channel 1
 *   - Cellpose whole cells on channel 3 with channel 1 as nuclei
 *   - Spotiflow on channel 2
 *   - InstanSeg on channel 1
 *
 * The script is intentionally headless: no parameter dialogs are shown.
 *************************************************************/

import qupath.ext.biop.cellpose.Cellpose2D
import qupath.ext.biop.cellpose.CellposeSetup
import qupath.ext.biop.spotiflow.SpotiflowSetup
import qupath.ext.instanseg.core.InstanSeg
import qupath.ext.stardist.StarDist2D
import qupath.lib.images.ImageData
import qupath.lib.images.servers.ImageServer
import qupath.lib.objects.PathObjects
import qupath.lib.objects.classes.PathClass
import qupath.lib.projects.Projects
import qupath.lib.regions.ImagePlane
import qupath.lib.regions.RegionRequest
import qupath.lib.roi.ROIs
import qupath.lib.roi.RoiTools

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

import static qupath.lib.scripting.QP.*

// ---------------------------
// Test configuration
// ---------------------------
final String NUCLEI_CHANNEL = "Nuclei"
final String SPOTS_CHANNEL = "Lipid spots"
final String CYTOPLASM_CHANNEL = "Cytoplasm"
final boolean FAIL_IF_ZERO_OBJECTS = true

final String TEST_IMAGE_NAME = "lipids.ome.tif"
final String STARDIST_MODEL_NAME = "dsb2018_heavy_augment.pb"
final String CELLPOSE_NUCLEI_MODEL_NAME = "nucleitorch_0"
final String CELLPOSE_CELLS_MODEL_NAME = "cyto3"
final String SPOTIFLOW_MODEL_NAME = "general"
final String INSTANSEG_MODEL_NAME = "single_channel_nuclei"
final String MONTAGE_NAME = "segmentation_extension_montage.png"

final double NUCLEUS_DIAMETER_UM = 12.0
final double CELL_DIAMETER_UM = 25.0
final double STARDIST_DOWNSCALE = 4.0

// ---------------------------
// Path helpers
// ---------------------------
def findBaseDir = {
    def envBase = System.getenv("QUPATH_BASE")
    if (envBase) {
        def f = new File(envBase).canonicalFile
        if (new File(f, "extensions_test/${TEST_IMAGE_NAME}").isFile())
            return f
    }

    def dir = new File(".").canonicalFile
    while (dir != null) {
        if (new File(dir, "extensions_test/${TEST_IMAGE_NAME}").isFile())
            return dir
        dir = dir.parentFile
    }
    throw new FileNotFoundException("Could not find repository base containing extensions_test/${TEST_IMAGE_NAME}")
}

def requireFile = { File f, String label ->
    if (!f.isFile())
        throw new FileNotFoundException("${label} not found: ${f.absolutePath}")
    return f
}

def requireDir = { File f, String label ->
    if (!f.isDirectory())
        throw new FileNotFoundException("${label} not found: ${f.absolutePath}")
    return f
}

def deleteRecursive
deleteRecursive = { File f ->
    if (f == null || !f.exists())
        return
    if (f.isDirectory())
        f.listFiles()?.each { deleteRecursive(it) }
    f.delete()
}

def runProcess = { List cmd, File workingDir ->
    println "Executing: ${cmd.collect { it.toString().contains(' ') ? '\"' + it + '\"' : it }.join(' ')}"
    def pb = new ProcessBuilder(cmd.collect { it.toString() })
    pb.directory(workingDir)
    pb.redirectErrorStream(true)
    pb.environment().put("PYTHONIOENCODING", "utf-8")
    pb.environment().put("PYTHONUTF8", "1")
    def spotiflowRoot = System.getenv("SPOTIFLOW_LOCAL_MODELS_PATH") ?:
            System.getenv("SPOTIFLOW_CACHE_DIR") ?:
            new File(workingDir, "spotiflow_models").absolutePath
    pb.environment().put("SPOTIFLOW_CACHE_DIR", spotiflowRoot)
    def proc = pb.start()
    proc.inputStream.withReader { reader -> reader.eachLine { println it } }
    int exitCode = proc.waitFor()
    if (exitCode != 0)
        throw new RuntimeException("Process exited with code ${exitCode}: ${cmd.join(' ')}")
}

def resolveInstanSegModel = { File baseDir ->
    def envDir = System.getenv("INSTANSEG_LOCAL_MODELS_PATH")
    def modelRoot = envDir ? new File(envDir).canonicalFile : new File(baseDir, "instanseg_models").canonicalFile
    requireDir(modelRoot, "InstanSeg model directory (INSTANSEG_LOCAL_MODELS_PATH)")

    def modelDir = new File(modelRoot, INSTANSEG_MODEL_NAME)
    requireDir(modelDir, "InstanSeg model '${INSTANSEG_MODEL_NAME}'")
    return modelDir
}

// ---------------------------
// QuPath image helpers
// ---------------------------
File baseDir = findBaseDir()
File testImage = requireFile(new File(baseDir, "extensions_test/${TEST_IMAGE_NAME}"), "Test image")
File pythonExe = requireFile(new File(baseDir, "PythonEnvs/cellpose3_spotiflow/python.exe"), "Cellpose/Spotiflow Python")
File stardistModel = requireFile(new File(baseDir, "stardist_models/${STARDIST_MODEL_NAME}"), "StarDist model")
File cellposeNucleiModel = requireFile(new File(baseDir, "cellpose_models/${CELLPOSE_NUCLEI_MODEL_NAME}"), "Cellpose nuclei model")
File cellposeCellsModel = requireFile(new File(baseDir, "cellpose_models/${CELLPOSE_CELLS_MODEL_NAME}"), "Cellpose cells model")
File spotiflowModelDir = requireDir(
        new File(System.getenv("SPOTIFLOW_LOCAL_MODELS_PATH") ?:
                System.getenv("SPOTIFLOW_CACHE_DIR") ?:
                new File(baseDir, "spotiflow_models").absolutePath,
                "models/${SPOTIFLOW_MODEL_NAME}"),
        "Spotiflow cached model")
File instansegModel = resolveInstanSegModel(baseDir)
File tempProjectDir = new File(baseDir, "extensions_test/qupath-extension-smoke-project")
tempProjectDir.mkdirs()
def tempProject = Projects.createProject(tempProjectDir, BufferedImage.class)

System.setProperty("ai.djl.offline", "false")

CellposeSetup.getInstance().setCellposePythonPath(pythonExe.absolutePath)
SpotiflowSetup.getInstance().setSpotiflowPythonPath(pythonExe.absolutePath)

def newImageData = {
    ImageServer<BufferedImage> server = buildServer(testImage.absolutePath)
    def imageData = new ImageData<BufferedImage>(server, ImageData.ImageType.FLUORESCENCE)
    setBatchProjectAndImage(tempProject, imageData)
    setChannelNames(imageData, NUCLEI_CHANNEL, SPOTS_CHANNEL, CYTOPLASM_CHANNEL)

    def cal = imageData.getServer().getPixelCalibration()
    double px = cal?.getAveragedPixelSizeMicrons() ?: Double.NaN
    if (Double.isNaN(px) || px <= 0)
        setPixelSizeMicrons(imageData, 1.0, 1.0)

    return imageData
}

def createParent = { ImageData<BufferedImage> imageData, String className ->
    def server = imageData.getServer()
    def roi = ROIs.createRectangleROI(
            0, 0, server.getWidth() as double, server.getHeight() as double, ImagePlane.getPlane(0, 0))
    def parent = PathObjects.createAnnotationObject(roi, PathClass.fromString(className))
    imageData.getHierarchy().addObject(parent)
    return parent
}

def getUmPerPx = { ImageData<BufferedImage> imageData ->
    def cal = imageData.getServer().getPixelCalibration()
    double umPerPx = cal?.getAveragedPixelSizeMicrons() ?: Double.NaN
    if (Double.isNaN(umPerPx) || umPerPx <= 0)
        throw new IllegalStateException("Invalid pixel calibration (µm/px): ${umPerPx}")
    return umPerPx
}

def countDetections = { ImageData<BufferedImage> imageData, String className = null ->
    def detections = imageData.getHierarchy().getDetectionObjects()
    if (className == null)
        return detections.size()
    return detections.count { it.getPathClass()?.toString() == className }
}

def countChildren = { parent, String className = null ->
    def children = parent.getChildObjects()
    if (className == null)
        return children.size()
    return children.count { it.getPathClass()?.toString() == className }
}

def importSpotiflowCsv = { File csvFile, parent, String className ->
    if (!csvFile.isFile())
        throw new FileNotFoundException("Spotiflow output CSV not found: ${csvFile.absolutePath}")

    def pathClass = PathClass.fromString(className)
    int count = 0
    csvFile.withReader { reader ->
        int lineNumber = 0
        reader.eachLine { line ->
            lineNumber++
            def trimmed = line?.trim()
            if (!trimmed || lineNumber == 1)
                return
            def parts = trimmed.split(",")
            if (parts.length < 2)
                return
            double y = Double.parseDouble(parts[0])
            double x = Double.parseDouble(parts[1])
            def roi = ROIs.createPointsROI(x, y, ImagePlane.getPlane(0, 0))
            parent.addChildObject(PathObjects.createDetectionObject(roi, pathClass))
            count++
        }
    }
    return count
}

def renderChannelImage = { ImageServer<BufferedImage> server, int channelIndex ->
    def request = RegionRequest.createInstance(server.getPath(), 1.0,
            0, 0, server.getWidth(), server.getHeight(), 0, 0)
    BufferedImage source = server.readRegion(request)
    def raster = source.getRaster()
    int band = Math.max(0, Math.min(channelIndex - 1, raster.getNumBands() - 1))

    def values = new double[source.getWidth() * source.getHeight()]
    int idx = 0
    for (int y = 0; y < source.getHeight(); y++) {
        for (int x = 0; x < source.getWidth(); x++) {
            values[idx++] = raster.getSampleDouble(x, y, band)
        }
    }
    Arrays.sort(values)
    double lo = values[Math.max(0, Math.floor(values.length * 0.01) as int)]
    double hi = values[Math.min(values.length - 1, Math.ceil(values.length * 0.995) as int)]
    if (hi <= lo) {
        lo = values[0]
        hi = values[values.length - 1]
    }
    if (hi <= lo)
        hi = lo + 1.0

    BufferedImage gray = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB)
    for (int y = 0; y < gray.getHeight(); y++) {
        for (int x = 0; x < gray.getWidth(); x++) {
            int v = Math.round(255.0 * (raster.getSampleDouble(x, y, band) - lo) / (hi - lo)) as int
            v = Math.max(0, Math.min(255, v))
            int rgb = (v << 16) | (v << 8) | v
            gray.setRGB(x, y, rgb)
        }
    }
    return gray
}

def renderDisplayImage = { ImageServer<BufferedImage> server, def channelSpec ->
    if (!(channelSpec instanceof Map))
        return renderChannelImage(server, channelSpec as int)

    BufferedImage first = null
    def rendered = []
    channelSpec.each { channelIndex, displayColor ->
        BufferedImage gray = renderChannelImage(server, channelIndex as int)
        if (first == null)
            first = gray
        rendered << [image: gray, color: displayColor as Color]
    }

    BufferedImage composite = new BufferedImage(first.getWidth(), first.getHeight(), BufferedImage.TYPE_INT_RGB)
    for (int y = 0; y < composite.getHeight(); y++) {
        for (int x = 0; x < composite.getWidth(); x++) {
            int r = 0
            int g = 0
            int b = 0
            rendered.each { item ->
                int v = item.image.getRGB(x, y) & 0xff
                Color c = item.color as Color
                r += Math.round(v * c.getRed() / 255.0) as int
                g += Math.round(v * c.getGreen() / 255.0) as int
                b += Math.round(v * c.getBlue() / 255.0) as int
            }
            r = Math.max(0, Math.min(255, r))
            g = Math.max(0, Math.min(255, g))
            b = Math.max(0, Math.min(255, b))
            composite.setRGB(x, y, (r << 16) | (g << 8) | b)
        }
    }
    return composite
}

def drawMontagePanel = { g, int x, int y, int panelW, int imageH, String title,
                         ImageData<BufferedImage> imageData, def channelSpec,
                         String objectClass, Color color, double markerScale, def row ->
    int headerH = 34
    def server = imageData.getServer()
    BufferedImage channelImage = renderDisplayImage(server, channelSpec)

    g.setColor(new Color(245, 245, 245))
    g.fillRect(x, y, panelW, headerH + imageH)
    g.setColor(new Color(170, 170, 170))
    g.drawRect(x, y, panelW - 1, headerH + imageH - 1)

    String countText = row == null ? "" : String.format(" | count=%d | %.1fs", row.count as int, row.seconds as double)
    g.setFont(new Font("Arial", Font.BOLD, 12))
    g.setColor(Color.BLACK)
    g.drawString(title + countText, x + 10, y + 22)

    double scaleX = panelW / channelImage.getWidth()
    double scaleY = imageH / channelImage.getHeight()
    g.drawImage(channelImage, x, y + headerH, panelW, imageH, null)

    if (objectClass != null) {
        def oldTransform = g.getTransform()
        g.translate(x, y + headerH)
        g.scale(scaleX, scaleY)
        g.setColor(color)
        g.setStroke(new BasicStroke((float)(2.0 / Math.max(scaleX, scaleY))))

        imageData.getHierarchy().getDetectionObjects().each { obj ->
            if (obj.getPathClass()?.toString() != objectClass)
                return
            def roi = obj.getROI()
            if (roi == null)
                return
            if (roi.isArea()) {
                g.draw(RoiTools.getShape(roi))
            } else {
                double r = (4.0 * markerScale) / Math.max(scaleX, scaleY)
                double cx = roi.getCentroidX()
                double cy = roi.getCentroidY()
                g.draw(new java.awt.geom.Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r))
                g.draw(new java.awt.geom.Line2D.Double(cx - r, cy, cx + r, cy))
                g.draw(new java.awt.geom.Line2D.Double(cx, cy - r, cx, cy + r))
            }
        }
        g.setTransform(oldTransform)
    }
}

def writeMontage = { File outputFile, ImageData<BufferedImage> referenceImageData, List entries, List resultRows ->
    int columns = entries.size()
    int panelW = 330
    int gap = 14
    int headerH = 34
    double aspect = referenceImageData.getServer().getHeight() / (double)referenceImageData.getServer().getWidth()
    int imageH = Math.round(panelW * aspect) as int
    int panelH = headerH + imageH

    def inputPanels = entries.collect { entry ->
        [title: entry.inputTitle, imageData: referenceImageData, channelSpec: entry.inputChannels,
         className: null, color: Color.WHITE, markerScale: 1.0, row: null]
    }
    def resultPanels = entries.collect { entry ->
        def row = resultRows.find { it.name == entry.name }
        [title: "Segmentation", imageData: entry.imageData, channelSpec: entry.inputChannels,
         className: entry.className, color: entry.color, markerScale: entry.markerScale ?: 1.0, row: row]
    }

    int rows = 2
    int titleH = 44
    int w = columns * panelW + (columns + 1) * gap
    int h = titleH + rows * panelH + (rows + 1) * gap
    BufferedImage montage = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
    def g = montage.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    g.setColor(Color.WHITE)
    g.fillRect(0, 0, w, h)
    g.setFont(new Font("Arial", Font.BOLD, 22))
    g.setColor(Color.BLACK)
    g.drawString("Segmentation extension smoke test", gap, 29)

    (inputPanels + resultPanels).eachWithIndex { panel, i ->
        int col = i % columns
        int row = Math.floor(i / columns) as int
        int px = gap + col * (panelW + gap)
        int py = titleH + gap + row * (panelH + gap)
        drawMontagePanel(g, px, py, panelW, imageH, panel.title as String,
                panel.imageData as ImageData<BufferedImage>, panel.channelSpec,
                panel.className as String, panel.color as Color, panel.markerScale as double, panel.row)
    }
    g.dispose()

    ImageIO.write(montage, "png", outputFile)
    return outputFile
}

def runStep = { String name, Closure<Integer> work ->
    long start = System.currentTimeMillis()
    def row = [name: name, status: "PASS", count: 0, seconds: 0.0, message: ""]
    try {
        int count = work.call()
        row.count = count
        if (FAIL_IF_ZERO_OBJECTS && count <= 0) {
            row.status = "FAIL"
            row.message = "No objects were created"
        }
    } catch (Throwable t) {
        row.status = "FAIL"
        row.message = "${t.getClass().getSimpleName()}: ${t.getMessage()}"
        println "\n${name} failed"
        t.printStackTrace()
    } finally {
        row.seconds = (System.currentTimeMillis() - start) / 1000.0
    }
    println String.format("%-10s %-4s count=%d time=%.1fs %s",
            name, row.status, row.count as int, row.seconds as double, row.message)
    return row
}

println "\n========== Segmentation extension smoke test =========="
println "Base: ${baseDir.absolutePath}"
println "Image: ${testImage.absolutePath}"
println "Channels: 1=${NUCLEI_CHANNEL}, 2=${SPOTS_CHANNEL}, 3=${CYTOPLASM_CHANNEL}"

long suiteStart = System.currentTimeMillis()
def results = []
def montageEntries = []
def montageReferenceImageData = newImageData()
double testUmPerPx = getUmPerPx(montageReferenceImageData)
println String.format("Calibration: %.4f um/px | StarDist downscale=%.1f | nucleus=%.1f um (%.1f px) | cell=%.1f um (%.1f px)",
        testUmPerPx,
        STARDIST_DOWNSCALE,
        NUCLEUS_DIAMETER_UM,
        NUCLEUS_DIAMETER_UM / testUmPerPx,
        CELL_DIAMETER_UM,
        CELL_DIAMETER_UM / testUmPerPx)
File montageFile = new File(baseDir, "extensions_test/${MONTAGE_NAME}")

results << runStep("StarDist") {
    def imageData = newImageData()
    def parent = createParent(imageData, "Test parent - StarDist")
    double umPerPx = getUmPerPx(imageData)
    double targetUmPerPx = umPerPx * STARDIST_DOWNSCALE

    def stardist = StarDist2D.builder(stardistModel.absolutePath)
            .threshold(0.20)
            .channels(NUCLEI_CHANNEL)
            .normalizePercentiles(1, 99)
            .pixelSize(targetUmPerPx)
            .tileSize(512)
            .measureShape()
            .includeProbability(true)
            .classify("StarDist nuclei")
            .build()

    stardist.detectObjects(imageData, [parent])
    montageEntries << [name: "StarDist", inputTitle: "StarDist input: nuclei", inputChannels: 1,
                       imageData: imageData,
                       className: "StarDist nuclei", color: new Color(0, 220, 255)]
    return countDetections(imageData, "StarDist nuclei") as int
}

results << runStep("Cellpose") {
    def imageData = newImageData()
    def parent = createParent(imageData, "Test parent - Cellpose")
    double umPerPx = getUmPerPx(imageData)
    double nucleusDiameterPx = NUCLEUS_DIAMETER_UM / umPerPx

    def cellpose = Cellpose2D.builder(cellposeNucleiModel.absolutePath)
            .pixelSize(umPerPx)
            .tileSize(512)
            .cellprobThreshold(0.0)
            .flowThreshold(0.4)
            .diameter(nucleusDiameterPx)
            .cellExpansion(0.0)
            .measureShape()
            .classify("Cellpose nuclei")
            .cellposeChannels(1, 0)
            .build()

    cellpose.detectObjects(imageData, [parent])
    montageEntries << [name: "Cellpose", inputTitle: "Cellpose input: nuclei", inputChannels: 1,
                       imageData: imageData,
                       className: "Cellpose nuclei", color: new Color(255, 200, 0)]
    return countDetections(imageData, "Cellpose nuclei") as int
}

results << runStep("Cellpose cells") {
    def imageData = newImageData()
    def parent = createParent(imageData, "Test parent - Cellpose cells")
    double umPerPx = getUmPerPx(imageData)
    double cellDiameterPx = CELL_DIAMETER_UM / umPerPx

    def cellpose = Cellpose2D.builder(cellposeCellsModel.absolutePath)
            .pixelSize(umPerPx)
            .tileSize(512)
            .cellprobThreshold(0.0)
            .flowThreshold(0.4)
            .diameter(cellDiameterPx)
            .cellExpansion(0.0)
            .cellConstrainScale(1.5)
            .measureShape()
            .classify("Cellpose cells")
            .cellposeChannels(3, 1)
            .build()

    cellpose.detectObjects(imageData, [parent])
    montageEntries << [name: "Cellpose cells", inputTitle: "Cellpose cells input: blue nuclei, red cyto",
                       inputChannels: [(1): Color.BLUE, (3): Color.RED],
                       imageData: imageData,
                       className: "Cellpose cells", color: new Color(255, 120, 0)]
    return countDetections(imageData, "Cellpose cells") as int
}

results << runStep("Spotiflow") {
    def imageData = newImageData()
    def parent = createParent(imageData, "Test parent - Spotiflow")

    File datasetDir = new File(baseDir, "extensions_test/spotiflow-cli-test")
    deleteRecursive(datasetDir)
    datasetDir.mkdirs()

    File spotImage = new File(datasetDir, "lipid_spots.tif")
    File spotCsv = new File(datasetDir, "lipid_spots.csv")
    String exportCode = "import sys,tifffile,numpy as np; " +
            "img=tifffile.imread(sys.argv[1]); " +
            "tifffile.imwrite(sys.argv[2], img[1].astype('float32'))"
    runProcess([pythonExe.absolutePath, "-c", exportCode, testImage.absolutePath, spotImage.absolutePath], baseDir)

    runProcess([pythonExe.absolutePath, "-m", "spotiflow.cli.predict",
                datasetDir.absolutePath,
                "--out-dir", datasetDir.absolutePath,
                "--device", "cpu",
                "--pretrained-model", SPOTIFLOW_MODEL_NAME,
                "--peak-mode", "skimage",
                "--verbose"], baseDir)

    int spotCount = importSpotiflowCsv(spotCsv, parent, "Lipid spots") as int
    montageEntries << [name: "Spotiflow", inputTitle: "Spotiflow input: lipid spots", inputChannels: 2,
                       imageData: imageData,
                       className: "Lipid spots", color: new Color(255, 80, 180), markerScale: 0.25]
    return spotCount
}

results << runStep("InstanSeg") {
    def imageData = newImageData()
    def parent = createParent(imageData, "Test parent - InstanSeg")

    def instanseg = InstanSeg.builder()
            .modelPath(instansegModel.absolutePath)
            .inputChannelNames(NUCLEI_CHANNEL)
            .outputDetections()
            .makeMeasurements(true)
            .tileDims(512)
            .interTilePadding(32)
            .device("cpu")
            .build()

    def instansegResults = instanseg.detectObjects(imageData, [parent])
    println "InstanSeg details: ${instansegResults}"
    imageData.getHierarchy().getDetectionObjects().each {
        it.setPathClass(PathClass.fromString("InstanSeg nuclei"))
    }
    montageEntries << [name: "InstanSeg", inputTitle: "InstanSeg input: nuclei", inputChannels: 1,
                       imageData: imageData,
                       className: "InstanSeg nuclei", color: new Color(80, 255, 120)]
    return instansegResults.nObjectsDetected()
}

writeMontage(montageFile, montageReferenceImageData, montageEntries, results)
println "Montage: ${montageFile.absolutePath}"

println "\n========== Summary =========="
results.each { row ->
    println String.format("%-10s %-4s count=%d time=%.1fs %s",
            row.name, row.status, row.count as int, row.seconds as double, row.message)
}
double suiteSeconds = (System.currentTimeMillis() - suiteStart) / 1000.0
println String.format("%-10s      time=%.1fs", "Total", suiteSeconds)

def failures = results.findAll { it.status != "PASS" }
if (!failures.isEmpty()) {
    throw new RuntimeException("Segmentation extension smoke test failed for: " +
            failures.collect { it.name }.join(", "))
}

println "All segmentation extension smoke tests passed."
