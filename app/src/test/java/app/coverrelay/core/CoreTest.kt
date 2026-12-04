package app.coverrelay.core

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
    private val backups by lazy { File(temp.root, "backups") }

    private fun put(root: File, path: String, text: String = path) =
        File(root, path).apply { parentFile!!.mkdirs(); writeText(text) }

    private fun plan(
        from: FrontEnd, a: File, to: FrontEnd, b: File, replace: Boolean = false,
        roms: RomIndex = RomIndex.EMPTY, kinds: Set<ArtKind> = ArtKind.entries.toSet(),
    ) = Planner.plan(Layout.of(from).scan(a), Layout.of(to).scan(b), roms, kinds, replace)

    private fun List<GamePlan>.targets(root: File) = flatMap { it.items }.map { it.target.relativeTo(root).path }.toSet()
    private fun List<GamePlan>.copy() = Copier(backups).run(flatMap { it.items }, "test")
    private fun tree(root: File) = root.walk().filter { it.isFile }.associate { it.relativeTo(root).path to it.readText() }

    @Test fun `iiSU to Cocoon uses Cocoon platform ids and flattens subfolders`() {
        put(iisu, "megadrive/Aladdin (Europe)/icon.png")
        put(iisu, "megadrive/Aladdin (Europe)/title.png")
        put(iisu, "megadrive/Aladdin (Europe)/hero_2.png")
        put(iisu, "megadrive/Aladdin (Europe)/hero_01.jpg")
        put(iisu, "gc/More/icon.png")
        put(iisu, "gc/More/Pokemon XD/icon.png")
        assertEquals(
            setOf("genesis/icon/Aladdin (Europe).png", "genesis/logo/Aladdin (Europe).png", "genesis/hero/Aladdin (Europe).jpg", "gc/icon/Pokemon XD.png"),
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
        put(iisu, "gc/More/Pokemon XD/icon.png")
        assertEquals(setOf("gc/covers/More/Pokemon XD.png"), plan(FrontEnd.IISU, iisu, FrontEnd.ESDE, esde).targets(esde))
    }

    @Test fun `Cocoon to iiSU follows the ROM's real folder`() {
        put(cocoon, "genesis/icon/Aladdin (Europe).png")
        put(cocoon, "nes/icon/Kirby.png")
        put(cocoon, "megadrive/icon/Orphan.png") // Cocoon never reads this folder.
        val roms = temp.newFolder("roms")
        put(roms, "megadrive/Aladdin (Europe).md")
        put(roms, "nes/Revisions/Kirby.nes")
        assertEquals(
            setOf("megadrive/Aladdin (Europe)/icon.png", "nes/Revisions/Kirby/icon.png"),
            plan(FrontEnd.COCOON, cocoon, FrontEnd.IISU, iisu, roms = RomIndex.scan(listOf(roms))).targets(iisu),
        )
    }

    @Test fun `without ROMs, Cocoon to iiSU uses the folder name iiSU already has`() {
        put(cocoon, "genesis/icon/Aladdin.png")
        put(iisu, "megadrive/Sonic/icon.png")
        assertEquals(setOf("megadrive/Aladdin/icon.png"), plan(FrontEnd.COCOON, cocoon, FrontEnd.IISU, iisu).targets(iisu))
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
        put(volume, "Cacoon/downloaded_media/gc/hero/Zelda.png")
        put(volume, "ES-DE/downloaded_media/gc/covers/Zelda.png")
        assertEquals(File(volume, "Cacoon/downloaded_media"), Detect.root(FrontEnd.COCOON, listOf(volume)))
        assertEquals(File(volume, "ES-DE/downloaded_media"), Detect.root(FrontEnd.ESDE, listOf(volume)))
    }

    @Test fun `iiSU art goes where the game's art already is, ES-DE follows the ROM`() {
        val roms = temp.newFolder("roms")
        put(roms, "megadrive/Revisions/Aladdin.zip")
        val index = RomIndex.scan(listOf(roms))
        put(iisu, "megadrive/Aladdin/title.png")
        put(cocoon, "genesis/icon/Aladdin.png")
        assertEquals(setOf("megadrive/Aladdin/icon.png"), plan(FrontEnd.COCOON, cocoon, FrontEnd.IISU, iisu, roms = index).targets(iisu))
        assertEquals(setOf("megadrive/marquees/Revisions/Aladdin.png"), plan(FrontEnd.IISU, iisu, FrontEnd.ESDE, esde, roms = index).targets(esde))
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
        put(cocoon, "gc/icon/Zelda.sync-conflict-20260829-104518-IMCDVDD.png")
        put(cocoon, "gc/icon/.syncthing.Zelda.png.tmp")
        put(cocoon, "gc/icon/._Zelda.png")
        put(cocoon, "gc/icon/Empty.png", "")
        put(cocoon, "gc/hero/Zelda__hero_2.png")
        put(cocoon, "gc/screenshot_title/Zelda__tmp_2157.jpg")
        put(iisu, "gc/Zelda/icon (alt).png")
        assertTrue(CocoonLayout.scan(cocoon).games.isEmpty())
        assertTrue(IisuLayout.scan(iisu).games.isEmpty())
    }

    @Test fun `filling gaps never touches existing art, and replace skips identical art`() {
        put(iisu, "gc/A/icon.png", "mine")
        put(iisu, "gc/B/icon.png", "same")
        put(cocoon, "gc/icon/A.jpg", "scraped")
        put(cocoon, "gc/icon/B.png", "same")
        assertEquals(emptySet<String>(), plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon).targets(cocoon))
        assertEquals(setOf("gc/icon/A.png"), plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon, replace = true).targets(cocoon))
    }

    @Test fun `replace swaps out every variant, and undo restores the original state exactly`() {
        put(iisu, "gc/A/icon.png", "mine")
        put(iisu, "ps2/New/title.png", "new logo")
        put(cocoon, "gc/icon/A.jpg", "scraped jpg")
        put(cocoon, "gc/icon/A.png", "scraped png")
        val before = tree(cocoon)
        assertEquals(2, plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon, replace = true).copy().copied)
        assertEquals(mapOf("gc/icon/A.png" to "mine", "ps2/logo/New.png" to "new logo"), tree(cocoon))

        val copier = Copier(backups)
        assertEquals(UndoResult(2, 0), copier.undo(copier.runs().single()))
        assertEquals(before, tree(cocoon))
        assertFalse(File(cocoon, "ps2").exists())
        assertTrue(copier.runs().isEmpty())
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
        put(volume, "ES-DE/downloaded_media/gc/covers/Zelda.png")
        put(volume, "Mine/downloaded_media/gc/icon/Zelda.png")
        val fresh = File(volume, "Fresh").apply { mkdirs() }
        assertEquals(Pick.Belongs(FrontEnd.ESDE), CocoonLayout.check(File(volume, "ES-DE")))
        assertEquals(Pick.Belongs(FrontEnd.COCOON), IisuLayout.check(File(volume, "Mine")))
        assertEquals(Pick.Found(File(volume, "Mine/downloaded_media")), CocoonLayout.check(File(volume, "Mine")))
        assertEquals(Pick.Empty(File(fresh, "downloaded_media")), CocoonLayout.check(fresh))
        assertEquals(Pick.Wrong, IisuLayout.check(fresh))
    }

    @Test fun `finds artwork one folder further in, but prefers the top level`() {
        val volume = temp.newFolder("nested")
        put(volume, "Games/Cocoon/downloaded_media/gc/icon/Zelda.png")
        assertEquals(File(volume, "Games/Cocoon/downloaded_media"), Detect.root(FrontEnd.COCOON, listOf(volume)))
        File(volume, "Cocoon").mkdirs()
        assertEquals(File(volume, "Cocoon/downloaded_media"), Detect.root(FrontEnd.COCOON, listOf(volume)))
    }

    @Test fun `what was read can be saved and used again`() {
        val volume = temp.newFolder("saved")
        put(volume, "Cocoon/downloaded_media/gc/icon/Zelda.png")
        put(volume, "Roms/gc/Zelda.iso")
        val root = File(volume, "Cocoon/downloaded_media")
        val library = CocoonLayout.scan(root)
        val file = File(temp.root, "snapshot")
        assertNull(Snapshot.load(file))
        Snapshot(mapOf(FrontEnd.COCOON to root), emptySet(), mapOf(FrontEnd.COCOON to library), RomIndex.scan(listOf(File(volume, "Roms")), library.systems)).save(file)
        val loaded = Snapshot.load(file)!!
        assertEquals(library.games, loaded.libraries.getValue(FrontEnd.COCOON).games)
        assertEquals(1, loaded.roms.find("gc", "Zelda").size)
        assertTrue(loaded.roms.lacks("gc", "Metroid"))
        file.writeText("from another version")
        assertNull(Snapshot.load(file))
    }

    @Test fun `lists every game once, including those with nothing to copy`() {
        put(iisu, "gba/Done/icon.png")
        put(iisu, "gba/More/icon.png")
        put(iisu, "gba/More/Emerald/icon.png")
        put(iisu, "sfc/Mario/icon.png")
        put(iisu, "snes/Mario/icon.png")
        put(iisu, "snes/Mario/title.png")
        put(cocoon, "gba/icon/Done.png")
        put(cocoon, "gba/icon/Extra.png")
        val games = plan(FrontEnd.IISU, iisu, FrontEnd.COCOON, cocoon)
        assertEquals(listOf("Done" to 0, "Emerald" to 1, "Extra" to 0, "Mario" to 2), games.map { it.target.name to it.items.size })
    }
}
