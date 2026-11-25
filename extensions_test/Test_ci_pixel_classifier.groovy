import java.awt.image.BufferedImage
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import javafx.application.Platform
import javafx.scene.control.Label
import javafx.stage.Stage
import javafx.stage.Window
import qupath.lib.gui.QuPathGUI
import qupath.lib.gui.prefs.PathPrefs
import qupath.lib.gui.viewer.overlays.PixelClassificationOverlay
import qupath.lib.images.ImageData
import qupath.lib.images.servers.WrappedBufferedImageServer
import qupath.lib.objects.PathObjects
import qupath.lib.objects.classes.PathClass
import qupath.lib.regions.ImagePlane
import qupath.lib.regions.RegionRequest
import qupath.lib.roi.ROIs

def extensionDirectory = new File(System.getenv('QUPATH_BASE'), 'QuPathExtensions').canonicalFile
def expectedJar = new File(extensionDirectory, 'extensions/qupath-ci-pixel-classifier-0.3.2.jar')
if (!expectedJar.isFile())
    throw new FileNotFoundException("CI Pixel Classifier JAR missing: ${expectedJar}")
PathPrefs.userPathProperty().set(extensionDirectory.absolutePath)

def onFx = { Closure action ->
    def task = new FutureTask(action as Callable)
    Platform.runLater(task)
    task.get(30, TimeUnit.SECONDS)
}
def startup = new FutureTask({
    Platform.setImplicitExit(false)
    QuPathGUI.createInstance(new Stage())
} as Callable)
Platform.startup(startup)
try {
    def gui = startup.get(30, TimeUnit.SECONDS)
    def menu = null
    def menuDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
    while (menu == null && System.nanoTime() < menuDeadline) {
        menu = onFx {
            gui.getMenu('Extensions', false)?.items?.find { it.text == 'CI Pixel Classifier' }
        }
        if (menu == null)
            Thread.sleep(100)
    }
    assert menu != null: 'CI Pixel Classifier did not register its Extensions menu'

    // Two clearly separated types make this independent of sample images or classifiers.
    def image = new BufferedImage(256, 192, BufferedImage.TYPE_INT_RGB)
    def graphics = image.createGraphics()
    try {
        graphics.color = java.awt.Color.RED
        graphics.fillRect(0, 0, 128, 192)
        graphics.color = java.awt.Color.GREEN
        graphics.fillRect(128, 0, 128, 192)
    } finally {
        graphics.dispose()
    }
    def red = PathClass.fromString('Smoke red')
    def green = PathClass.fromString('Smoke green')
    def plane = ImagePlane.getDefaultPlane()
    def server = new WrappedBufferedImageServer('ci-pixel-classifier-smoke', image)
    def data = new ImageData(server, ImageData.ImageType.OTHER)
    data.hierarchy.addObjects([
        PathObjects.createAnnotationObject(ROIs.createRectangleROI(28, 28, 64, 64, plane), red),
        PathObjects.createAnnotationObject(ROIs.createRectangleROI(156, 28, 64, 64, plane), green)
    ])

    def status = onFx {
        def train = menu.items.find { it.text.startsWith('Train classifier') }
        assert train?.onAction != null: 'Train classifier menu action is missing'
        assert new File(train.onAction.class.protectionDomain.codeSource.location.toURI()).canonicalFile == expectedJar:
            'The menu was loaded from a different CI Pixel Classifier JAR'
        assert menu.items.any { it.text.startsWith('Load classifier') && it.onAction != null }:
            'Load classifier menu action is missing'
        gui.viewer.setImageData(data)
        train.fire()
        def workspace = Window.windows.find { it instanceof Stage && it.showing && it.title == 'CI Pixel Classifier' }
        assert workspace != null: 'Training workspace did not open'
        def trainButton = workspace.scene.lookup('#train')
        assert trainButton != null && !trainButton.disabled: 'Train classifier button is unavailable'
        trainButton.fire()
        (Label) workspace.scene.lookup('#workspace-status')
    }

    def prediction = null
    def trainingDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45)
    while (prediction == null && System.nanoTime() < trainingDeadline) {
        prediction = onFx {
            def overlay = gui.viewer.getCustomPixelLayerOverlay()
            overlay instanceof PixelClassificationOverlay ? overlay.getPixelClassificationServer(data) : null
        }
        if (prediction == null)
            Thread.sleep(100)
    }
    assert prediction != null: "Classifier did not produce a prediction: ${onFx { status.text }}"
    def labels = prediction.metadata.classificationLabels
    def raster = prediction.readRegion(RegionRequest.createInstance(prediction.path, 1, 0, 0, 256, 192)).raster
    assert labels[raster.getSample(60, 145, 0)] == red: 'Expected the red class outside the training annotations'
    assert labels[raster.getSample(188, 145, 0)] == green: 'Expected the green class outside the training annotations'
    println 'CI Pixel Classifier smoke test passed: bundled JAR loaded, two classes trained, and predictions verified.'
} catch (AssertionError failure) {
    // Report a script failure to the QuPath CLI so diagnostics gets a nonzero exit code.
    throw new IllegalStateException(failure.message, failure)
} finally {
    Platform.exit()
}
