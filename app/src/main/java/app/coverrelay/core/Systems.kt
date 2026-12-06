package app.coverrelay.core

/**
 * iiSU and ES-DE name system folders after the ROM folder, so one console can have several names.
 * Cocoon files them all under one platform id, which is what [canonical] returns.
 */
object Systems {
    /** Cocoon's own list, from its beta 2.02 notes and windows.yaml, minus sgb, which is kept as its own system on purpose. */
    private val aliases = mapOf(
        "megadrive" to "genesis", "megadrivejp" to "genesis", "md" to "genesis",
        "megacd" to "segacd", "megacdjp" to "segacd",
        "mark3" to "mastersystem", "sms" to "mastersystem",
        "saturnjp" to "saturn",
        "sg1000" to "sg-1000",
        "pcengine" to "tg16", "pce" to "tg16",
        "pcenginecd" to "tg-cd", "pcecd" to "tg-cd", "tgcd" to "tg-cd",
        "sfc" to "snes", "snesna" to "snes", "sufami" to "snes",
        "famicom" to "nes",
        "n64dd" to "n64",
        "nswitch" to "switch",
        "gamecube" to "gc",
        "neogeocdjp" to "neogeocd",
        "fba" to "fbneo",
        "cps" to "cps1",
        "arcade" to "mame",
        "msx1" to "msx", "msx2" to "msx", "msxturbor" to "msx",
        "amiga1200" to "amiga", "amiga600" to "amiga", "amigacd32" to "amiga", "cd32" to "amiga", "cdtv" to "amiga",
        "steam" to "windows", "pc" to "windows",
        // Not on Cocoon's list, but the same consoles under other names.
        "sega32xjp" to "sega32x", "sega32xna" to "sega32x",
        "3ds" to "n3ds",
        // RetroHrai!'s names.
        "master" to "mastersystem", "vita" to "psvita", "lynx" to "atarilynx", "jaguar" to "atarijaguar", "jaguarcd" to "atarijaguarcd",
        "coleco" to "colecovision", "ws" to "wonderswan", "wsc" to "wonderswancolor", "gw" to "gameandwatch",
        "cpc" to "amstradcpc", "appleii" to "apple2", "flash" to "adobeflash", "cdi" to "cdimono1",
        // NeoStation's names.
        "2600" to "atari2600", "7800" to "atari7800", "cv" to "colecovision", "dc" to "dreamcast", "ds" to "nds", "fc" to "nes",
        "gg" to "gamegear", "intv" to "intellivision", "mcd" to "segacd", "mini" to "pokemini", "sat" to "saturn", "ps1" to "psx",
        "vb" to "virtualboy", "wsv" to "supervision", "32x" to "sega32x",
    )
    private val numbered = Regex("_\\d+$")

    fun canonical(system: String): String {
        val plain = system.lowercase().replace(numbered, "")
        return aliases[plain] ?: plain
    }
}
