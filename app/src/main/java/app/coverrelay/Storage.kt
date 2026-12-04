package app.coverrelay

import android.content.Context
import android.os.storage.StorageManager
import app.coverrelay.core.Detect
import app.coverrelay.core.FrontEnd
import java.io.File

/** Finds front ends and ROM folders on internal storage and SD cards. */
class Storage(context: Context) {
    private val manager = context.getSystemService(StorageManager::class.java)
    val volumes: List<File> get() = manager.storageVolumes.mapNotNull { it.directory }

    fun detect(frontEnd: FrontEnd): File? = Detect.root(frontEnd, volumes)

    fun romRoots(): List<File> = volumes.flatMap { volume ->
        volume.listFiles()?.filter { it.isDirectory && it.name.lowercase() in setOf("roms", "games", "emulation") }.orEmpty()
            .map { File(it, "roms").takeIf { inner -> inner.isDirectory } ?: it }
    }
}
