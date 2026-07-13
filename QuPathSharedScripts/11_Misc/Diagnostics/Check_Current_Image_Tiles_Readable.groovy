/*************************************************************
 * Check that all tiles in the current image can be read.
 *
 * Inspired by Pete Bankhead's QuPath tile-check gist, rewritten here as a
 * small standalone diagnostic for this portable QuPath setup.
 *************************************************************/

import qupath.lib.gui.dialogs.Dialogs as GuiDialogs

boolean READ_IN_PARALLEL = false
int PRINT_EVERY_N_TILES = 500

def server = getCurrentServer()
if (server == null) {
    GuiDialogs.showErrorMessage("Tile check", "No image is open.")
    return
}

def tiles = server.getTileRequestManager().getAllTileRequests().toList()
if (tiles.isEmpty()) {
    GuiDialogs.showErrorMessage("Tile check", "No tile requests were found for the current image.")
    return
}

println "Checking ${tiles.size()} tiles for ${server.getMetadata().getName()}..."
long start = System.currentTimeMillis()
def failures = Collections.synchronizedList([])
def counter = new java.util.concurrent.atomic.AtomicInteger(0)

def checkTile = { tile ->
    int n = counter.incrementAndGet()
    if (PRINT_EVERY_N_TILES > 0 && (n == 1 || n % PRINT_EVERY_N_TILES == 0 || n == tiles.size()))
        println "Checked ${n}/${tiles.size()} tiles..."
    try {
        def img = server.readRegion(tile.getRegionRequest())
        if (img == null)
            failures << [tile: tile, error: "readRegion returned null"]
    } catch (Throwable t) {
        failures << [tile: tile, error: "${t.getClass().getSimpleName()}: ${t.getMessage()}"]
    }
}

if (READ_IN_PARALLEL)
    tiles.parallelStream().forEach { checkTile(it) }
else
    tiles.each { checkTile(it) }

double seconds = (System.currentTimeMillis() - start) / 1000.0
if (failures.isEmpty()) {
    GuiDialogs.showInfoNotification("Tile check", "All ${tiles.size()} tiles read successfully.")
    println String.format("All %d tiles read successfully in %.1f s.", tiles.size(), seconds)
} else {
    println "Failed tiles:"
    failures.each { f ->
        println "${f.tile} :: ${f.error}"
    }
    GuiDialogs.showErrorMessage("Tile check", "Failed to read ${failures.size()} of ${tiles.size()} tiles. See log.")
}
