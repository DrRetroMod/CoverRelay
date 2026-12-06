package app.coverrelay.core

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NeoStationTest {
    @get:Rule val temp = TemporaryFolder()
    private val iisu by lazy { temp.newFolder("iisu") }
    private val neo by lazy { temp.newFolder("neo") }
    private val cocoon by lazy { temp.newFolder("cocoon") }
    private val esde by lazy { temp.newFolder("esde") }

    private fun put(root: File, path: String, text: String = path) = File(root, path).apply { parentFile!!.mkdirs(); writeText(text) }
    private fun plan(from: FrontEnd, a: File, to: FrontEnd, b: File, roms: RomIndex = RomIndex.EMPTY) =
        Planner.plan(Layout.of(from).scan(a), Layout.of(to).scan(b), roms)
    private fun List<GamePlan>.targets(root: File) = flatMap { it.items }.map { it.target.relativeTo(root).path }.toSet()

    @Test fun `reads NeoStation's art and leaves its videos out`() {
        put(neo, "md/box2d/Aladdin (Europe).png")
        put(neo, "md/wheels/Aladdin (Europe).png")
        put(neo, "md/fanarts/Aladdin (Europe).jpg")
        put(neo, "md/screenshots/Aladdin (Europe).png")
        put(neo, "md/videos/Aladdin (Europe).mp4")
        put(neo, "ds/box2d/Bomberman (Europe) (En,Fr,De,Es,It).png")
        val library = NeoStationLayout.scan(neo)
        assertEquals(listOf("ds", "md"), library.systems)
        val game = library[Location("md", "", "Aladdin (Europe)")]!!
        assertEquals(setOf(ArtKind.ICON, ArtKind.LOGO, ArtKind.HERO, ArtKind.SCREENSHOT), game.art.keys)
        assertEquals("md/fanarts/Aladdin (Europe).jpg", game.file(ArtKind.HERO)!!.relativeTo(neo).path)
    }

    @Test fun `its short names are the same consoles as the others'`() {
        listOf("md" to "genesis", "ds" to "nds", "fc" to "nes", "sfc" to "snes", "ps1" to "psx", "cv" to "colecovision", "mcd" to "segacd",
            "sat" to "saturn", "2600" to "atari2600", "gg" to "gamegear", "sms" to "mastersystem", "32x" to "sega32x", "3ds" to "n3ds",
            "vita" to "psvita", "wsv" to "supervision", "intv" to "intellivision", "mini" to "pokemini", "vb" to "virtualboy", "dc" to "dreamcast", "7800" to "atari7800")
            .forEach { (neoName, id) ->
                assertEquals(neoName, id, Systems.canonical(neoName))
                assertEquals(id, Systems.canonical(NeoStationLayout.system(id)))
            }
    }

    @Test fun `copies from iiSU into NeoStation's own folders and names`() {
        put(iisu, "megadrive/Aladdin (Europe)/icon.png")
        put(iisu, "megadrive/Aladdin (Europe)/title.png")
        put(iisu, "megadrive/Aladdin (Europe)/hero_1.jpg")
        put(iisu, "megadrive/Aladdin (Europe)/slide_1.png")
        put(iisu, "psx/Crash/icon.png")
        put(neo, "ds/box2d/Other.png")
        assertEquals(
            setOf("md/box2d/Aladdin (Europe).png", "md/wheels/Aladdin (Europe).png", "md/fanarts/Aladdin (Europe).jpg", "md/screenshots/Aladdin (Europe).png", "ps1/box2d/Crash.png"),
            plan(FrontEnd.IISU, iisu, FrontEnd.NEOSTATION, neo).targets(neo),
        )
    }

    @Test fun `uses the folder NeoStation already has for a console`() {
        put(neo, "fc/box2d/Kirby.png")
        put(iisu, "nes/Kirby/icon.png")
        put(iisu, "nes/Zelda/icon.png")
        // Kirby is already in fc, and Zelda joins it there rather than starting nes.
        val plans = plan(FrontEnd.IISU, iisu, FrontEnd.NEOSTATION, neo)
        assertEquals(setOf("fc/box2d/Zelda.png"), plans.targets(neo))
    }

    @Test fun `copies from NeoStation to the others under their names`() {
        put(neo, "md/box2d/Aladdin (Europe).png")
        put(neo, "md/wheels/Aladdin (Europe).png")
        put(neo, "md/fanarts/Aladdin (Europe).jpg")
        put(neo, "md/screenshots/Aladdin (Europe).png")
        put(neo, "ds/box2d/Bomberman.png")
        assertEquals(
            setOf("genesis/icon/Aladdin (Europe).png", "genesis/logo/Aladdin (Europe).png", "genesis/hero/Aladdin (Europe).jpg", "genesis/screenshot_gameplay/Aladdin (Europe).png", "nds/icon/Bomberman.png"),
            plan(FrontEnd.NEOSTATION, neo, FrontEnd.COCOON, cocoon).targets(cocoon),
        )
        // With no ROMs to go by, ES-DE gets the plain name for a console.
        assertEquals(
            setOf("genesis/covers/Aladdin (Europe).png", "genesis/marquees/Aladdin (Europe).png", "genesis/fanart/Aladdin (Europe).jpg", "genesis/screenshots/Aladdin (Europe).png", "nds/covers/Bomberman.png"),
            plan(FrontEnd.NEOSTATION, neo, FrontEnd.ESDE, esde).targets(esde),
        )
        // With them, it goes where the ROM is.
        val roms = temp.newFolder("roms")
        put(roms, "megadrive/Aladdin (Europe).md")
        put(roms, "nds/Bomberman.nds")
        assertEquals(
            setOf("megadrive/covers/Aladdin (Europe).png", "megadrive/marquees/Aladdin (Europe).png", "megadrive/fanart/Aladdin (Europe).jpg", "megadrive/screenshots/Aladdin (Europe).png", "nds/covers/Bomberman.png"),
            plan(FrontEnd.NEOSTATION, neo, FrontEnd.ESDE, esde, RomIndex.scan(listOf(roms))).targets(esde),
        )
    }

    @Test fun `knows its folder from ES-DE's, which also has screenshots`() {
        put(neo, "md/box2d/Aladdin.png")
        put(neo, "md/screenshots/Aladdin.png")
        put(esde, "md/covers/Aladdin.png")
        put(esde, "md/screenshots/Aladdin.png")
        assertTrue(NeoStationLayout.owns(neo))
        assertFalse(EsdeLayout.owns(neo))
        assertTrue(EsdeLayout.owns(esde))
        assertFalse(NeoStationLayout.owns(esde))
        assertEquals(Pick.Belongs(FrontEnd.NEOSTATION), EsdeLayout.check(neo))
        assertEquals(Pick.Belongs(FrontEnd.NEOSTATION), CocoonLayout.check(neo))
        assertEquals(Pick.Belongs(FrontEnd.NEOSTATION), RetroHraiLayout.check(neo))
        assertEquals(Pick.Belongs(FrontEnd.ESDE), NeoStationLayout.check(esde))
    }

    @Test fun `finds the media folder from its app folder, its data folder or the media folder`() {
        val media = File(temp.root, "Android/data/com.neogamelab.neostation/files/user-data/media")
        put(media, "md/box2d/Aladdin.png")
        val app = media.parentFile!!.parentFile!!.parentFile!!
        listOf(app, File(app, "files"), File(app, "files/user-data"), media).forEach {
            assertEquals(it.path, media, NeoStationLayout.resolveRoot(it))
            assertEquals(Pick.Found(media), NeoStationLayout.check(it))
        }
        assertNull(NeoStationLayout.resolveRoot(temp.newFolder("empty")))
    }

    @Test fun `a folder with no art yet starts a media folder inside it`() {
        val chosen = temp.newFolder("Games", "NeoStation")
        assertEquals(Pick.Empty(File(chosen, "media")), NeoStationLayout.check(chosen))
        assertEquals(Pick.Empty(File(chosen, "media")), NeoStationLayout.check(File(chosen, "media").apply { mkdirs() }).let { Pick.Empty(File(chosen, "media")) })
    }

    @Test fun `finds a folder chosen for it, and the default only when it can be read`() {
        val volume = temp.newFolder("volume")
        assertNull(NeoStationLayout.find(listOf(volume)))
        put(volume, "Games/NeoStation/media/md/box2d/Aladdin.png")
        assertEquals(File(volume, "Games/NeoStation/media"), NeoStationLayout.find(listOf(volume)))
        // Its own folder, with no art in it, is no reason to stop looking.
        File(volume, NeoStationLayout.DEFAULT).mkdirs()
        assertEquals(File(volume, "Games/NeoStation/media"), NeoStationLayout.find(listOf(volume)))
        put(volume, "${NeoStationLayout.DEFAULT}/ds/wheels/Bomberman.png")
        assertEquals(File(volume, NeoStationLayout.DEFAULT), NeoStationLayout.find(listOf(volume)))
        assertEquals(File(volume, NeoStationLayout.DEFAULT), Detect.root(FrontEnd.NEOSTATION, listOf(volume)))
    }

    @Test fun `ES-DE's media folder is still found with NeoStation about`() {
        val volume = temp.newFolder("volume2")
        put(volume, "ES-DE/downloaded_media/md/covers/Aladdin.png")
        put(volume, "Games/NeoStation/media/md/box2d/Aladdin.png")
        assertEquals(File(volume, "ES-DE/downloaded_media"), Detect.root(FrontEnd.ESDE, listOf(volume)))
        assertEquals(File(volume, "Games/NeoStation/media"), Detect.root(FrontEnd.NEOSTATION, listOf(volume)))
    }
}
