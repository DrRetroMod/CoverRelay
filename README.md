# CoverRelay

Copies game artwork between iiSU, Cocoon and ES-DE on Android handhelds, in any direction. Works on one screen or two (AYN Thor and similar).

- Copies one game, one system or everything. One system is the default.
- **Keep it** (the default) only fills gaps. **Replace it** overwrites, after backing up the old files.
- Every copy can be undone. Backups are in `CoverRelay/backups` on internal storage.
- No internet permission.

## Where the art goes

| | iiSU | Cocoon | ES-DE |
|---|---|---|---|
| Icon | `icon` | `icon/` | `covers/` |
| Logo | `title` | `logo/` | `marquees/` |
| Hero | `hero_1` | `hero/` | `fanart/` |
| Screenshot | `slide_1` | `screenshot_gameplay/` | `screenshots/` |
| Title screen | | `screenshot_title/` | `titlescreens/` |

Games are matched by ROM filename. Cocoon files some systems under its own names (`megadrive` is `genesis`, `sfc` is `snes`); see `core/Systems.kt`.

## Build

```
./gradlew testDebugUnitTest assembleDebug
```

Needs Android 11 or later. The two-pane, controller-first layout was inspired by [Mimir](https://github.com/ItsRetroPup/Mimir) (MIT). No Mimir code or art is used.
