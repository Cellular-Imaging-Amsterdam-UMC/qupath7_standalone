/*************************************************************
 * Benchmark tile-reading speed for the current image.
 *
 * Useful when comparing local disk, network storage, OMERO, or different image
 * formats. Inspired by Pete Bankhead's QuPath tile benchmark gist.
 *************************************************************/

import qupath.lib.gui.dialogs.Dialogs as GuiDialogs

boolean READ_IN_PARALLEL = false
int MAX_TILES_TO_READ = 1000

def server = getCurrentServer()
if (server == null) {
    GuiDialogs.showErrorMessage("Tile benchmark", "No image is open.")
    return
}

def allTiles = server.getTileRequestManager().getAllTileRequests().toList()
if (allTiles.isEmpty()) {
    GuiDialogs.showErrorMessage("Tile benchmark", "No tile requests were found for the current image.")
    return
}

def tiles = MAX_TILES_TO_READ > 0 && allTiles.size() > MAX_TILES_TO_READ ?
        allTiles.subList(0, MAX_TILES_TO_READ) :
        allTiles

println "Benchmarking ${tiles.size()} of ${allTiles.size()} tiles for ${server.getMetadata().getName()}..."
long start = System.nanoTime()
def totalPixels = new java.util.concurrent.atomic.AtomicLong(0)

def readTile = { tile ->
    def img = server.readRegion(tile.getRegionRequest())
    if (img != null)
        totalPixels.addAndGet((long)img.getWidth() * (long)img.getHeight())
}

if (READ_IN_PARALLEL)
    tiles.parallelStream().forEach { readTile(it) }
else
    tiles.each { readTile(it) }

double seconds = (System.nanoTime() - start) / 1e9
double tilesPerSecond = tiles.size() / Math.max(seconds, 1e-9)
double megapixelsPerSecond = totalPixels.get() / 1e6 / Math.max(seconds, 1e-9)

println String.format("Elapsed: %.2f s", seconds)
println String.format("Tiles/s: %.1f", tilesPerSecond)
println String.format("Megapixels/s: %.1f", megapixelsPerSecond)
println "Parallel: ${READ_IN_PARALLEL}"

GuiDialogs.showInfoNotification("Tile benchmark", String.format("%.1f tiles/s, %.1f MP/s", tilesPerSecond, megapixelsPerSecond))
