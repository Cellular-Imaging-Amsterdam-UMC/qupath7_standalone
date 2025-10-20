/*************************************************************
 * QuPath cross-platform bootstrap for fixed prefs & extensions
 *
 * What it does:
 *  - Resolves BASE from env QUPATH_BASE (required for deterministic paths).
 *  - Loads QuPathPlus.xml from <BASE>/QuPathPrefs/QuPathPlus.xml.
 *  - Replaces @@BASE@@ and normalizes all backslashes to forward slashes.
 *  - Removes any existing <entry key="userPath".../> and <entry key="scriptsPath".../>.
 *  - Injects forced values for userPath & scriptsPath based on BASE.
 *  - Ensures required folders exist: <BASE>/QuPathExtensions/extensions, <BASE>/QuPathSharedScripts.
 *  - Writes the effective XML to a temp file for debugging.
 *  - Imports preferences into QuPath.
 *
 * Usage (Windows, in your .cmd before starting GUI):
 *    set QUPATH_BASE=%~dp0
 *    "%QUPATH_DIR%\QuPath.exe" -q script "%QUPATH_BASE%QuPathPrefs/Bootstrap_CrossPlatform.groovy"
 *
 * Usage (Linux, in your run_qupath.sh before starting GUI):
 *    export QUPATH_BASE="$(cd "$(dirname "$0")" && pwd)"
 *    "$QUPATH_DIR/bin/QuPath" -q script "$QUPATH_BASE/QuPathPrefs/Bootstrap_CrossPlatform.groovy"
 *
 * Requires QuPath 0.6.x. 
 *************************************************************/

import qupath.lib.gui.prefs.PathPrefs
import java.nio.file.Files
import java.nio.file.StandardOpenOption

// ---------- helpers ----------
String norm(Object f) {
    // absolute canonical path, then unify separators -> '/'
    return new File(f.toString()).getCanonicalPath().replace('\\','/')
}
String readUtf8(File f) {
    return new String(Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8)
}
void writeUtf8(File f, String txt) {
    Files.write(f.toPath(), txt.getBytes(java.nio.charset.StandardCharsets.UTF_8),
            StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)
}
// Remove existing entries for given keys, case-sensitive on 'key="..."'
String removeEntries(String xml, Set<String> keys) {
    String pattern = '(?s)<entry\\s+key="(' + keys.join('|') + ')"\\s+value="[^"]*"\\s*/>\\s*'
    return xml.replaceAll(pattern, '')
}
// Insert entries just before </map> (or create a minimal <map> if absent)
String injectEntries(String xml, String entries) {
    if (xml.contains("</map>")) {
        return xml.replaceFirst('</map>', entries + '\n</map>')
    } else {
        return "<map>\n${entries}\n</map>"
    }
}

// ---------- resolve BASE ----------
def envBase = System.getenv('QUPATH_BASE')
if (envBase == null || envBase.trim().isEmpty()) {
    println "ERROR: QUPATH_BASE is not set. Set QUPATH_BASE to your base folder (the folder that contains QuPathPrefs/)."
    println "Aborting bootstrap."
    return
}
final File BASE = new File(envBase).getCanonicalFile()
if (!BASE.isDirectory()) {
    println "ERROR: QUPATH_BASE does not point to a directory: ${BASE}"
    return
}
println "Bootstrap: BASE = ${norm(BASE)}"

// ---------- locate files & folders ----------
final File PREFS_DIR    = new File(BASE, 'QuPathPrefs')
final File XML_FILE     = new File(PREFS_DIR, 'QuPathPlus.xml')
final File USER_PATH    = new File(BASE, 'QuPathExtensions')      // QuPath expects 'extensions' subdir here
final File EXT_DIR      = new File(USER_PATH, 'extensions')
final File SCRIPTS_PATH = new File(BASE, 'QuPathSharedScripts')

// ---------- assertions ----------
if (!XML_FILE.isFile()) {
    println "ERROR: Preferences XML not found: ${norm(XML_FILE)}"
    return
}

// ---------- ensure folders exist ----------
if (!EXT_DIR.isDirectory()) {
    EXT_DIR.mkdirs()
    println "Bootstrap: created folder ${norm(EXT_DIR)}"
}
if (!SCRIPTS_PATH.isDirectory()) {
    SCRIPTS_PATH.mkdirs()
    println "Bootstrap: created folder ${norm(SCRIPTS_PATH)}"
}

// ---------- load & transform XML ----------
String xmlText = readUtf8(XML_FILE)

// 1) Replace @@BASE@@ with normalized BASE (always '/')
xmlText = xmlText.replace('@@BASE@@', norm(BASE))

// 2) Normalize all backslashes -> '/' to be OS-agnostic
xmlText = xmlText.replace('\\', '/')

// 3) Force/override these keys regardless of what's in the XML
Set<String> forceKeys = ['userPath', 'scriptsPath'] as Set
xmlText = removeEntries(xmlText, forceKeys)

// 4) Inject our authoritative entries
String forcedEntries = """\
  <entry key="userPath" value="${norm(USER_PATH)}"/>
  <entry key="scriptsPath" value="${norm(SCRIPTS_PATH)}"/>
""".stripIndent()
xmlText = injectEntries(xmlText, forcedEntries)

// ---------- write effective XML (debug) ----------
File tmp = File.createTempFile('QuPathPlus_effective_', '.xml')
writeUtf8(tmp, xmlText)
println "Bootstrap: wrote effective XML for debugging -> ${norm(tmp)}"

// ---------- import into QuPath ----------
try {
    def bytes = xmlText.getBytes(java.nio.charset.StandardCharsets.UTF_8)
    PathPrefs.importPreferences(new java.io.ByteArrayInputStream(bytes))
    println "Bootstrap: imported preferences."
    println "Bootstrap: userPath   = ${norm(USER_PATH)}"
    println "Bootstrap: scriptsPath = ${norm(SCRIPTS_PATH)}"
} catch (Throwable t) {
    println "ERROR: Failed to import preferences: ${t.getClass().getName()}: ${t.getMessage()}"
    t.printStackTrace()
}
