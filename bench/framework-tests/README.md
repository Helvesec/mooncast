# HUD framework regressions

These tests dispatch remote key down/up events through Android 11's decor, outside touch
mode, with the compiled MoonCast layout. The regular JVM suite pins the focus boundary;
these framework tests exercise Android's focus search and scrolling themselves.

Build `:app:assembleDebug`, then run `bench/hud-framework.py --help`. Supply a local,
newline-separated classpath for Robolectric 4.17 and its runtime dependencies, its Android
11 instrumented SDK directory, and an Android stub jar (the SDK or Gradle's mockable jar).
Set `JAVA_HOME` to the JDK used by the build. The runner downloads nothing, writes only
under `app/build/hud-framework`, and does not use adb or an emulator. None of these test
tools are packaged in MoonCast. A missing dependency is a failure, never a passing skip.

Use `--test tv.mooncast.receiver.card.CardWindowDepartureTest` to check overlay departure
through Android's dialog and window manager. It checks immediate removal for a launcher
frame and animated removal for MoonCast's frame, including both windows and the completion
callback.
