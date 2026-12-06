package app.coverrelay.core

import app.coverrelay.UiState
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CoreTest {
    @get:Rule val temp = TemporaryFolder()
    private val iisu by lazy { temp.newFolder("iisu") }
    private val cocoon by lazy { temp.newFolder("cocoon") }
    private val esde by lazy { temp.newFolder("esde") }
    private val hrai by lazy { temp.newFolder("hrai") }
    private val neostation by lazy { temp.newFolder("neostation") }
    private val backups by lazy { File(temp.root, "backups") }

    private fun put(root: File, path: String, text: String = path) =
        File(root, path).apply { parentFile!!.mkdirs(); writeText(text) }

    private fun plan(
        from: FrontEnd, a: File, to: FrontEnd, b: File, replace: Boolean = false,
        roms: RomIndex = RomIndex.EMPTY,
    ) = Planner.plan(Layout.of(from).scan(a), Layout.of(to).scan(b), roms).let { if (replace) it.replacing() else it }

    /** With everything picked that "Replace all" would pick. */
    private fun List<GamePlan>.replacing(twins: Twins = Twins()) = map { game -> game.copy(items = game.options.filter { it.replaces.isEmpty() || !game.has(it.kind, it.source, twins) }) }

    private fun List<GamePlan>.targets(root: File) = flatMap { it.items }.map { it.target.relativeTo(root).path }.toSet()
    private fun List<GamePlan>.copy() = Copier(backups).run(flatMap { it.items }, "test")
    private fun tree(root: File) = root.walk().filter { it.isFile }.associate { it.relativeTo(root).path to it.readText() }

    @Test fun `iiSU to Cocoon uses Cocoon platform ids and flattens subfolders`() {
        put(iisu, "megadrive/Lantern (Europe)/icon.png")
        put(iisu, "megadrive/Lantern (Europe)/title.png")
        put(iisu, "megadrive/Lantern (Europe)/hero_2.png")
        put(iisu, "megadrive/Lantern (Europe)/hero_01.jpg")
        put(iisu, "gc/More/icon.png")
        put(iisu, "gc/More/Pocket Reef/icon.png")
        assertEquals(
            setOf("genesis/icon/Lantern (Europe).png", "genesis/logo/Lantern (Europe).png", "genesis/hero/Lantern (Europe).jpg", "gc/icon/Pocket Reef.png"),
            plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon).targets(cocoon),
        )
    }

    @Test fun `Super Game Boy stays its own system everywhere`() {
        put(iisu, "sgb/Kirby/icon.png")
        put(iisu, "gb/Kirby/icon.png")
        assertEquals(setOf("sgb/icon/Kirby.png", "gb/icon/Kirby.png"), plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon).targets(cocoon))
        assertEquals(setOf("sgb/covers/Kirby.png", "gb/covers/Kirby.png"), plan(FrontEnd.IISU, iisu, FrontEnd.ESDE, esde).targets(esde))
        put(cocoon, "sgb/logo/Kirby.png")
        assertEquals(setOf("sgb/Kirby/title.png"), plan(FrontEnd.COCOON, cocoon, FrontEnd.IISU, iisu).targets(iisu))
    }

    @Test fun `iiSU to ES-DE keeps the ROM folder structure`() {
        put(iisu, "gc/More/Pocket Reef/icon.png")
        assertEquals(setOf("gc/covers/More/Pocket Reef.png"), plan(FrontEnd.IISU, iisu, FrontEnd.ESDE, esde).targets(esde))
    }

    @Test fun `Cocoon to iiSU follows the ROM's real folder`() {
        put(cocoon, "genesis/icon/Lantern (Europe).png")
        put(cocoon, "nes/icon/Kirby.png")
        put(cocoon, "megadrive/icon/Orphan.png") // Cocoon never reads this folder.
        val roms = temp.newFolder("roms")
        put(roms, "megadrive/Lantern (Europe).md")
        put(roms, "nes/Revisions/Kirby.nes")
        assertEquals(
            setOf("megadrive/Lantern (Europe)/icon.png", "nes/Revisions/Kirby/icon.png"),
            plan(FrontEnd.COCOON, cocoon, FrontEnd.IISU, iisu, roms = RomIndex.scan(listOf(roms))).targets(iisu),
        )
    }

    @Test fun `without ROMs, Cocoon to iiSU uses the folder name iiSU already has`() {
        put(cocoon, "genesis/icon/Lantern.png")
        put(iisu, "megadrive/Sonic/icon.png")
        assertEquals(setOf("megadrive/Lantern/icon.png"), plan(FrontEnd.COCOON, cocoon, FrontEnd.IISU, iisu).targets(iisu))
    }

    @Test fun `skips games missing from the ROM folder, but only for systems it has`() {
        put(iisu, "gc/Owned/icon.png")
        put(iisu, "gc/Deleted/icon.png")
        put(iisu, "wii/Elsewhere/icon.png")
        val roms = temp.newFolder("roms")
        put(roms, "gc/Owned.rvz")
        File(roms, "wii").mkdirs()
        assertEquals(
            setOf("gc/icon/Owned.png", "wii/icon/Elsewhere.png"),
            plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon, roms = RomIndex.scan(listOf(roms))).targets(cocoon),
        )
    }

    @Test fun `finds Cocoon whatever its folder is called`() {
        val volume = temp.newFolder("volume")
        File(volume, "Cocoon").mkdirs()
        put(volume, "Cacoon/downloaded_media/gc/hero/Quest.png")
        put(volume, "ES-DE/downloaded_media/gc/covers/Quest.png")
        assertEquals(File(volume, "Cacoon/downloaded_media"), Detect.root(FrontEnd.COCOON, listOf(volume)))
        assertEquals(File(volume, "ES-DE/downloaded_media"), Detect.root(FrontEnd.ESDE, listOf(volume)))
    }

    @Test fun `iiSU art goes where the game's art already is, ES-DE follows the ROM`() {
        val roms = temp.newFolder("roms")
        put(roms, "megadrive/Revisions/Lantern.zip")
        val index = RomIndex.scan(listOf(roms))
        put(iisu, "megadrive/Lantern/title.png")
        put(cocoon, "genesis/icon/Lantern.png")
        assertEquals(setOf("megadrive/Lantern/icon.png"), plan(FrontEnd.COCOON, cocoon, FrontEnd.IISU, iisu, roms = index).targets(iisu))
        assertEquals(setOf("megadrive/marquees/Revisions/Lantern.png"), plan(FrontEnd.IISU, iisu, FrontEnd.ESDE, esde, roms = index).targets(esde))
    }

    @Test fun `finds ROMs in holding folders and other systems' folders`() {
        val roms = temp.newFolder("roms")
        put(roms, "Dumped Roms/wiiu/Bayonetta.wua")
        put(roms, "wiiu/Other.wua")
        put(roms, " neogeo/bermudatj.zip")
        put(roms, "fbneo/something.zip")
        put(iisu, "wiiu/Bayonetta/icon.png")
        put(iisu, "fbneo/bermudatj/icon.png")
        val index = RomIndex.scan(listOf(roms), listOf("wiiu", "fbneo", "neogeo"))
        assertEquals(
            setOf("wiiu/icon/Bayonetta.png", "fbneo/icon/bermudatj.png"),
            plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon, roms = index).targets(cocoon),
        )
    }

    @Test fun `a multi-disc game's folder still counts as a game`() {
        put(iisu, "psx/GT2/icon.png")
        put(iisu, "psx/GT2/GT2 (Disc 1)/icon.png")
        assertEquals(setOf("psx/icon/GT2.png", "psx/icon/GT2 (Disc 1).png"), plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon).targets(cocoon))
    }

    @Test fun `ignores sync conflicts, temp files, macOS files and alternates`() {
        put(cocoon, "gc/icon/Quest.sync-conflict-20260829-104518-IMCDVDD.png")
        put(cocoon, "gc/icon/.syncthing.Quest.png.tmp")
        put(cocoon, "gc/icon/._Quest.png")
        put(cocoon, "gc/icon/Empty.png", "")
        put(cocoon, "gc/hero/Quest__hero_2.png")
        put(cocoon, "gc/screenshot_title/Quest__tmp_2157.jpg")
        put(iisu, "gc/Quest/icon (alt).png")
        assertTrue(CocoonLayout.scan(cocoon).games.isEmpty())
        assertTrue(IisuLayout.scan(iisu).games.isEmpty())
    }

    @Test fun `filling gaps never touches existing art, and replace skips identical art`() {
        put(iisu, "gc/A/icon.png", "mine")
        put(iisu, "gc/B/icon.png", "same")
        put(cocoon, "gc/icon/A.jpg", "scraped")
        put(cocoon, "gc/icon/B.png", "same")
        assertEquals(emptySet<String>(), plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon).targets(cocoon))
        assertEquals(setOf("gc/icon/A.jpg"), plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon, replace = true).targets(cocoon))
    }

    @Test fun `replace swaps out every variant, and undo restores the original state exactly`() {
        put(iisu, "gc/A/icon.png", "mine")
        put(iisu, "ps2/New/title.png", "new logo")
        put(cocoon, "gc/icon/A.jpg", "scraped jpg")
        put(cocoon, "gc/icon/A.png", "scraped png")
        val before = tree(cocoon)
        assertEquals(2, plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon, replace = true).copy().copied)
        assertEquals(mapOf("gc/icon/A.jpg" to "mine", "gc/icon/A.png" to "mine", "ps2/logo/New.png" to "new logo"), tree(cocoon))

        val copier = Copier(backups)
        assertEquals(UndoResult(2, 0), copier.undo(copier.runs().single()))
        assertEquals(before, tree(cocoon))
        assertFalse(File(cocoon, "ps2").exists())
        assertTrue(copier.runs().isEmpty())
    }

    @Test fun `replaced art keeps its filename and type only in Cocoon, RetroHrai! and NeoStation`() {
        val twins = Twins(File(temp.root, "converted"))
        val copier = Copier(backups, twins) { source, target, type -> target.writeText("$type of ${source.readText()}") }
        fun roots(f: FrontEnd) = mapOf(FrontEnd.IISU to iisu, FrontEnd.COCOON to cocoon, FrontEnd.ESDE to esde, FrontEnd.RETROHRAI to hrai, FrontEnd.NEOSTATION to neostation).getValue(f)
        fun path(f: FrontEnd, name: String, ext: String) = when (f) {
            FrontEnd.IISU -> "gc/$name/icon.$ext"; FrontEnd.COCOON -> "gc/icon/$name.$ext"; FrontEnd.ESDE, FrontEnd.RETROHRAI -> "gc/covers/$name.$ext"; FrontEnd.NEOSTATION -> "gc/box2d/$name.$ext"
        }
        for (from in FrontEnd.entries) for (to in FrontEnd.entries - from) for ((a, b) in listOf("png" to "jpg", "jpg" to "png", "webp" to "png", "png" to "png", "jpg" to "jpeg")) {
            listOf(from, to).forEach { f -> roots(f).listFiles()!!.forEach { it.deleteRecursively() } }
            put(roots(from), path(from, "A", a), "new art $from$to$a$b")
            put(roots(to), path(to, "A", b), "old")
            val replace = { Planner.plan(Layout.of(from).scan(roots(from)), Layout.of(to).scan(roots(to)), RomIndex.EMPTY).replacing(twins).flatMap { it.items } }
            assertEquals(1, copier.run(replace(), "test").copied)
            val keeps = to == FrontEnd.COCOON || to == FrontEnd.RETROHRAI || to == FrontEnd.NEOSTATION
            val same = a == b || b == "jpeg" || !keeps
            val now = path(to, "A", if (keeps) b else a)
            assertEquals(mapOf(now to (if (same) "" else "$b of ") + "new art $from$to$a$b"), tree(roots(to)))
            // A converted image still counts as the same art, even after a restart.
            assertTrue(replace().isEmpty())
            assertTrue(Twins(File(temp.root, "converted")).same(File(roots(from), path(from, "A", a)), File(roots(to), now)))
            copier.undo(copier.runs().first())
            assertEquals(mapOf(path(to, "A", b) to "old"), tree(roots(to)))
        }
    }

    @Test fun `a jpg made from a png is replaced by the png in ES-DE`() {
        val twins = Twins()
        val copier = Copier(backups, twins)
        val source = put(iisu, "switch/A/icon.png", "the png")
        twins.remember(source, put(esde, "switch/covers/A.jpg", "made by an earlier version"))
        val replace = { Planner.plan(Layout.of(FrontEnd.IISU).scan(iisu), Layout.of(FrontEnd.ESDE).scan(esde), RomIndex.EMPTY).replacing(twins).flatMap { it.items } }
        assertEquals(1, copier.run(replace(), "test").copied)
        assertEquals(mapOf("switch/covers/A.png" to "the png"), tree(esde))
        assertTrue(replace().isEmpty())
    }

    @Test fun `a hero made into a jpg is replaced by its png in iiSU`() {
        val twins = Twins()
        val source = put(esde, "switch/fanart/A.png", "the png")
        twins.remember(source, put(iisu, "switch/A/hero_1.jpg", "made by an earlier version"))
        put(iisu, "switch/A/hero_2.png", "another")
        val replace = { Planner.plan(Layout.of(FrontEnd.ESDE).scan(esde), Layout.of(FrontEnd.IISU).scan(iisu), RomIndex.EMPTY).replacing(twins).flatMap { it.items } }
        assertEquals(1, Copier(backups, twins).run(replace(), "test").copied)
        assertEquals(mapOf("switch/A/hero_1.png" to "the png", "switch/A/hero_2.png" to "another"), tree(iisu))
        assertTrue(replace().isEmpty())
    }

    @Test fun `save as png never converts, whatever Cocoon had`() {
        for (there in listOf(listOf("jpg"), listOf("jpeg"), listOf("webp"), listOf("png"), listOf("png", "jpg"))) for (made in listOf(true, false)) {
            listOf(iisu, cocoon, backups).forEach { dir -> dir.listFiles()?.forEach { it.deleteRecursively() } }
            val twins = Twins()
            val source = put(iisu, "gc/A/icon.png", "the png")
            there.forEach { type -> put(cocoon, "gc/icon/A.$type", "old $type").let { if (made && type != "png") twins.remember(source, it) } }
            val before = tree(cocoon)
            val game = plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon).single()
            val s = UiState(games = listOf(game), picks = mapOf(game.id to setOf(ArtKind.ICON)), keepPng = true)
            val item = s.toCopy(game).single()
            val copier = Copier(backups, twins) { _, _, _ -> error("$there: it was converted") }
            val result = copier.run(listOf(item), "test", already = { game.has(it.kind, it.source, twins, it.anyType) })
            assertEquals("$there", emptyList<Failure>(), result.failures)
            assertEquals("$there", mapOf("gc/icon/A.png" to "the png"), tree(cocoon))
            copier.undo(copier.runs().first())
            assertEquals("$there, undone", before, tree(cocoon))
        }
    }

    @Test fun `a png called jpg in Cocoon gets its own type back`() {
        val png = "\u0089PNG and enough bytes to tell".toByteArray(Charsets.ISO_8859_1)
        put(cocoon, "switch/logo/A.jpg").writeBytes(png)
        put(cocoon, "switch/icon/A.jpg").writeBytes(png)
        // Copied by an earlier version, still with the wrong name.
        put(esde, "switch/covers/A.jpg").writeBytes(png)
        for ((to, root, names) in listOf(Triple(FrontEnd.ESDE, esde, setOf("switch/covers/A.png", "switch/marquees/A.png")), Triple(FrontEnd.IISU, iisu, setOf("switch/A/icon.png", "switch/A/title.png")))) {
            val replace = { plan(FrontEnd.COCOON, cocoon, to, root, replace = true) }
            assertEquals(2, replace().copy().copied)
            assertEquals(names, tree(root).keys)
            assertTrue(names.all { File(root, it).readBytes().contentEquals(png) })
            assertTrue(replace().flatMap { it.items }.isEmpty())
        }
    }

    @Test fun `every mix of image types into ES-DE`() {
        val types = listOf("png", "jpg", "webp", "jpeg")
        val already = listOf(emptyList<String>()) + types.map { listOf(it) } + listOf(listOf("png", "jpg"), listOf("jpg", "webp"))
        for (from in types) for (there in already) for (how in listOf("other art", "converted from it", "identical")) {
            val case = "$from over $there ($how)"
            listOf(iisu, esde, backups).forEach { dir -> dir.listFiles()?.forEach { it.deleteRecursively() } }
            val twins = Twins()
            val copier = Copier(backups, twins) { _, _, _ -> error("$case was converted") }
            val source = put(iisu, "switch/A/icon.$from", "new art")
            there.forEach { type ->
                val old = put(esde, "switch/covers/A.$type", if (how == "identical") "new art" else "$how, as $type")
                if (how == "converted from it") twins.remember(source, old)
            }
            val before = tree(esde)
            val replace = { Planner.plan(Layout.of(FrontEnd.IISU).scan(iisu), Layout.of(FrontEnd.ESDE).scan(esde), RomIndex.EMPTY).replacing(twins).flatMap { it.items } }
            val result = copier.run(replace(), "test")
            assertEquals(case, emptyList<Failure>(), result.failures)
            // ES-DE ends up with the image itself, unless it already had the same art as good or better.
            val kept = there.isNotEmpty() && how != "other art" && (there == listOf("png") || (from != "png" && "jpeg" !in there))
            assertEquals(case, if (kept) before else mapOf("switch/covers/A.${if (from == "jpeg") "jpg" else from}" to "new art"), tree(esde))
            assertTrue("$case, again", replace().isEmpty())
            copier.runs().forEach { copier.undo(it) }
            assertEquals("$case, undone", before, tree(esde))
        }
    }

    @Test fun `one image replaces both a png and a jpg in ES-DE`() {
        put(iisu, "gc/A/icon.png", "new")
        put(esde, "gc/covers/A.png", "old png")
        put(esde, "gc/covers/A.jpg", "old jpg")
        val copier = Copier(backups)
        assertEquals(1, copier.run(plan(FrontEnd.IISU, iisu, FrontEnd.ESDE, esde, replace = true).flatMap { it.items }, "test").copied)
        assertEquals(mapOf("gc/covers/A.png" to "new"), tree(esde))
        copier.undo(copier.runs().first())
        assertEquals(mapOf("gc/covers/A.png" to "old png", "gc/covers/A.jpg" to "old jpg"), tree(esde))
    }

    @Test fun `undo leaves art changed since the copy and keeps its backup`() {
        put(iisu, "gc/A/icon.png", "mine")
        val target = put(cocoon, "gc/icon/A.png", "scraped")
        val run = plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon, replace = true).copy().run!!
        target.writeText("edited afterwards")
        assertEquals(UndoResult(0, 1), Copier(backups).undo(run))
        assertEquals("edited afterwards", target.readText())
        assertTrue(run.walk().any { it.isFile && it.readText() == "scraped" })
    }

    @Test fun `a source that vanishes fails cleanly and leaves existing art in place`() {
        val source = put(iisu, "gc/A/icon.png", "mine")
        put(cocoon, "gc/icon/A.png", "scraped")
        val plan = plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon, replace = true)
        source.delete()
        val result = plan.copy()
        assertEquals(0, result.copied)
        assertEquals(1, result.failures.size)
        assertEquals(mapOf("gc/icon/A.png" to "scraped"), tree(cocoon))
    }

    @Test fun `a run cut off after moving the old file can still be undone`() {
        val original = put(cocoon, "gc/icon/A.png", "scraped")
        val run = File(backups, "2026-01-01").apply { mkdirs() }
        File(run, "journal.txt").writeText("OLD\t${original.path}\t0-0.png\nNEW\t${original.path}\t4")
        original.renameTo(File(run, "0-0.png"))
        Copier(backups).undo(run)
        assertEquals("scraped", original.readText())
    }

    @Test fun `cancelling keeps what was copied and can be undone`() {
        listOf("A", "B", "C").forEach { put(iisu, "gc/$it/icon.png") }
        val items = plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon).flatMap { it.items }
        var done = 0
        val result = Copier(backups).run(items, "test", cancelled = { done == 1 }) { done = it }
        assertEquals(1, result.copied)
        assertTrue(result.cancelled)
    }

    @Test fun `old backups can be trimmed or cleared, and only those`() {
        val copier = Copier(backups)
        val runs = listOf("A", "B", "C").map { name ->
            put(iisu, "gba/$name/icon.png", "new $name")
            put(cocoon, "gba/icon/$name.png", "old $name")
            plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon, replace = true).copy().run!!.also { Thread.sleep(5) }
        }
        put(backups, "mine/photo.png")
        assertEquals(3, copier.backups().copies)
        assertTrue(copier.trim(2))
        assertEquals(listOf(runs[2], runs[1]), copier.runs())
        copier.undo(runs[2])
        assertEquals("old C", tree(cocoon)["gba/icon/C.png"])
        assertEquals("new A", tree(cocoon)["gba/icon/A.png"])
        assertTrue(copier.runs() == listOf(runs[1]))
        put(backups, "2999-01-01-000000-000/journal.txt")
        assertTrue(copier.trim(1, latest = runs[1]))
        assertEquals(listOf(runs[1]), copier.runs())
        assertTrue(copier.clear())
        assertEquals(Backups(), copier.backups())
        assertEquals(setOf("mine/photo.png", ".nomedia"), tree(backups).keys)
        assertEquals("new B", tree(cocoon)["gba/icon/B.png"])
    }

    @Test fun `finds the media folder from any sensible pick`() {
        val consoles = File(temp.root, "com.iisulauncher/iiSULauncher/assets/media/roms/consoles").apply { mkdirs() }
        generateSequence(consoles) { it.parentFile }.take(6).forEach { assertEquals(consoles, IisuLayout.resolveRoot(it)) }
        val media = File(temp.root, "Cocoon/downloaded_media").apply { mkdirs() }
        assertEquals(media, CocoonLayout.resolveRoot(media))
        assertEquals(media, CocoonLayout.resolveRoot(media.parentFile!!))
        assertNull(CocoonLayout.resolveRoot(temp.newFolder("Music")))
    }

    @Test fun `a hand-picked folder is checked before it's used`() {
        val volume = temp.newFolder("picks")
        put(volume, "ES-DE/downloaded_media/gc/covers/Quest.png")
        put(volume, "Mine/downloaded_media/gc/icon/Quest.png")
        val fresh = File(volume, "Fresh").apply { mkdirs() }
        assertEquals(Pick.Belongs(FrontEnd.ESDE), CocoonLayout.check(File(volume, "ES-DE")))
        assertEquals(Pick.Belongs(FrontEnd.COCOON), IisuLayout.check(File(volume, "Mine")))
        assertEquals(Pick.Found(File(volume, "Mine/downloaded_media")), CocoonLayout.check(File(volume, "Mine")))
        assertEquals(Pick.Empty(File(fresh, "downloaded_media")), CocoonLayout.check(fresh))
        assertEquals(Pick.Wrong, IisuLayout.check(fresh))
    }

    @Test fun `finds artwork one folder further in, but prefers the top level`() {
        val volume = temp.newFolder("nested")
        put(volume, "Games/Cocoon/downloaded_media/gc/icon/Quest.png")
        assertEquals(File(volume, "Games/Cocoon/downloaded_media"), Detect.root(FrontEnd.COCOON, listOf(volume)))
        File(volume, "Cocoon").mkdirs()
        assertEquals(File(volume, "Cocoon/downloaded_media"), Detect.root(FrontEnd.COCOON, listOf(volume)))
    }

    @Test fun `what was read can be saved and used again`() {
        val volume = temp.newFolder("saved")
        put(volume, "Cocoon/downloaded_media/gc/icon/Quest.png")
        put(volume, "Roms/gc/Quest.iso")
        val root = File(volume, "Cocoon/downloaded_media")
        val library = CocoonLayout.scan(root)
        val file = File(temp.root, "snapshot")
        assertNull(Snapshot.load(file))
        Snapshot(mapOf(FrontEnd.COCOON to root), emptySet(), mapOf(FrontEnd.COCOON to library), RomIndex.scan(listOf(File(volume, "Roms")), library.systems)).save(file)
        val loaded = Snapshot.load(file)!!
        assertEquals(library.games, loaded.libraries.getValue(FrontEnd.COCOON).games)
        assertEquals(1, loaded.roms.find("gc", "Quest").size)
        assertTrue(loaded.roms.lacks("gc", "Orbit"))
        file.writeText("from another version")
        assertNull(Snapshot.load(file))
    }

    @Test fun `lists every game once, including those with nothing to copy`() {
        put(iisu, "gba/Done/icon.png")
        put(iisu, "gba/More/icon.png")
        put(iisu, "gba/More/Emerald/icon.png")
        put(iisu, "sfc/Marble/icon.png")
        put(iisu, "snes/Marble/icon.png")
        put(iisu, "snes/Marble/title.png")
        put(cocoon, "gba/icon/Done.png")
        put(cocoon, "gba/icon/Extra.png")
        val games = plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon)
        assertEquals(listOf("Done" to 0, "Emerald" to 1, "Extra" to 0, "Marble" to 2), games.map { it.target.name to it.items.size })
    }

    private val UiState.every get() = availableKinds.toSet()
    private fun UiState.missing(kinds: Set<ArtKind> = every) = select(kinds, copyable(kinds, false))
    private fun UiState.replaced(kinds: Set<ArtKind> = every) = select(kinds, copyable(kinds, true))

    @Test fun `selecting a kind asks when it could replace art`() {
        listOf("gba/A", "gba/B", "gba/C").forEach { put(iisu, "$it/icon.png", it); put(iisu, "$it/title.png") }
        put(cocoon, "gba/icon/B.png", "old")
        put(cocoon, "gba/icon/C.png", "gba/C")
        val icon = setOf(ArtKind.ICON)
        val start = UiState(games = plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon))
        val c = start.games.last()
        assertTrue(c.has(ArtKind.ICON, c.source.file(ArtKind.ICON)!!, Twins()))
        // Nothing to replace, so one press is enough. Icons have to ask, and so does selecting everything.
        assertEquals(3, start.toggle(setOf(ArtKind.LOGO))!!.items.size)
        assertNull(start.toggle(icon))
        assertNull(start.toggle(start.every))
        assertEquals(1, start.missing(icon).items.size)
        val all = start.replaced(icon)
        assertEquals(listOf("A", "B", "C"), all.items.map { it.target.nameWithoutExtension })
        // One press clears it again. With only the missing ones ticked, it asks, so replacing is still on offer.
        assertTrue(all.toggle(icon)!!.items.isEmpty())
        assertEquals(true, start.missing(icon).columns[ArtKind.ICON])
        assertNull(start.missing(icon).toggle(icon))
        assertFalse(start.missing().allTicked)
        assertTrue(start.replaced().allTicked)
        // What's already the same is skipped while copying.
        val games = all.games.flatMap { game -> game.options.map { it to game } }.toMap()
        val result = Copier(backups).run(all.items, "test", already = { games.getValue(it).has(it.kind, it.source, Twins()) })
        assertEquals(2 to 1, result.copied to result.skipped)
        assertEquals("gba/B", File(cocoon, "gba/icon/B.png").readText())
    }

    @Test fun `nothing is selected at first, and selecting a kind covers the games on screen`() {
        listOf("gba/A", "gba/B", "gc/C").forEach { put(iisu, "$it/icon.png"); put(iisu, "$it/title.png") }
        put(cocoon, "gba/icon/B.png", "old")
        val start = UiState(games = plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon), pickedSystem = "gba")
        assertTrue(start.items.isEmpty())
        fun UiState.names() = items.map { "${it.kind.label} ${it.target.nameWithoutExtension}" }

        // Art that's already there isn't picked by accident.
        val icons = start.missing(setOf(ArtKind.ICON))
        assertEquals(listOf("Icon A"), icons.names())
        assertEquals(mapOf(ArtKind.ICON to true, ArtKind.LOGO to false), icons.columns)
        assertTrue(icons.select(setOf(ArtKind.ICON), emptyMap()).items.isEmpty())
        // Another system's ticks stay.
        val both = icons.copy(pickedSystem = "gc").toggle(setOf(ArtKind.ICON))!!
        assertEquals(listOf("Icon A", "Icon C"), both.names())
        assertEquals(listOf("Icon A"), both.toggle(setOf(ArtKind.ICON))!!.names())
        // Every system at once.
        assertEquals(listOf("Icon A", "Icon C"), start.copy(everySystem = true).missing(setOf(ArtKind.ICON)).names())
        // Select all, from some already selected, then none.
        val all = icons.missing()
        assertEquals(listOf("Icon A", "Logo A", "Logo B"), all.names())
        assertFalse(all.allTicked)
        assertTrue(all.select(all.every, emptyMap()).items.isEmpty())
        // A gap that's filled in the meantime isn't then replaced. An explicit replacement stays.
        val replaceB = all.toggleImage(all.games.single { it.target.name == "B" }, ArtKind.ICON)
        put(cocoon, "gba/icon/A.png", "just added")
        assertEquals(listOf("Logo A", "Icon B", "Logo B"), replaceB.matched(plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon)).names())
    }

    @Test fun `single images can be picked, even over existing art`() {
        listOf("icon", "title", "hero_1").forEach { put(iisu, "gba/Full/$it.png"); put(iisu, "gba/New/$it.png") }
        listOf("icon", "logo", "hero").forEach { put(cocoon, "gba/$it/Full.png", "old $it") }
        val start = UiState(games = plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon))
        val (full, new) = start.games

        val one = start.toggleImage(full, ArtKind.HERO)
        assertEquals(listOf(ArtKind.HERO), one.items.map { it.kind })
        assertEquals("old hero", one.items.single().replaces.single().readText())
        assertEquals(listOf(ArtKind.ICON, ArtKind.HERO), one.toggleImage(full, ArtKind.ICON).ticked(full).map { it.kind })
        assertTrue(one.toggleImage(full, ArtKind.HERO).items.isEmpty())

        // A whole game, on and off again. With nothing missing, that means replacing all of it.
        assertEquals(3, start.toggleGame(full).ticked(full).size)
        assertTrue(start.toggleGame(full).toggleGame(full).items.isEmpty())
        assertEquals(3, start.toggleGame(new).items.size)
        // Select all never starts replacing things by itself.
        assertTrue(start.missing().ticked(full).isEmpty())
    }

    @Test fun `changing From or To keeps the game and system`() {
        listOf("gba/A", "megadrive/A", "megadrive/B", "psx/C").forEach { put(iisu, "$it/icon.png") }
        put(cocoon, "genesis/icon/B.png")
        val toCocoon = plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon)
        val toIisu = plan(FrontEnd.COCOON, cocoon, FrontEnd.IISU, iisu)
        val toEsde = plan(FrontEnd.IISU, iisu, FrontEnd.ESDE, esde)

        val start = UiState(games = toCocoon, pickedSystem = "genesis", focused = toCocoon.single { it.target.name == "B" }.id)
        val back = start.route(FrontEnd.COCOON, FrontEnd.IISU).matched(toIisu)
        assertEquals("megadrive" to "B", back.system to back.game!!.target.name)
        // Two changes in a row, before the first has been matched.
        val twice = start.route(FrontEnd.COCOON, FrontEnd.IISU).route(FrontEnd.IISU, FrontEnd.ESDE).matched(toEsde)
        assertEquals("megadrive" to "B", twice.system to twice.game!!.target.name)
        // Passing through a front end with no art.
        val through = start.route(FrontEnd.ESDE, FrontEnd.IISU).matched(emptyList()).route(FrontEnd.COCOON, FrontEnd.IISU).matched(toIisu)
        assertEquals("megadrive" to "B", through.system to through.game!!.target.name)
        // Every system stays every system.
        val all = start.copy(everySystem = true).route(FrontEnd.COCOON, FrontEnd.IISU).matched(toIisu)
        assertEquals(null to "B", all.system to all.game!!.target.name)
        // Reading storage again moves nothing.
        assertEquals("psx", back.copy(pickedSystem = "psx").matched(toIisu).system)
    }

    @Test fun `one of several heroes can be chosen`() {
        listOf("hero_1.png", "hero_2.jpg", "hero_10.png", "icon.png").forEach { put(iisu, "gba/A/$it") }
        val start = UiState(games = plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon))
        val game = start.games.single()
        val heroes = game.source.series.getValue(ArtKind.HERO)
        assertEquals(listOf("hero_1.png", "hero_2.jpg", "hero_10.png"), heroes.map { it.name })
        assertEquals(setOf(ArtKind.HERO), game.source.series.keys)

        fun UiState.hero() = ticked(game).singleOrNull { it.kind == ArtKind.HERO }
        val second = start.choose(game, ArtKind.HERO, heroes[1])
        assertEquals(heroes[1], second.hero()!!.source)
        assertEquals("A.jpg", second.hero()!!.target.name)
        assertEquals(1, second.items.size)
        assertEquals(heroes[2], second.choose(game, ArtKind.HERO, heroes[2]).hero()!!.source)
        assertNull(second.toggleImage(game, ArtKind.HERO).hero())
    }

    @Test fun `art copied into iiSU goes first, the rest stay, and undo restores the order`() {
        listOf("hero_1.png", "hero_2.jpg", "icon.png").forEach { put(iisu, "gba/A/$it", "old $it") }
        put(cocoon, "gba/hero/A.jpg", "new hero")
        put(cocoon, "gba/icon/A.png", "new icon")
        val before = tree(iisu)
        val run = plan(FrontEnd.COCOON, cocoon, FrontEnd.IISU, iisu, replace = true).copy()
        assertEquals(
            mapOf("gba/A/hero_1.jpg" to "new hero", "gba/A/hero_2.jpg" to "old hero_2.jpg", "gba/A/hero_3.png" to "old hero_1.png", "gba/A/icon.png" to "new icon"),
            tree(iisu),
        )
        // It's there now, so a second run has nothing to do.
        assertEquals(emptySet<String>(), plan(FrontEnd.COCOON, cocoon, FrontEnd.IISU, iisu, replace = true).targets(iisu))
        Copier(backups).undo(run.run!!)
        assertEquals(before, tree(iisu))
    }

    @Test fun `a Cocoon backup gains the art Cocoon doesn't show`() {
        val media = File(cocoon, "downloaded_media")
        fun slot(path: String?) = if (path == null) """{"kind":"NONE","relativePath":null}""" else """{"kind":"MANAGED","relativePath":"$path"}"""
        fun game(rom: String, icon: String?, logo: String? = null) = """{"fields":{"boxArt":{"local":${slot(icon)},"remoteUrl":null,"source":"none"},""" +
            """"logo":{"local":${slot(logo)},"remoteUrl":null,"source":"none"},"screenshotTitle":${slot(null)},"rating":86.5,"title":null},""" +
            """"identity":{"file_name":"$rom","platform_id":"genesis"},"recordType":"game"}"""
        fun backup(name: String, created: Long, vararg games: String) {
            put(cocoon, "backups/$name/categories/metadata/metadata_v1.jsonl", (listOf("""{"format":"cocoon_metadata","recordCount":${games.size},"version":3}""") + games).joinToString("\n"))
            put(cocoon, "backups/$name/manifest.json", """{"created_at":$created,"format":"cocoon_unified_backup","version":1,"payloads":[{"category":"play_history"},{"category":"metadata","file_name":"categories/metadata/metadata_v1.jsonl","sha256":"old"}]}""")
        }
        assertThrows(java.io.IOException::class.java) { CocoonBackup(media).addArt() }
        put(media, "genesis/icon/New.png")
        put(media, "genesis/screenshot_title/New.jpg")
        put(media, "genesis/icon/Shown.png")
        put(media, "genesis/icon/Moved.png")
        backup("older", 1, game("Shown.zip", null))
        backup("newer", 2, game("New.zip", null), game("Shown.zip", "downloaded_media/genesis/icon/Shown.png"), game("Moved.zip", "downloaded_media/genesis/icon/Moved.jpg"), game("No art.zip", null))
        val before = tree(cocoon)

        val added = CocoonBackup(media).addArt(java.util.Date(1000))
        assertEquals(2 to 3, added.games to added.images)
        assertEquals("Cocoon's own files stay as they were", before, tree(cocoon).filterKeys { it in before })
        val data = File(added.folder, "categories/metadata/metadata_v1.jsonl")
        val (header, new, moved) = data.readLines().map { org.json.JSONObject(it) }
        assertEquals(2, header.getInt("recordCount"))
        val fields = new.getJSONObject("fields")
        assertEquals("downloaded_media/genesis/icon/New.png", fields.getJSONObject("boxArt").getJSONObject("local").getString("relativePath"))
        assertEquals("NONE", fields.getJSONObject("logo").getJSONObject("local").getString("kind"))
        assertEquals("downloaded_media/genesis/screenshot_title/New.jpg", fields.getJSONObject("screenshotTitle").getString("relativePath"))
        assertTrue(fields.has("title") && fields.isNull("title"))
        assertEquals("downloaded_media/genesis/icon/Moved.png", moved.getJSONObject("fields").getJSONObject("boxArt").getJSONObject("local").getString("relativePath"))
        // Only game data, so restoring can't touch play history.
        val payload = org.json.JSONObject(File(added.folder, "manifest.json").readText()).getJSONArray("payloads").also { assertEquals(1, it.length()) }.getJSONObject(0)
        assertEquals(java.security.MessageDigest.getInstance("SHA-256").digest(data.readBytes()).joinToString("") { "%02x".format(it) }, payload.getString("sha256"))
        assertEquals(data.length(), payload.getLong("byte_count"))

        // Doing it again starts from Cocoon's backup, not this one, and leaves only one of these behind.
        assertEquals(2, CocoonBackup(media).addArt(java.util.Date(5000)).games)
        assertEquals(3, File(cocoon, "backups").list()!!.size)
    }

    @Test fun `copies to RetroHrai! under its own names`() {
        put(iisu, "atarilynx/Blue Lightning/icon.png")
        put(iisu, "megadrive/Sega/Golden Axe/icon.png")
        put(iisu, "megadrive/Sega/Golden Axe/title.png")
        put(iisu, "megadrive/Sega/Golden Axe/hero_1.jpg")
        put(iisu, "megadrive/Sega/Golden Axe/slide_1.jpg")
        put(iisu, "sgb/Kirby/icon.png")
        val wanted = setOf(
            "lynx/covers/Blue Lightning_usr_cover_0.png", "genesis/covers/Golden Axe_usr_cover_0.png", "genesis/logos/Golden Axe_logo_0.png",
            "genesis/fanart/Golden Axe_fanart_0.jpg", "genesis/screenshots/Golden Axe_ss_0.jpg", "sgb/covers/Kirby_usr_cover_0.png",
        )
        val plan = plan(FrontEnd.IISU, iisu, FrontEnd.RETROHRAI, hrai)
        assertEquals(wanted, plan.targets(hrai))
        plan.copy()
        assertEquals(wanted, tree(hrai).keys)
        assertTrue(plan(FrontEnd.IISU, iisu, FrontEnd.RETROHRAI, hrai).targets(hrai).isEmpty())
    }

    @Test fun `art replaced in RetroHrai! keeps its name`() {
        put(iisu, "n3ds/Quest/icon.png", "new")
        put(hrai, "3ds/covers/Quest.jpg", "old")
        put(hrai, "3ds/covers/Quest_usr_cover_0.png", "older")
        put(hrai, "3ds/fanart/Quest_fanart_0.jpg")
        plan(FrontEnd.IISU, iisu, FrontEnd.RETROHRAI, hrai, replace = true).copy()
        assertEquals("new", tree(hrai)["3ds/covers/Quest.jpg"])
        assertEquals("new", tree(hrai)["3ds/covers/Quest_usr_cover_0.png"])
        assertEquals(3, tree(hrai).size)
    }

    @Test fun `RetroHrai! art goes back to the ROM's system and subfolder`() {
        put(hrai, "master/covers/Alex Kidd.jpg")
        put(hrai, "genesis/covers/Golden Axe.jpg")
        put(hrai, "genesis/fanart/Golden Axe_fanart_0.jpg")
        put(hrai, "genesis/fanart/Golden Axe_fanart_1.jpg")
        val roms = temp.newFolder("roms")
        put(roms, "megadrive/Sega/Golden Axe.md")
        val index = RomIndex.scan(listOf(roms))
        assertEquals(
            setOf("mastersystem/covers/Alex Kidd.jpg", "megadrive/covers/Sega/Golden Axe.jpg", "megadrive/fanart/Sega/Golden Axe.jpg"),
            plan(FrontEnd.RETROHRAI, hrai, FrontEnd.ESDE, esde, roms = index).targets(esde),
        )
        assertEquals(
            setOf("mastersystem/icon/Alex Kidd.jpg", "genesis/icon/Golden Axe.jpg", "genesis/hero/Golden Axe.jpg"),
            plan(FrontEnd.RETROHRAI, hrai, FrontEnd.COCOON, cocoon, roms = index).targets(cocoon),
        )
    }

    @Test fun `PC Engine and TurboGrafx-16 stay apart in RetroHrai!`() {
        put(cocoon, "tg16/icon/Bonk.png")
        put(cocoon, "tg16/icon/PC Genjin.png")
        val roms = temp.newFolder("roms")
        put(roms, "tg16/Bonk.pce")
        put(roms, "pcengine/PC Genjin.pce")
        assertEquals(
            setOf("tg16/covers/Bonk_usr_cover_0.png", "pcengine/covers/PC Genjin_usr_cover_0.png"),
            plan(FrontEnd.COCOON, cocoon, FrontEnd.RETROHRAI, hrai, roms = RomIndex.scan(listOf(roms))).targets(hrai),
        )
    }

    @Test fun `knows RetroHrai!'s folder from the others`() {
        val volume = temp.newFolder("volume")
        put(volume, "RetroHrai/media/gc/covers/Quest.jpg")
        put(volume, "ES-DE/downloaded_media/gc/covers/Quest.png")
        File(volume, "New").mkdirs()
        val hrai = File(volume, "RetroHrai")
        assertEquals(Pick.Found(File(hrai, "media")), RetroHraiLayout.check(hrai))
        assertEquals(Pick.Found(File(hrai, "media")), RetroHraiLayout.check(File(hrai, "media")))
        assertEquals(Pick.Empty(File(volume, "New/media")), RetroHraiLayout.check(File(volume, "New")))
        assertEquals(Pick.Belongs(FrontEnd.ESDE), RetroHraiLayout.check(File(volume, "ES-DE")))
        put(hrai, "media/gc/logos/Quest_logo_0.png")
        assertEquals(Pick.Belongs(FrontEnd.RETROHRAI), EsdeLayout.check(hrai))
        assertEquals(Pick.Belongs(FrontEnd.RETROHRAI), CocoonLayout.check(File(hrai, "media")))
        assertNull(Detect.root(FrontEnd.RETROHRAI, listOf(volume)))
    }
}
