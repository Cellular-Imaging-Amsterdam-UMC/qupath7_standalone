/*************************************************************
 * Smoke-test CI-Deconvolve on extensions_test/DNAcropSmall.ome.tiff
 *
 * Runs the command builder provided by qupath-extension-cideconvolve
 * and verifies both OME-TIFF and OME-Zarr outputs.
 *************************************************************/

import qupath.ext.cideconvolve.CIDeconvolveCli
import qupath.ext.cideconvolve.CIDeconvolveParameters

import static qupath.lib.scripting.QP.*

final String TEST_IMAGE_NAME = "DNAcropSmall.ome.tiff"
final String OUTPUT_ROOT_NAME = "cideconvolve-smoke-test"
final String MONTAGE_NAME = "cideconvolve_extension_montage.png"
final int ITERATIONS = 40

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
    if (!f.delete())
        throw new IOException("Failed to delete ${f.absolutePath}")
}

def quote = { Object item ->
    def s = item.toString()
    return s.contains(" ") ? '"' + s + '"' : s
}

def runProcess = { List cmd, File workingDir ->
    println "Executing: ${cmd.collect { quote(it) }.join(' ')}"
    long start = System.currentTimeMillis()
    def pb = new ProcessBuilder(cmd.collect { it.toString() })
    pb.directory(workingDir)
    pb.redirectErrorStream(true)
    pb.environment().put("PYTHONIOENCODING", "utf-8")
    pb.environment().put("PYTHONUTF8", "1")
    def proc = pb.start()
    proc.inputStream.withReader("UTF-8") { reader -> reader.eachLine { println it } }
    int exitCode = proc.waitFor()
    double seconds = (System.currentTimeMillis() - start) / 1000.0
    if (exitCode != 0)
        throw new RuntimeException("Process exited with code ${exitCode}: ${cmd.join(' ')}")
    return seconds
}

def newParameters = { String format ->
    def params = new CIDeconvolveParameters()
    params.setOutputFormat(format)
    params.setIterations(ITERATIONS)
    params.setDevice("auto")
    params.setCreateProjection(true)
    params.setSaveQcMips(false)
    params.setWriteManifest(false)
    params.setVerbose(true)
    params.setKeepTemporaryInputs(false)
    params.normalize()
    return params
}

println "\n========== CI-Deconvolve extension smoke test =========="
File baseDir = findBaseDir()
File testImage = requireFile(new File(baseDir, "extensions_test/${TEST_IMAGE_NAME}"), "Test image")
File pythonExe = requireFile(new File(baseDir, "PythonEnvs/cellpose3_spotiflow/python.exe"), "CI-Deconvolve Python")
File montageHelper = requireFile(new File(baseDir, "extensions_test/cideconvolve_montage.py"), "Montage helper")
File outputRoot = new File(baseDir, "extensions_test/${OUTPUT_ROOT_NAME}")
File montageFile = new File(baseDir, "extensions_test/${MONTAGE_NAME}")

println "Base: ${baseDir.absolutePath}"
println "Image: ${testImage.absolutePath}"
println "Python: ${pythonExe.absolutePath}"
println "Iterations: ${ITERATIONS}"

deleteRecursive(outputRoot)
outputRoot.mkdirs()

println "\nValidating Python environment..."
runProcess(CIDeconvolveCli.buildValidationCommand(pythonExe.toPath()), baseDir)

def results = []
[
        [name: "OME-TIFF", format: CIDeconvolveParameters.FORMAT_OME_TIFF],
        [name: "OME-Zarr", format: CIDeconvolveParameters.FORMAT_OME_ZARR]
].each { cfg ->
    File outDir = new File(outputRoot, cfg.format)
    outDir.mkdirs()
    def params = newParameters(cfg.format as String)
    def cmd = CIDeconvolveCli.buildRunCommand(pythonExe.toPath(), testImage.toPath(), outDir.toPath(), params)
    double seconds = runProcess(cmd, baseDir)
    def expected = CIDeconvolveCli.expectedOutputPath(testImage.toPath(), outDir.toPath(), cfg.format as String).toFile()
    if (!expected.exists())
        throw new FileNotFoundException("${cfg.name} output not found: ${expected.absolutePath}")
    println String.format("%-8s PASS output=%s time=%.1fs", cfg.name, expected.name, seconds)
    results << [name: cfg.name, format: cfg.format, path: expected, seconds: seconds]
}

File omeTiffOutput = results.find { it.format == CIDeconvolveParameters.FORMAT_OME_TIFF }.path as File
File omeZarrOutput = results.find { it.format == CIDeconvolveParameters.FORMAT_OME_ZARR }.path as File
double montageSeconds = runProcess([
        pythonExe.absolutePath,
        montageHelper.absolutePath,
        "--input", testImage.absolutePath,
        "--ome-tiff", omeTiffOutput.absolutePath,
        "--ome-zarr", omeZarrOutput.absolutePath,
        "--output", montageFile.absolutePath
], baseDir)

requireFile(montageFile, "Montage")

println "\n========== Summary =========="
results.each { row ->
    println String.format("%-8s PASS time=%.1fs path=%s", row.name, row.seconds as double, row.path)
}
println String.format("%-8s PASS time=%.1fs path=%s", "Montage", montageSeconds, montageFile.absolutePath)
println "CI-Deconvolve extension smoke test passed."
