import java.awt.image.BufferedImage
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javafx.application.Platform
import javafx.scene.control.Button
import javafx.scene.control.ButtonType
import javafx.scene.control.ComboBox
import javafx.scene.control.DialogPane
import javafx.scene.control.TextField
import javafx.stage.Stage
import javafx.stage.Window
import qupath.lib.gui.QuPathGUI
import qupath.lib.gui.prefs.PathPrefs
import qupath.lib.gui.scripting.QPEx
import qupath.lib.gui.scripting.languages.GroovyLanguage
import qupath.lib.images.ImageData
import qupath.lib.images.servers.ImageServerProvider
import qupath.lib.objects.PathObjects
import qupath.lib.objects.classes.PathClass
import qupath.lib.projects.Projects
import qupath.lib.regions.ImagePlane
import qupath.lib.roi.ROIs
import qupath.lib.scripting.ScriptParameters

def root = new File(System.getenv('QUPATH_LESSONS')).canonicalFile
def bundle = new File(System.getenv('QUPATH_BASE')).canonicalFile
def workspace = new File(System.getenv('QUPATH_LESSON_WORK')).canonicalFile
assert root.isDirectory() && workspace.isDirectory()
def prefs = PathPrefs.getUserPreferences()
prefs.put('userPath', new File(bundle, 'QuPathExtensions').absolutePath)
prefs.put('scriptsPath', new File(bundle, 'QuPathSharedScripts').absolutePath)
prefs.putBoolean('showStartupMessage', false)
prefs.putBoolean('showLicenseMessage', false)
prefs.putBoolean('showExtensionManagerOnStartup', false)
def python = new File(bundle, 'PythonEnvs/qupathenv/python.exe')
['cellposePythonPath', 'spotiflowPythonPath', 'cideconvolve.pythonPath'].each { prefs.put(it, python.absolutePath) }
prefs.flush()

def onFx = { Closure action ->
    def task = new FutureTask(action as Callable)
    Platform.runLater(task)
    task.get(60, TimeUnit.SECONDS)
}
def asyncErrors = Collections.synchronizedList([])
def startup = new FutureTask({
    Thread.currentThread().uncaughtExceptionHandler = { thread, error -> asyncErrors.add(error.toString()) }
    Platform.setImplicitExit(false)
    def gui = QuPathGUI.createInstance(new Stage())
    gui.stage.show()
    return gui
} as Callable)
Platform.startup(startup)
def gui = startup.get(90, TimeUnit.SECONDS)
def loader = QuPathGUI.getExtensionCatalogManager().getExtensionClassLoader()
Thread.currentThread().contextClassLoader = loader
ImageServerProvider.setServiceLoader(ServiceLoader.load(qupath.lib.images.servers.ImageServerBuilder, loader))
def language = GroovyLanguage.getInstance()

def parameters = [
    'StarDist parameters': [:],
    'Cellpose parameters': [model: 'cyto3', modelName: 'cyto3'],
    'Spotiflow Foci Detection': [fociDevice: 'cpu'],
    'StarDist + Spotiflow Parameters': [fociDevice: 'cpu'],
    'Foci Histogram Settings': [:],
    'Set Image Calibration': [pixelSize: '0.2'],
    'Cellpose Training Parameters': [epochs: '1', batchSize: '2', baseModel: 'cyto3'],
    'Run Custom Cellpose Model': [:]
]
def dialogs = Collections.synchronizedList([])
def timer = Executors.newSingleThreadScheduledExecutor()
def scanQueued = new AtomicBoolean()
timer.scheduleWithFixedDelay({
    if (!scanQueued.compareAndSet(false, true))
        return
    Platform.runLater {
        try {
            Window.windows.toList().findAll { it.showing && it instanceof Stage }.each { stage ->
                def pane = stage.scene?.root
                if (!(pane instanceof DialogPane))
                    return
                dialogs << stage.title
                println "LESSON_DIALOG\t${stage.title}"
                parameters.get(stage.title, [:]).each { key, value ->
                    def field = pane.lookup('#' + key)
                    if (field instanceof TextField)
                        field.text = value
                    else if (field instanceof ComboBox) {
                        def item = field.items.find { it.toString() == value }
                        if (item != null)
                            field.selectionModel.select(item)
                    }
                }
                def type = pane.buttonTypes.find { it == ButtonType.OK || it == ButtonType.YES } ?: pane.buttonTypes.find()
                if (type != null)
                    (pane.lookupButton(type) as Button).fire()
            }
        } finally {
            scanQueued.set(false)
        }
    }
} as Runnable, 150, 150, TimeUnit.MILLISECONDS)

def cases = [
    'Day1/1) basic_annotations': 'resources/skin.ome.tif',
    'Day1/2) scripting_basics': 'resources/skin.ome.tif',
    'Day1/3) threshold_classification': 'resources/Pancreatic Islet Cells of the Mouse.tif',
    'Day1/4) positive_cell_detection': 'resources/Pancreatic Islet Cells of the Mouse.tif',
    'Day2/1) pixel_classification': 'resources/skin.ome.tif',
    'Day2/2) cell_classification': 'resources/nuclei.ome.tif',
    'Day2/3) assignments': 'resources/skin.ome.tif',
    'Day3/1) dl_segmentation': 'resources/nuclei.ome.tif',
    'Day3/2) spot_detection': 'resources/NucleiDNARepairFoci.ome.tif',
    'Day3/3) cellpose_training': 'resources/PhaseContrast/01.jpg'
]
def casesRun = [] as Set
def results = []
def plane = ImagePlane.getDefaultPlane()
def rect = { x, y, w, h -> ROIs.createRectangleROI(x as double, y as double, w as double, h as double, plane) }
def annotation = { image, roi, label = null ->
    def object = PathObjects.createAnnotationObject(roi, label ? PathClass.fromString(label) : null)
    image.hierarchy.addObject(object)
    object
}
def addImage = { project, File file, boolean fluorescence ->
    assert file.isFile(): file
    def server = ImageServerProvider.buildServer(file.toURI().toString(), BufferedImage.class)
    def entry = project.addImage(server.builder)
    def image = new ImageData(server, fluorescence ? ImageData.ImageType.FLUORESCENCE : ImageData.ImageType.OTHER)
    entry.saveImageData(image)
    project.syncChanges()
    [entry, image]
}
def fixture = { file, image ->
    if (file.contains('report_basics') || file.contains('count_annotations') || file.contains('filter_by_area'))
        annotation(image, rect(40, 40, 80, 90))
    if (file.contains('report_threshold'))
        annotation(image, rect(40, 40, 90, 90), 'Islet')
    if (file.contains('assignment1_magic_report'))
        annotation(image, rect(40, 40, 120, 120), 'Dermis')
    def labels = file.contains('report_positive') ? ['Positive', 'Negative'] :
        file.contains('report_cells') ? ['Normal', 'Apoptotic'] :
        file.contains('assignment3_magic_report') ? ['Dividing', 'Non-dividing'] : []
    labels.eachWithIndex { label, index ->
        image.hierarchy.addObject(PathObjects.createDetectionObject(rect(50 + 35 * index, 65, 17, 15), PathClass.fromString(label)))
    }
}
def selectRegion = { image ->
    double size = Math.min(256, Math.min(image.server.width, image.server.height))
    def roi = rect((image.server.width - size) / 2, (image.server.height - size) / 2, size, size)
    image.hierarchy.selectionModel.setSelectedObject(annotation(image, roi))
}

try {
    cases.each { folder, imagePath ->
        def caseRoot = new File(root, folder)
        def directory = new File(workspace, folder.replaceAll('[^A-Za-z0-9]+', '-'))
        assert directory.mkdir()
        def project = Projects.createProject(directory, BufferedImage.class)
        boolean phase = folder.contains('cellpose_training')
        boolean spots = folder.contains('spot_detection')
        boolean fluorescence = folder.contains('segmentation') || folder.contains('cell_classification') || spots
        def (entry, image) = addImage(project, new File(caseRoot, imagePath), fluorescence)
        def heldOut = phase ? addImage(project, new File(caseRoot, 'resources/PhaseContrast/21.jpg'), false) : null
        onFx {
            gui.setProject(project)
            gui.viewer.setImageData(image)
        }
        new File(caseRoot, 'scripts').listFiles().findAll { it.name.endsWith('.groovy') }.sort { it.name }.each { script ->
            def name = folder + '/scripts/' + script.name
            casesRun << name
            dialogs.clear()
            asyncErrors.clear()
            def input = image
            def output = new StringWriter()
            def errors = new StringWriter()
            println "LESSON_START\t${name}"
            def watched = Thread.currentThread()
            def watchdog = timer.schedule({
                println "LESSON_WAIT\t${name}"
                Thread.getAllStackTraces().findAll { thread, stack ->
                    thread == watched || thread.name == 'JavaFX Application Thread'
                }.each { thread, stack ->
                    println "  ${thread.name}: ${thread.state}\n    ${stack.take(26).join('\n    ')}"
                }
            } as Runnable, 55, TimeUnit.SECONDS)
            try {
                if (script.name.contains('assignment3')) {
                    def existing = project.imageList.find { it.imageName == 'CellsNuclei.ome.tif' }
                    if (existing == null) {
                        def added = addImage(project, new File(caseRoot, 'resources/CellsNuclei.ome.tif'), true)
                        added[0].setImageName('CellsNuclei.ome.tif')
                        input = added[1]
                    } else {
                        input = existing.readImageData()
                    }
                }
                if (phase && script.name.startsWith('02'))
                    input = entry.readImageData()
                if (phase && script.name.startsWith('04')) {
                    input = entry.readImageData()
                    input.hierarchy.clearAll()
                    def width = input.server.width
                    def height = input.server.height
                    int size = Math.min(112, Math.min(width.intdiv(4), height.intdiv(2)) - 4)
                    (0..<8).each { index ->
                        int x = 2 + (index % 4) * size
                        int y = 2 + index.intdiv(4) * size
                        annotation(input, rect(x, y, size, size), index < 6 ? 'Training' : 'Validation')
                        annotation(input, ROIs.createEllipseROI(x + 25, y + 27, 21, 21, plane))
                    }
                    entry.saveImageData(input)
                }
                if (phase && script.name.startsWith('05'))
                    input = heldOut[0].readImageData()
                onFx {
                    gui.viewer.setImageData(input)
                    fixture(script.name, input)
                    if (folder.contains('segmentation') || (spots && script.name =~ /^0[13]/) ||
                            (phase && script.name =~ /^0(2|5)/))
                        selectRegion(input)
                    if (spots && script.name.startsWith('02') && !input.hierarchy.annotationObjects.any { it.pathClass?.name == 'Nuclei' }) {
                        int x = input.server.width.intdiv(2)
                        int y = input.server.height.intdiv(2)
                        annotation(input, ROIs.createEllipseROI(x - 30, y - 30, 60, 60, plane), 'Nuclei')
                    }
                }
                def config = ScriptParameters.builder()
                    .setScript(script.getText('UTF-8')).setFile(script).setProject(project).setImageData(input)
                    .setDefaultImports(QPEx.getCoreClasses()).setDefaultStaticImports([QPEx])
                    .setWriter(output).setErrorWriter(errors).build()
                language.execute(config)
                onFx {}
                assert asyncErrors.isEmpty(): asyncErrors
                def unexpected = dialogs.findAll { !parameters.containsKey(it) }
                assert unexpected.isEmpty(): "Unexpected dialog: ${unexpected}"
                assert !errors.toString().contains('Exception'): errors.toString()
                assert !(output.toString() =~ /(?im)^\s*(Error during |Error creating histogram chart:|VALIDATION FAILED:|Errors: [1-9]|.*cancelled by user)/): output.toString()
                if (phase && script.name.startsWith('04'))
                    assert new File(directory, 'models/my_cellpose_model').isFile(): 'Cellpose training did not save its model'
                if (spots && script.name.startsWith('04'))
                    assert onFx { Window.windows.any { it instanceof Stage && it.title == 'Foci Histogram Report' && it.showing } }
                results << "PASS\t${name}"
            } catch (Throwable failure) {
                failure.printStackTrace()
                results << "FAIL\t${name}\t${failure.toString().replaceAll(/\s+/, ' ').take(300)}"
            } finally {
                watchdog.cancel(false)
                println output.toString()
                if (errors.toString())
                    println errors.toString()
                println "LESSON_RESULT\t${results.last()}"
            }
        }
    }
} finally {
    def all = []
    root.eachFileRecurse { file ->
        if (file.isFile() && file.name.endsWith('.groovy'))
            all << root.toPath().relativize(file.toPath()).toString().replace('\\', '/')
    }
    (all - casesRun).sort().each { results << "NOT_RUN\t${it}" }
    new File(workspace, 'lesson-results.tsv').setText("status\tscript\tdetail\n" + results.join('\n') + '\n', 'UTF-8')
    timer.shutdownNow()
    Platform.exit()
}
assert results && results.every { it.startsWith("PASS\t") }: results.findAll { !it.startsWith("PASS\t") }
println "LESSON_SCRIPTS_OK ${results.size()}"
// The ImageJ results windows opened during training can keep AWT alive.
System.exit(0)
