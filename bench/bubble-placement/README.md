# Bubble placement emulator fixture

A standalone HOME application exercises the [placement contract](../../docs/bubble-placement.md)
without installing another launcher. It has no dependency on the receiver and no release
variant. Its only integration is the public Binder endpoint. Never install this fixture on
a real television or change a real television's selected launcher with it.

Build from the repository root with the usual JDK and Android SDK:

```sh
./gradlew :bubble-placement-bench:assembleDebug
```

The APK is `bench/bubble-placement/build/outputs/apk/debug/bubble-placement-bench-debug.apk`.
Use a dedicated emulator with MoonCast installed. The following commands are for the person
running that emulator; every command explicitly names it. Substitute its serial and record
the existing HOME component before changing it:

```sh
adb -s EMULATOR_SERIAL shell cmd package resolve-activity --brief \
  -a android.intent.action.MAIN -c android.intent.category.HOME
adb -s EMULATOR_SERIAL install -r \
  bench/bubble-placement/build/outputs/apk/debug/bubble-placement-bench-debug.apk
adb -s EMULATOR_SERIAL shell cmd package set-home-activity \
  tv.mooncast.bench.bubble/.PlacementActivity
adb -s EMULATOR_SERIAL shell am start -W \
  -n tv.mooncast.bench.bubble/.PlacementActivity
```

If the emulator's package command does not offer `set-home-activity`, choose this fixture as
HOME through that emulator's app settings. This is fixture setup, not a new MoonCast setting.

Start a music session in MoonCast, then leave its music screen so the bubble is visible.
Returning to the fixture requests the upper-left area automatically. The fixture's status
and `BubblePlacementBench` log tag report **queued** or **ignored**; queued does not mean that
the current card fits.

End a session or remove the bubble while the fixture stays visible, then start another
session or show a sound card: the next bubble uses the same area without another request.

1. **Request upper-left area:** V1 moves the ordinary glass into the requested area.
   Its shadow and real blur, or smoked fallback, stay attached to it.
2. **Request AirPlay card (V2):** the card fills its frame on the right. Send a remote
   Play/Pause key during playback and check the sign on the disc. Repeat with Arabic and
   Persian selected in MoonCast and check that the composition and progress mirror.
3. **Withdraw area:** the ordinary bubble returns to its usual bottom-left corner.
4. **Too small:** a valid but tiny V1 area restores the default position without shrinking text.
5. **Out of screen:** the invalid message is ignored; the last valid request remains in force.
6. **Send twelve requests:** only the rate-eligible request is accepted. Check the log rather
   than just the last status line; further updates need a 250 ms gap.
7. **Open Settings:** `onPause` withdraws the request. Back to the fixture requests it again.
8. **Violate lifecycle:** the fixture opens Settings and deliberately sends another request
   three seconds later. Without an independent observation, a trusted selected launcher can
   do this even in the background. This demonstrates the documented trust limitation; it is
   not an example for a cooperative launcher to follow. Accessibility can revoke a request
   when another window is reported, but is not a foreground security boundary.

Also check these neighboring paths:

- Select the previous HOME application, then open the fixture as an ordinary app: its
  requests must be ignored. A request for another package/UID is covered by the receiver's
  boundary tests.
- Try font scale 2.0: the card keeps its ordinary text size; it uses the requested area only
  if the actual measured glass fits.
- Rotate a supported emulator, or change a row's height while the card is placed at the top:
  it must stay inside a sufficient area and keep its shadow aligned.
- Stop only this fixture process after a valid request: the lifetime Binder dies and the
  default position returns. Explicitly launching it again requests a new area.
- On Android 12 or later, toggle window blur on the emulator: the same moving window keeps
  its place while switching between blur and smoked glass.
- Disable Android animations: placement changes are immediate, without animation callbacks
  continuing to move the glass.

Restore the exact HOME component recorded above and uninstall the fixture when finished:

```sh
adb -s EMULATOR_SERIAL shell cmd package set-home-activity RECORDED_HOME_COMPONENT
adb -s EMULATOR_SERIAL uninstall tv.mooncast.bench.bubble
```

The receiver's release APK contains no fixture activity, debug command or bench client.
