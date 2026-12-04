package app.coverrelay.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Date
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EmulatorTest {
    @get:Rule val temp = TemporaryFolder()
    private val names = EmulatorNames(File("src/main/assets/emulators.tsv").readLines().asSequence())
    private val ra64 = "com.retroarch.aarch64"
    private fun put(path: String, text: String) = File(temp.root, path).apply { parentFile!!.mkdirs(); writeText(text) }
    private fun json(text: String) = text.trimIndent().replace('\'', '"')

    private fun iisu(): Choices {
        val tabs = JSONArray(json("""[
            {'filter': {'type': 'platform', 'platformId': 'megadrive', 'commandLabel': 'Genesis Plus GX core', 'packages': ['$ra64'],
             'command': '%PACKAGE%/x -e LIBRETRO /data/cores/genesis_plus_gx_libretro_android.so -e ROM %ROM%',
             'directoryUris': ['content://a/tree/primary%3AROMs/document/primary%3AROMs%2Fmegadrive']}},
            {'filter': {'type': 'platform', 'platformId': 'psx', 'commandLabel': 'DuckStation', 'packages': ['com.github.stenzek.duckstation'],
             'command': 'com.github.stenzek.duckstation/.EmulationActivity'}},
            {'filter': {'type': 'android'}}]"""))
        val rom = "content://a/tree/primary%3AROMs/document/primary%3AROMs%2Fmegadrive%2FSonic%20%2B%20Tails%20(Europe).zip"
        val roms = JSONObject().put(rom, JSONObject(json("{'command': 'a.ra32.ra32/b -e LIBRETRO /x/picodrive_libretro_android.so', 'commandLabel': 'PicoDrive core', 'emulatorPackage': 'com.retroarch.ra32'}")))
            .put("$rom.txt", JSONObject("{\"launchPreference\": \"Ask\"}"))
        val preferences = JSONObject().put("preferences", JSONObject()
            .put("tab_configs_json", JSONObject().put("value", tabs.toString())).put("rom_preference_v2_1", JSONObject().put("value", roms.toString())))
        ZipOutputStream(File(temp.root, "a.iisu-backup").outputStream()).use { zip ->
            mapOf("manifest.json" to "{\"createdAtEpochMs\": 5}", "settings/preferences.json" to "$preferences").forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray())
            }
        }
        return IisuEmulators(temp.root).read()!!
    }

    @Test fun `iiSU's emulators are read for systems and games`() {
        val read = iisu()
        assertEquals(Date(5), read.made)
        assertEquals(
            listOf(
                Chosen("megadrive", null, Emulator("genesis_plus_gx", listOf(ra64), "Genesis Plus GX")),
                Chosen("psx", null, Emulator(null, listOf("com.github.stenzek.duckstation"), "DuckStation")),
                Chosen("megadrive", "Sonic + Tails (Europe).zip", Emulator("picodrive", listOf("com.retroarch.ra32"), "PicoDrive")),
            ), read.chosen,
        )
        assertNull(IisuEmulators(temp.newFolder()).read())
    }

    @Test fun `RetroHrai's new backup only holds what changes`() {
        val old = put("Backups/retrobackup_1.retrobackup", json("""{'meta': {'schemaVersion': 1, 'createdAt': 9, 'includeScrapedMetadata': true},
            'platforms': [{'internalName': 'genesis'}, {'internalName': 'psx'}, {'internalName': 'all_collection'}],
            'platformEmulators': [{'platformKey': 'genesis', 'emulatorPackage': '$ra64', 'coreName': 'picodrive', 'isPrimary': true, 'playerUniqueId': 'genesis.ra64.picodrive'},
                {'platformKey': 'psx', 'emulatorPackage': 'com.github.stenzek.duckstation', 'isPrimary': true, 'playerUniqueId': 'psx.com.github.stenzek.duckstation'}],
            'romMetadata': [{'platformKey': 'genesis', 'fileName': 'Sonic + Tails (Europe).zip', 'isFavorite': true}, {'platformKey': 'genesis', 'fileName': 'Other.zip'}],
            'collections': [{'id': 1}], 'settings': {'preferences': [{'name': 'x'}]}}"""))
        val before = old.readText()
        val store = RetroHraiEmulators(old.parentFile!!, names)
        val plans = EmulatorPlan.make(iisu(), store.read()!!, FrontEnd.RETROHRAI, names)
        assertEquals(listOf("genesis" to true, "genesis" to true, "psx" to false), plans.map { it.system to it.copyable })
        assertEquals("genesis.ra32.picodrive", plans[1].to!!.id)

        val new = JSONObject(store.write(plans.filter { it.copyable }, Date(20)).readText())
        val emulators = new.getJSONArray("platformEmulators")
        assertEquals(listOf("picodrive" to false, "genesis_plus_gx" to true), (0 until emulators.length()).map { emulators.getJSONObject(it) }.map { it.getString("coreName") to it.getBoolean("isPrimary") })
        val game = new.getJSONArray("romMetadata").apply { assertEquals(1, length()) }.getJSONObject(0)
        assertTrue(game.getBoolean("isFavorite"))
        assertEquals("genesis.ra32.picodrive", game.getString("customPlayerUniqueId"))
        assertEquals(0, new.getJSONArray("platforms").length() + new.getJSONArray("collections").length() + new.getJSONObject("settings").getJSONArray("preferences").length())
        // The next one starts from RetroHrai!'s own backup, which hasn't changed, and takes this one's place.
        store.write(plans.filter { it.copyable }, Date(3000))
        assertEquals(before, old.readText())
        assertEquals(2, old.parentFile!!.list()!!.size)
    }

    @Test fun `Cocoon's new backup changes nothing else`() {
        val list = "<?xml version=\"1.0\"?>\n<gameList>\n\t<cocoon:defaultplayerid>__none__</cocoon:defaultplayerid>\n</gameList>\n"
        put("Cocoon/backups/b/categories/metadata/genesis/gamelist.xml", list)
        put("Cocoon/backups/b/categories/metadata/psx/gamelist.xml", list.replace("__none__", "psx.ra64.swanstation"))
        val other = "{\"identity\":{\"platform_id\":\"genesis\",\"file_name\":\"Other.zip\"},\"fields\":{\"playerId\":null,\"url\":\"a/b\"}}"
        put("Cocoon/backups/b/categories/metadata/metadata_v1.jsonl", "{\"format\":\"cocoon_metadata\",\"version\":3}\n$other\n${other.replace("Other", "Sonic + Tails (Europe)")}\n")
        put("Cocoon/backups/b/manifest.json", json("""{'format': 'cocoon_unified_backup', 'version': 1, 'created_at': 7,
            'payloads': [{'category': 'metadata', 'file_name': 'categories/metadata/metadata_v1.jsonl'}]}"""))
        val art = put("Cocoon/backups/art/.coverrelay", "")
        val cocoon = CocoonBackup(File(temp.root, "Cocoon/downloaded_media"))
        val read = cocoon.emulators(names)!!
        assertEquals(listOf(Chosen("psx", null, Emulator("swanstation", listOf(ra64), "SwanStation"))), read.chosen)

        val plans = EmulatorPlan.make(iisu(), read, FrontEnd.COCOON, names)
        assertEquals(listOf("genesis.ra64.genesis_plus_gx", "genesis.ra32.picodrive", "psx.com.github.stenzek.duckstation.legacy"), plans.map { it.to!!.id })
        val new = cocoon.setEmulators(plans.take(2), Date(20))
        assertEquals(list.replace("__none__", "genesis.ra64.genesis_plus_gx"), File(new, "categories/metadata/genesis/gamelist.xml").readText())
        assertEquals(list.replace("__none__", "psx.ra64.swanstation"), File(new, "categories/metadata/psx/gamelist.xml").readText())
        val games = File(new, "categories/metadata/metadata_v1.jsonl").readLines()
        // Cocoon doesn't restore a system's emulator, so each game gets it, except one with its own.
        assertEquals("genesis.ra64.genesis_plus_gx", JSONObject(games[1]).getJSONObject("fields").getString("playerId"))
        assertEquals("a/b", JSONObject(games[1]).getJSONObject("fields").getString("url"))
        assertEquals("genesis.ra32.picodrive", JSONObject(games[2]).getJSONObject("fields").getString("playerId"))
        // A backup made to show new art may still be waiting to be restored.
        assertTrue(art.exists())
        assertEquals(Date(7), cocoon.made())
        // Copying another one later keeps the first, until Cocoon makes a newer backup.
        val next = cocoon.setEmulators(plans.drop(2), Date(5000))
        assertEquals(list.replace("__none__", "genesis.ra64.genesis_plus_gx"), File(next, "categories/metadata/genesis/gamelist.xml").readText())
        assertEquals(list.replace("__none__", "psx.com.github.stenzek.duckstation.legacy"), File(next, "categories/metadata/psx/gamelist.xml").readText())
    }

    @Test fun `ES-DE's gamelists keep everything else and can be undone`() {
        val roms = File(temp.root, "ROMs")
        put("ROMs/megadrive/Europe/Sonic + Tails (Europe).zip", "")
        put("ROMs/psx/Game.chd", "")
        val list = "<?xml version=\"1.0\"?>\n<gameList>\n\t<game>\n\t\t<path>./Other &amp; One.zip</path>\n\t\t<name>Other</name>\n\t</game>\n</gameList>\n"
        val file = put("ES-DE/gamelists/megadrive/gamelist.xml", list)
        val store = EsdeEmulators(File(temp.root, "ES-DE"), RomIndex.scan(listOf(roms)), names)
        val plans = EmulatorPlan.make(iisu(), store.read(), FrontEnd.ESDE, names)
        // ES-DE opens Mega Drive games in Genesis Plus GX unless told otherwise.
        assertEquals(listOf(false, true, true), plans.map { it.copyable })

        val changes = plans.filter { it.copyable } + plans[0]
        val copier = Copier(File(temp.root, "undo"))
        val run = copier.run(store.write(changes, temp.newFolder()), "Emulators").also { assertEquals(emptyList<Failure>(), it.failures) }.run!!
        val text = file.readText()
        assertTrue(text.startsWith("<?xml version=\"1.0\"?>\n<alternativeEmulator>\n\t<label>Genesis Plus GX</label>\n</alternativeEmulator>\n<gameList>"))
        assertTrue("<name>Other</name>" in text && "<path>./Europe/Sonic + Tails (Europe).zip</path>" in text)
        assertEquals(changes.map { Chosen(it.system, it.file, it.to!!.emulator) }.toSet(), store.read().chosen.toSet())
        // Doing it again changes the same game and adds nothing.
        assertEquals(text, store.write(changes, temp.newFolder()).first { "megadrive" in it.target.path }.source.readText())
        copier.undo(run)
        assertEquals(list, file.readText())
        assertFalse(File(temp.root, "ES-DE/gamelists/psx").exists())
    }

    @Test fun `an emulator is found under each front end's own name`() {
        val mesen = Emulator("mesen", emptyList(), "Mesen")
        val phone = EmulatorNames(File("src/main/assets/emulators.tsv").readLines().asSequence(), setOf("com.retroarch.ra32", "org.ppsspp.ppsspp"))
        assertEquals("nes.ra64.mesen", names.match(FrontEnd.COCOON, "nes", mesen)!!.id)
        assertEquals("nes.ra32.mesen", phone.match(FrontEnd.RETROHRAI, "nes", mesen)!!.id)
        assertEquals("Mesen", names.match(FrontEnd.ESDE, "famicom", mesen.copy(packages = listOf(ra64)))!!.id)
        assertNull(names.match(FrontEnd.ESDE, "psx", mesen))
        // One ES-DE name covers PPSSPP Gold and PPSSPP, and opens the one that's installed.
        val psp = phone.find(FrontEnd.ESDE, "psp", "PPSSPP (Standalone)")!!
        assertEquals("psp.org.ppsspp.ppsspp", phone.match(FrontEnd.COCOON, "psp", psp)!!.id)
        // Having only a fallback in common doesn't make them the same.
        assertNull(names.match(FrontEnd.COCOON, "windows", names.find(FrontEnd.ESDE, "windows", "WinNative (Standalone)")!!))
        // ES-DE would open PPSSPP Gold if that's installed too.
        val both = EmulatorNames(File("src/main/assets/emulators.tsv").readLines().asSequence(), setOf("org.ppsspp.ppsspp", "org.ppsspp.ppssppgold"))
        assertNull(both.match(FrontEnd.ESDE, "psp", psp))
        // The name for just this app wins, even when the other would open it too.
        val thor = EmulatorNames(File("src/main/assets/emulators.tsv").readLines().asSequence(), setOf("me.magnum.melondualds"))
        val ds = Chosen("nds", null, Emulator(null, listOf("me.magnum.melondualds"), "melonDualDS"))
        val general = Chosen("nds", null, thor.find(FrontEnd.ESDE, "nds", "melonDS (Standalone)")!!)
        val plan = EmulatorPlan.make(Choices(null, setOf("nds"), listOf(ds)) { _, _ -> null }, Choices(null, setOf("nds"), listOf(general)) { _, _ -> null }, FrontEnd.ESDE, thor).single()
        assertEquals("WatermelonDS (Standalone)" to true, plan.to!!.id to plan.copyable)
        // "melonDS (Standalone)" lists this app too, but would open melonDS if that's installed.
        val dual = Emulator(null, listOf("me.magnum.melondualds"), "melonDualDS")
        assertEquals("WatermelonDS (Standalone)", names.match(FrontEnd.ESDE, "nds", dual)!!.id)
        assertFalse(names.find(FrontEnd.ESDE, "nds", "melonDS (Standalone)")!!.same(dual))
    }

    @Test fun `art goes in the folder RetroHrai has for that system`() {
        val known = names.systems(FrontEnd.RETROHRAI)
        names.systems(FrontEnd.COCOON).filter { id -> known.any { Systems.canonical(it) == id } }.forEach { assertTrue(it, RetroHraiLayout.system(it) in known) }
        assertEquals("coleco", RetroHraiLayout.system("colecovision"))
    }

    @Test fun `changed emulators stand out until they're copied`() {
        val memory = EmulatorMemory(temp.newFolder())
        val (before, mesen) = iisu() to Emulator("mesen", listOf(ra64), "Mesen")
        assertNull(memory.load(FrontEnd.IISU))
        memory.save(FrontEnd.IISU, before)
        assertEquals(before.chosen, memory.load(FrontEnd.IISU)!!.chosen)
        assertEquals(emptySet<Chosen>(), memory.changed(FrontEnd.IISU, before))

        val new = Chosen("psx", null, mesen)
        val after = Choices(Date(6), before.systems, before.chosen.map { if (it.system == "psx") new else it }) { _, _ -> null }
        memory.save(FrontEnd.IISU, after)
        assertEquals(setOf(new), memory.changed(FrontEnd.IISU, after))
        memory.copied(FrontEnd.IISU, listOf(new))
        assertEquals(emptySet<Chosen>(), memory.changed(FrontEnd.IISU, after))
    }

    @Test fun `an emulator with no match gets a suggestion, or whatever was chosen by hand`() {
        val phone = EmulatorNames(File("src/main/assets/emulators.tsv").readLines().asSequence(), setOf(ra64, "com.flycast.emulator"))
        val pizza = Chosen("megacd", null, Emulator(null, listOf("it.dbtecno.pizzaboyscpro"), "Pizza Boy SC Pro"))
        val from = Choices(null, emptySet(), listOf(pizza, Chosen("megadrive", null, Emulator("genesis_plus_gx", listOf(ra64), "Genesis Plus GX")))) { _, _ -> null }
        fun to(vararg chosen: Chosen) = Choices(null, setOf("segacd"), chosen.toList()) { _, _ -> null }
        val plan = EmulatorPlan.make(from, to(), FrontEnd.COCOON, phone).single()
        assertEquals("segacd.ra64.genesis_plus_gx" to true, plan.to!!.id to plan.guess)
        // It never replaces something already chosen.
        assertNull(EmulatorPlan.make(from, to(Chosen("segacd", null, Emulator("picodrive", listOf(ra64), "PicoDrive"))), FrontEnd.COCOON, phone).single().to)
        val byHand = EmulatorPlan.make(from, to(), FrontEnd.COCOON, phone) { _, _ -> "segacd.ra64.picodrive" }.single()
        assertEquals("segacd.ra64.picodrive" to false, byHand.to!!.id to byHand.guess)
        // The same emulator as a core instead of an app.
        assertEquals("dreamcast.com.flycast.emulator", phone.suggest(FrontEnd.COCOON, "dreamcast", Emulator("flycast_gles2", emptyList(), "Flycast"), emptyList(), emptyList())!!.id)
    }

    @Test fun `a front end's own list takes over from the one in the app`() {
        val rules = "<ruleList><emulator name='NEW'><rule type='androidpackage'><entry>com.new.app/.Main</entry></rule></emulator></ruleList>"
        fun system(name: String, command: String) = "<systemList><system><name>$name</name>$command</system></systemList>"
        val esde = EmulatorLists.esde(
            listOf(system("nes", "<command label='New (Standalone)'>%EMULATOR_NEW% x</command>"), system("nes", "<command label='Mesen'>%EMULATOR_RETROARCH% /cores/mesen_libretro_android.so</command>")).map { it.byteInputStream() },
            listOf(rules.byteInputStream()),
        )
        assertEquals(listOf(Known("nes", "New (Standalone)", Emulator(null, listOf("com.new.app"), "New"))), esde)
        val hrai = EmulatorLists.retroHrai(json("""{'platform': {'uniqueId': 'nes'}, 'playerList': [{'uniqueId': 'nes.ra64.mesen9', 'name': 'nes - x',
            'amStartArguments': '-n com.retroarch.aarch64/x -e LIBRETRO /data/cores/mesen9_libretro_android.so -e ROM {file.path}'}]}"""))
        val fresh = EmulatorNames(File("src/main/assets/emulators.tsv").readLines().asSequence(), emptySet(), mapOf(FrontEnd.ESDE to esde, FrontEnd.RETROHRAI to hrai))
        assertNull(fresh.match(FrontEnd.ESDE, "nes", Emulator("mesen", listOf(ra64), "Mesen")))
        assertEquals("nes.ra64.mesen9", fresh.match(FrontEnd.RETROHRAI, "nes", Emulator("mesen9", listOf(ra64), "Mesen 9"))!!.id)
        assertEquals("nes.ra64.mesen", fresh.match(FrontEnd.COCOON, "nes", Emulator("mesen", listOf(ra64), "Mesen"))!!.id)
    }
}
