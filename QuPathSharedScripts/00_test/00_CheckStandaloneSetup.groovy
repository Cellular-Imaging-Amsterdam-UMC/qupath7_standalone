/*************************************************************
 * Check this portable QuPath standalone setup from inside QuPath.
 *
 * Run with an image/project open or from the script editor. The script checks
 * the paths and environment variables that the launcher is expected to set.
 *************************************************************/

import qupath.lib.gui.dialogs.Dialogs as GuiDialogs
import qupath.lib.gui.prefs.PathPrefs

def rows = []

def addRow = { String label, boolean ok, String detail ->
    rows << [label: label, status: ok ? "PASS" : "FAIL", detail: detail ?: ""]
}

def checkDir = { String label, String path ->
    def f = path ? new File(path) : null
    addRow(label, f != null && f.isDirectory(), path ?: "(not set)")
}

def checkFile = { String label, String path ->
    def f = path ? new File(path) : null
    addRow(label, f != null && f.isFile(), path ?: "(not set)")
}

def base = System.getenv("QUPATH_BASE")
if (!base)
    base = new File(".").canonicalPath

println "========== Standalone setup check =========="
println "Base: ${base}"

checkDir("QUPATH_BASE", base)
checkDir("StarDist models", System.getenv("STARDIST_LOCAL_MODELS_PATH") ?: new File(base, "stardist_models").absolutePath)
checkDir("Cellpose models", System.getenv("CELLPOSE_LOCAL_MODELS_PATH") ?: new File(base, "cellpose_models").absolutePath)
checkDir("InstanSeg models", System.getenv("INSTANSEG_LOCAL_MODELS_PATH") ?: new File(base, "instanseg_models").absolutePath)
checkDir("Spotiflow models", System.getenv("SPOTIFLOW_LOCAL_MODELS_PATH") ?: System.getenv("SPOTIFLOW_CACHE_DIR") ?: new File(base, "spotiflow_models").absolutePath)
checkFile("Portable Python", new File(base, "PythonEnvs/qupathenv/python.exe").absolutePath)
checkDir("QuPath user path", PathPrefs.userPathProperty().get()?.toString())
checkDir("QuPath scripts path", PathPrefs.scriptsPathProperty().get()?.toString())

def extDir = new File(base, "QuPathExtensions/extensions")
[
    [label: "StarDist", matcher: { it == "qupath-extension-stardist-0.6.0.jar" }],
    [label: "Cellpose", matcher: { it == "qupath-extension-cellpose-0.12.1.jar" }],
    [label: "InstanSeg", matcher: { it == "qupath-extension-instanseg-0.1.7.jar" }],
    [label: "Spotiflow", matcher: { it == "qupath-extension-spotiflow-0.4.1.jar" }],
    [label: "CI-Deconvolve", matcher: { it ==~ /qupath-extension-cideconvolve-.*\.jar/ }]
].each { ext ->
    def foundName = null
    def found = extDir.exists() && extDir.listFiles()?.any {
        if (ext.matcher(it.name)) {
            foundName = it.name
            return true
        }
        return false
    }
    if (!found) {
        def catalogDir = new File(extDir, "catalogs")
        if (catalogDir.exists()) {
            catalogDir.eachFileRecurse(groovy.io.FileType.FILES) { f ->
                if (!found && ext.matcher(f.name)) {
                    foundName = f.name
                    found = true
                }
            }
        }
    }
    addRow("Extension ${ext.label}", found, foundName ?: "not found")
}

rows.each { row ->
    println String.format("%-32s %-4s %s", row.label, row.status, row.detail)
}

def failures = rows.findAll { it.status != "PASS" }
if (failures) {
    def msg = "Standalone setup check found ${failures.size()} problem(s). See the log for details."
    GuiDialogs.showErrorMessage("Standalone setup", msg)
    throw new RuntimeException(msg)
}

GuiDialogs.showInfoNotification("Standalone setup", "All standalone setup checks passed.")
println "All standalone setup checks passed."
