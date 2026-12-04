package app.coverrelay.core

import java.io.File
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.io.Serializable

/** Everything read from storage, kept so that changing an option or reopening the app doesn't mean reading it again. */
class Snapshot(
    val roots: Map<FrontEnd, File>,
    val picked: Set<FrontEnd>,
    val libraries: Map<FrontEnd, Library>,
    val roms: RomIndex,
) : Serializable {
    fun save(file: File) {
        val temp = File(file.path + ".tmp")
        ObjectOutputStream(temp.outputStream().buffered()).use { it.writeObject(this) }
        temp.renameTo(file)
    }

    companion object {
        /** Null if there isn't one, or another version of the app saved it. */
        fun load(file: File): Snapshot? = runCatching { ObjectInputStream(file.inputStream().buffered()).use { it.readObject() as Snapshot } }.getOrNull()
    }
}
