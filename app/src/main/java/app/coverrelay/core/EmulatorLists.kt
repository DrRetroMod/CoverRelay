package app.coverrelay.core

import org.json.JSONObject
import org.w3c.dom.Element
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory

/** Reads the emulators a front end supports from its own files, which are newer than CoverRelay's list once it updates. */
object EmulatorLists {
    private val retroArch = Regex("%EMULATOR_([^%]+)%")
    private val esdeCore = Regex("/cores/(\\S+?)_libretro(?:_android)?\\.so")
    private val app = Regex("-n\\s+([^/\\s]+)/")
    private val core = Regex("LIBRETRO\\s+(?:\\S*/)?(\\S+?)(?:_libretro(?:_android)?\\.so)?(?:\\s|$)")

    private fun Element.all(tag: String) = getElementsByTagName(tag).let { found -> (0 until found.length).map { found.item(it) as Element } }
    private fun xml(file: InputStream) = file.use { DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(it).documentElement }

    /** ES-DE's es_systems.xml and es_find_rules.xml. Where people have made their own, those come first and take over. */
    fun esde(systems: List<InputStream>, rules: List<InputStream>): List<Known> {
        val apps = HashMap<String, List<String>>()
        rules.map(::xml).forEach { file ->
            file.all("emulator").forEach { emulator ->
                val packages = emulator.all("rule").filter { it.getAttribute("type") == "androidpackage" }.flatMap { it.all("entry") }.map { it.textContent.trim().substringBefore('/') }
                apps.putIfAbsent(emulator.getAttribute("name"), packages)
            }
        }
        return systems.map(::xml).flatMap { it.all("system") }.distinctBy { it.all("name").first().textContent.trim() }.flatMap { system ->
            system.all("command").mapNotNull { command ->
                val label = command.getAttribute("label").ifEmpty { return@mapNotNull null }
                val core = esdeCore.find(command.textContent)?.groupValues?.get(1)
                val packages = if (core != null) emptyList() else apps[retroArch.find(command.textContent)?.groupValues?.get(1)].orEmpty()
                if (core == null && packages.isEmpty()) return@mapNotNull null
                Known(system.all("name").first().textContent.trim(), label, Emulator(core, packages, label.removeSuffix(" (Standalone)")))
            }.distinctBy { it.id }
        }
    }

    /** One of RetroHrai!'s platform files. */
    fun retroHrai(file: String): List<Known> {
        val json = JSONObject(file)
        val system = json.optJSONObject("platform")?.getString("uniqueId") ?: return emptyList()
        val players = json.optJSONArray("playerList") ?: return emptyList()
        return (0 until players.length()).map { players.getJSONObject(it) }.mapNotNull { player ->
            val arguments = player.optString("amStartArguments")
            val app = app.find(arguments)?.groupValues?.get(1) ?: return@mapNotNull null
            val core = core.find(arguments)?.groupValues?.get(1)
            Known(system, player.getString("uniqueId"), Emulator(core, listOf(app), core ?: player.optString("name", app).replace(Regex("^\\S+ - "), "")))
        }
    }
}
