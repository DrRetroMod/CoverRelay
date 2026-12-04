<h1 align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/logo-dark.svg">
    <img src="docs/logo-light.svg" width="380" alt="CoverRelay">
  </picture>
</h1>

Copies your game artwork between **iiSU**, **Cocoon** and **ES-DE** on Android handhelds, in any direction. If you've spent hours getting the art right in one front end, you don't have to do it again in the next.

<p align="center">
  <img src="docs/dual-screen.webp" width="720" alt="CoverRelay on two screens. The top screen compares a game's art in iiSU and Cocoon. The bottom screen has the controls and the games, each with its images to tick.">
</p>

> [!WARNING]
> **This is an early alpha.** It's been tested in an Android emulator with a copy of a real artwork library, but not yet on a handheld. Back up any artwork you care about, and start with one game.

## What it does

- **Copies icons, logos, heroes, screenshots and title screens** for games that have the same ROM filename.
- **Copies as much as you choose:** one image, a few, a game, a system or everything. Each game shows its images, so you tick the ones you want.
- **Shows every game, or only the ones with something to copy.**
- **Leaves existing art alone** unless you choose *Replace it*.
- **Keeps filenames and types when it replaces art.** Front ends look for the exact file they know, so a PNG replacing a JPG is converted to a JPG. Both are updated if a game has both.
- **Can undo any copy.** Files it replaces are backed up first, in `CoverRelay/backups` on internal storage.
- **Works with a gamepad or touch**, on one screen or two.
- **Stays offline.** It has no internet permission.

## One screen

Options are on the left and games are on the right.

<p align="center">
  <img src="docs/single-screen.webp" width="720" alt="CoverRelay on one screen, with options on the left and games on the right. Each game shows its icon, logo, hero and screenshot.">
</p>

**Compare** shows what a game has now beside what would be copied. Here, the game gets a logo, hero and screenshot, and its icon is replaced.

<p align="center">
  <img src="docs/compare.webp" width="720" alt="A game's iiSU art beside its Cocoon art, with the note: Adds logo, hero, screenshot. Replaces icon.">
</p>

### Several heroes or screenshots

iiSU can hold several heroes and screenshots for a game. A count like **1/3** marks those games.

- **Copying from iiSU:** select the game to see them all, then choose one of each. CoverRelay copies one, because Cocoon and ES-DE keep one per game.
- **Copying to iiSU:** the new image goes first, and the ones already there stay.

## Two screens

On dual-screen handhelds like the AYN Thor, the comparison stays on the top screen and the controls sit on the bottom one. Press X to swap them. To use only one screen, choose **One screen** under **Options**.

## Install

Needs Android 11 or later.

1. Download the APK from [Releases](https://github.com/DrRetroMod/CoverRelay/releases) on your device and open it.
2. Turn on **All files access** when it asks. Front ends keep their art in their own folders, and this lets CoverRelay reach them.
3. CoverRelay finds your artwork and shows what it found. If a folder is wrong or missing, select it and choose the right one.

## Your first copy

1. Choose **From** and **To**.
2. Under **How much**, choose **One game**. On a bottom screen, this is under **Options**.
3. Pick a game and press **Y**. Check the name and the number of images, then choose **Copy**.
4. Refresh the other front end:
   - **Cocoon:** Settings → Library & Data → Rescan Games
   - **iiSU:** restart it, and run Asset Prep again if art is missing
   - **ES-DE:** restart it

If it doesn't look right, choose **Undo**, or **Undo a past copy** later.

### Backups

Every copy can be undone until its backup is deleted. Under **Options**, choose how many copies to keep backups of: the last 5, the last 20 or all of them, which is the default. **Delete backups** clears them all.

> [!CAUTION]
> A backup holds the only copy of any art that was replaced. Once it's deleted, that art is gone.

## Controls

| Button | Does |
|---|---|
| D-pad, A | Move, select |
| B | Back |
| X | Compare, or swap screens if you have two |
| Y | Copy |
| L1, R1 | Previous or next system |
| L3 | Select or deselect every game in the system |

## Where the art goes

| | iiSU | Cocoon | ES-DE |
|---|---|---|---|
| Icon | `icon` | `icon/` | `covers/` |
| Logo | `title` | `logo/` | `marquees/` |
| Hero | `hero_1` | `hero/` | `fanart/` |
| Screenshot | `slide_1` | `screenshot_gameplay/` | `screenshots/` |
| Title screen | – | `screenshot_title/` | `titlescreens/` |

CoverRelay finds each front end's folder itself. You can change it later under **Folders**.

Front ends don't always agree on system names. Cocoon files `megadrive` under `genesis` and `sfc` under `snes`, for example, and CoverRelay translates them. The full list is in [`Systems.kt`](app/src/main/java/app/coverrelay/core/Systems.kt).

## Build

Needs JDK 17 and the Android SDK.

```
./gradlew testDebugUnitTest assembleDebug
```

The APK is saved in `app/build/outputs/apk/debug`.

## Licence

Copyright 2026 DrRetroMod. CoverRelay is free software under the [GNU GPL v3](LICENSE). You can use, change and share it. If you release your own version, share its code under the same licence.

## Credits

The controller-first layout was inspired by [Mimir](https://github.com/ItsRetroPup/Mimir) by RetroPup (MIT). No Mimir code or art is used.

CoverRelay isn't affiliated with iiSU, Cocoon or ES-DE. Game names and artwork in the screenshots belong to their owners.
