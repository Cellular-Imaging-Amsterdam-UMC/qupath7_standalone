/*************************************************************
 * Initialize a practical set of user PathClasses for this standalone distro.
 * This updates the QuPath user class list after confirmation.
 *************************************************************/

import javafx.collections.FXCollections
import qupath.lib.gui.dialogs.Dialogs as GuiDialogs
import qupath.lib.gui.prefs.PathPrefs
import qupath.lib.objects.classes.PathClass

def names = [
    "Ignore",
    "Background",
    "Foreground",
    "Nuclei",
    "Cytoplasm",
    "Cells",
    "Spotiflow",
    "Training",
    "Validation",
    "Tumor",
    "Stroma",
    "Necrosis"
]

def message = "Replace the current user PathClass list with ${names.size()} common classes?"
if (!GuiDialogs.showConfirmDialog("Initialize classes", message)) {
    println "Class initialization cancelled."
    return
}

def classes = names.collect { PathClass.fromString(it) }
PathPrefs.userPathClassesProperty().set(FXCollections.observableArrayList(classes))

GuiDialogs.showInfoNotification("Initialize classes", "Updated user PathClasses.")
println "Updated user PathClasses: ${names.join(', ')}"
