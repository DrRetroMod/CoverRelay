<h1 align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/logo-dark.svg">
    <img src="docs/logo-light.svg" width="500" alt="CoverRelay">
  </picture>
</h1>

Copies your game artwork between **iiSU**, **Cocoon**, **ES-DE**, **RetroHrai!** and **NeoStation** on Android handhelds, in any direction. If you've spent hours getting the art right in one front end, you don't have to do it again in the next. It can copy your [emulator choices](#copying-emulators) too.

<p align="center">
  <img src="docs/dual-screen.webp" width="720" alt="CoverRelay on two screens. The top screen compares a game's art in iiSU and Cocoon. The bottom screen has the controls and the games, each with its images to tick.">
</p>

> [!WARNING]
> **This is an early beta, and it's still being tested.** It's working on the developer's own handheld, but there could be bugs. Back up your artwork first to be safe, and start with one game.

> [!NOTE]
> **Written with AI, but with love and lots of testing.** CoverRelay's code is written with Claude, Anthropic's AI, and every feature is shaped and tried out by hand before it's released.

## What it does

- **Copies icons, logos, heroes, screenshots and title screens** for games that have the same ROM filename.
- **Copies as much as you choose:** one image, a game, every icon in a system, or everything. Nothing is selected until you pick it.
- **Shows every game, or only the ones with something to copy.**
- **Adds art to games you haven't scraped in Cocoon**, with [one extra step](#art-not-showing-in-cocoon).
- **Leaves existing art alone** unless you choose to replace it.
- **Keeps images as they are**, except where a PNG replaces a JPG in Cocoon or RetroHrai!. In Cocoon, [you choose what happens](#pngs-replacing-jpgs-in-cocoon).
- **Copies emulator choices too**, so a system or game opens in [the same emulator](#copying-emulators) everywhere.
- **Notices changes made outside the app.** It checks your artwork each time you open it or come back to it.
- **Can undo any copy of artwork.** Files it replaces are backed up first, in `CoverRelay/backups` on internal storage.
- **Works with a gamepad or touch**, on one screen or two.
- **Keeps itself up to date**, and [asks before installing](#updates). That's the only thing it uses the internet for.

## Choosing what to copy

- **One image:** tap it. Dimmed images are already in the other front end, and tapping one replaces it there.
- **One type of image:** tap **Icon**, **Logo**, **Hero** or **Shot** above the list. This covers every game listed.
- **A whole game:** select the game, then tap its name.
- **Everything listed:** press **L3** or tap **Select all**.

If the other front end already has some of that art, CoverRelay asks whether to add only what's missing or replace it all. Art that's already the same is skipped while copying. Once everything is selected, tap again to clear it.

<p align="center">
  <img src="docs/select.webp" width="480" alt="A choice between adding only the missing icons and replacing all icons in a system.">
</p>

The middle button at the top switches system, and includes **All systems**. What you've selected in one system stays selected when you switch to another. **Clear selection**, above the list, unselects everything in every system.

### Several heroes or screenshots

iiSU and RetroHrai! can hold several heroes and screenshots for a game. A count like **1/4** marks those. Tap the image to see them all, then choose one.

<p align="center">
  <img src="docs/choose.webp" width="480" alt="Four heroes for one game, shown large, with a Don't copy button below.">
</p>

- **Copying from iiSU:** CoverRelay copies one of each. Cocoon and ES-DE only keep one per game.
- **Copying to iiSU:** the new image goes first, and the ones already there stay.

## One screen

<p align="center">
  <img src="docs/single-screen.webp" width="720" alt="CoverRelay on one screen. Three buttons run along the top, with the games and their images below.">
</p>

**Compare** shows what a game has now beside what would be copied. Here, the game gets a logo and hero, and its icon is replaced.

<p align="center">
  <img src="docs/compare.webp" width="720" alt="A game's iiSU art beside its Cocoon art, with the note: Adds logo, hero. Replaces icon.">
</p>

## Two screens

On dual-screen handhelds like the AYN Thor, the comparison stays on the top screen and the controls sit on the bottom one. Press X to swap them. To use only one screen, go to **Options**, then **Screens**, and choose **One**.

The bottom screen stays open if you go Home or open another app on the top one. Press B to leave CoverRelay and close both. If it's missing, opening CoverRelay again brings it back.

### Bottom screen stays dark?

**Options**, under **Screens**, lists the displays Android found and says whether the second window opened. On the AYN Thor, check Thor Wayfinder too:

- **Games → CoverRelay:** set **Opens on** to **Any screen**.
- **Performance and screen:** set the bottom screen to **Keep on**.

## Install

Needs Android 11 or later.

1. Download the APK from [Releases](https://github.com/DrRetroMod/CoverRelay/releases) on your device and open it.
2. Turn on **All files access** when it asks. Front ends keep their art in their own folders, and this lets CoverRelay reach them.
3. CoverRelay finds your artwork and shows what it found. If a folder is wrong or missing, select it and choose the right one.
4. If you use RetroHrai!, select it and choose its folder, the one you chose during its own setup. CoverRelay doesn't look for that one.
5. NeoStation keeps its art in a folder Android closes to other apps. CoverRelay checks it, and if it can't read it, asks you to choose the folder instead. For copying both ways, set NeoStation's art location to a normal folder (such as `Games/NeoStation`) and move your art there first.

## Updates

When you open CoverRelay, it checks GitHub for a new version, at most twice a day, and downloads it. Choose **Install and restart** when it's ready, or **Later** to leave it in **Options**. It's never installed during a copy. Nothing about you or your games is sent.

- **The first time,** Android asks you to allow CoverRelay to install apps.
- **To open again by itself,** it needs **Display over other apps**. Choose **Allow restart** to turn that on. Without it, updates still install, and you open CoverRelay yourself afterwards.
- **To stop automatic checks,** go to **Options**, then **Updates**, and choose **Off**. You can still check by hand there.

Only updates signed with the same key as your copy are installed.

## Your first copy

1. Tap the first button at the top and choose where to copy **From** and **To**.
2. Tap one of a game's images to select it.
3. Press **Y**. Check the name and the number of images, then choose **Copy**.
4. Refresh the other front end:
   - **Cocoon:** Settings → Library & Data → Rescan Games. Games you haven't scraped in Cocoon [need one more step](#art-not-showing-in-cocoon).
   - **iiSU:** restart it, and run Asset Prep again if art is missing
   - **ES-DE:** restart it
   - **RetroHrai!:** Settings → Platforms → Refresh ROMs, for each system you copied to. If art you replaced still looks the same, restart it.

If it doesn't look right, choose **Undo**, or **Undo a copy** under **Options** later.

### Art not showing in Cocoon?

Cocoon ignores new art for games you haven't scraped in it. CoverRelay can add that art to a Cocoon backup for you to restore:

1. In Cocoon, go to **Settings → Library & Data → Backup** and back up **Game data**.
2. In CoverRelay, choose **Art not showing?**, then **Add art**. It's offered after each copy to Cocoon, and in **Options**.
3. In Cocoon, restore the newest backup, with only **Game data** chosen.

<p align="center">
  <img src="docs/cocoon-copied.webp" width="400" alt="The message after copying to Cocoon, with an Art not showing? button.">
  <img src="docs/cocoon-art.webp" width="400" alt="The three steps to show new art in Cocoon, with an Add art button.">
</p>

Your own backup isn't changed. The new one holds only the games that gain art, and no play history.

### PNGs replacing JPGs in Cocoon

Cocoon looks for the exact file it knows, so a game with `icon.jpg` won't show a new `icon.png` by itself. Before copying, you can choose:

- **Use .jpg names:** shows in Cocoon right away. PNGs with transparency, like most logos, stay PNGs inside and only take the `.jpg` name. PNGs without any, like most covers, are converted to real JPGs.
- **Save as .png:** keeps the PNG exactly as it is. Cocoon won't show it until you restore a backup, using [the steps above](#art-not-showing-in-cocoon).

<p align="center">
  <img src="docs/png-choice.webp" width="480" alt="The message before a copy to Cocoon, with a choice between Use .jpg names and Save as .png.">
</p>

Copying out of Cocoon checks what each image really is, so a PNG with a `.jpg` name becomes a `.png` again.

### Copying emulators

This copies which emulator or RetroArch core opens each system, and any game that has its own. It works from any front end to Cocoon, ES-DE or RetroHrai!. NeoStation isn't included yet. It's new, so start with one system.

1. Back up iiSU, Cocoon (**Game data**) or RetroHrai!, whichever you're copying between. CoverRelay reads their choices from those backups. ES-DE doesn't need one, but close it first.
2. Tap the first button at the top, choose **From** and **To**, then **Copy emulators**. The first time you copy from iiSU, choose the folder it saves backups in.
3. Select the ones you want and choose **Copy**.
4. Finish in the other front end:
   - **Cocoon:** Settings → Library & Data → Backup. Restore the newest backup, with only **Game data** chosen. The emulator is set on each game, because Cocoon doesn't restore one for a whole system. If you add games later, back up Cocoon and copy that system again.
   - **RetroHrai!:** Settings → Backups. Restore **CoverRelay_emulators** and choose **Overwrite**. It only holds the emulators you picked, so nothing else is overwritten.
   - **ES-DE:** open it again.

To choose a different emulator yourself, tap the one shown for the other front end. CoverRelay remembers it for next time. If nothing matches exactly, it may suggest the closest one, marked **Try**. **Select all** leaves those out.

**If you change emulators later:** CoverRelay keeps its own copy of your choices and checks for changes when you open it. A dot beside the front ends' names means something has changed. In the list, it's marked **Changed** and comes first. For iiSU, Cocoon and RetroHrai!, it only sees changes once there's a new backup.

**When front ends are updated:** CoverRelay reads the emulators ES-DE and RetroHrai! support from the versions on your device. For Cocoon it uses its own list, plus any emulators in your Cocoon backup.

Install the emulators and cores themselves as usual, as CoverRelay only copies the choice.

### Backups

Every copy of artwork, or of emulators to ES-DE, can be undone until its backup is deleted. Under **Options**, choose how many copies to keep backups of: the last 5, the last 20 or all of them, which is the default. **Delete** clears them all.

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
| L3 | Select or deselect everything listed |

## Where the art goes

| | iiSU | Cocoon | ES-DE | RetroHrai! | NeoStation |
|---|---|---|---|---|---|
| Icon | `icon` | `icon/` | `covers/` | `covers/` | `box2d/` |
| Logo | `title` | `logo/` | `marquees/` | `logos/` | `wheels/` |
| Hero | `hero_1` | `hero/` | `fanart/` | `fanart/` | `fanarts/` |
| Screenshot | `slide_1` | `screenshot_gameplay/` | `screenshots/` | `screenshots/` | `screenshots/` |
| Title screen | – | `screenshot_title/` | `titlescreens/` | – | – |

CoverRelay finds every folder itself except RetroHrai!'s, which you choose, and NeoStation's if its own folder can't be read. You can change them later under **Options**.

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

CoverRelay isn't affiliated with iiSU, Cocoon, ES-DE, RetroHrai! or NeoStation. Game names and artwork in the screenshots belong to their owners.
