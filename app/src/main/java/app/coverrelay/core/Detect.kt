package app.coverrelay.core

import java.io.File

/** Finds each front end's artwork on the given storage volumes. */
object Detect {
    fun root(frontEnd: FrontEnd, volumes: List<File>): File? = when (frontEnd) {
        FrontEnd.IISU -> volumes.map { File(it, "Android/media/com.iisulauncher/iiSULauncher") }
            .firstOrNull { it.isDirectory }?.let(IisuLayout::resolveRoot)
        FrontEnd.COCOON -> byContents(volumes, CocoonLayout)
        FrontEnd.ESDE -> volumes.map { File(it, "ES-DE") }.firstNotNullOfOrNull(::customEsdeMedia) ?: byContents(volumes, EsdeLayout)
        // It asks people to choose its folder, so they choose it here too.
        FrontEnd.RETROHRAI -> null
        // Its own folder is closed to other apps on most phones, so this often finds only one people chose for it.
        FrontEnd.NEOSTATION -> NeoStationLayout.find(volumes)
    }

    /** People name Cocoon's data folder themselves, so go by what's in it. The most recently used one wins. */
    private fun byContents(volumes: List<File>, layout: TypedLayout): File? {
        val folders = volumes.flatMap { it.listFiles()?.filter(File::isDirectory).orEmpty() }
        return folders.filter { layout.owns(File(it, "downloaded_media")) }
            .maxByOrNull { f -> f.listFiles()?.maxOfOrNull { it.lastModified() } ?: 0 }?.let(layout::resolveRoot)
            ?: folders.firstOrNull { it.name.equals(layout.defaultFolder, ignoreCase = true) }?.let(layout::resolveRoot)
            // Last, one level further in, such as Games/Cocoon. Last because it could be someone's backup.
            ?: folders.filter { it.name != "Android" }.flatMap { it.listFiles()?.filter(File::isDirectory).orEmpty() }
                .firstOrNull { layout.owns(File(it, "downloaded_media")) }?.let(layout::resolveRoot)
    }

    /** ES-DE can keep its media elsewhere, such as on the SD card. */
    private fun customEsdeMedia(esde: File): File? = runCatching {
        Regex("name=\"MediaDirectory\" value=\"([^\"]+)\"")
            .find(File(esde, "settings/es_settings.xml").readText())
            ?.let { File(it.groupValues[1]) }?.takeIf { it.isDirectory }
    }.getOrNull()
}
