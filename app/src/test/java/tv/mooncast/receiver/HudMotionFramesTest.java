package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.media.Caption;
import tv.mooncast.receiver.media.CaptionLayout;

/** Records production motion frames for the optional 1080p inspection boards. */
public final class HudMotionFramesTest {
    @Test public void eachSixteenMillisecondFrameKeepsCaptionsAboveTheTravellingBand()
            throws Exception {
        String directory = System.getenv("MOONCAST_HUD_CAPTURE_DIR");
        for (boolean animated : new boolean[] {true, false}) {
            for (boolean captions : new boolean[] {true, false}) {
                // Three rows, with a taller measured footprint at the large-font boundary.
                for (int height : new int[] {436, 532}) {
                    HudMotionTest.Rig r = new HudMotionTest.Rig(animated, true, true, height);
                    r.show(true);
                    capture(r, true, animated, captions, height, directory);
                    if (animated) r.end();
                    r.show(false);
                    capture(r, false, animated, captions, height, directory);
                    if (animated) r.end();
                }
            }
        }
    }

    private static void capture(HudMotionTest.Rig r, boolean entering, boolean animated,
            boolean captions, int height, String directory) throws Exception {
        int duration = entering ? 300 : 250;
        StringBuilder frames = new StringBuilder(
                "ms,alpha,translation,captionBottom,bandHeight,fontScale\n");
        for (int at = 0; at <= duration + 15; at += 16) {
            int millis = Math.min(at, duration);
            if (animated) r.frame((float) millis / duration);
            assertEquals("the title's parent only fades", 0, r.controls.y, 0);
            List<CaptionLayout.Block> cues = CaptionLayout.frame(1920, 1080, 1920, 1080)
                    .lay(List.of(Caption.atTheFoot("A caption above the controls")),
                            height + 24 - r.moving.y, 0, 58, 14, words -> words.length() * 26);
            if (r.controls.alpha > 0) {
                for (CaptionLayout.Block cue : cues) {
                    assertTrue("caption crossed the measured controls at " + millis,
                            cue.bottom <= 1080 - height + r.moving.y - 23);
                }
            }
            frames.append(millis).append(',').append(r.controls.alpha).append(',')
                    .append(r.moving.y).append(',').append(cues.get(0).bottom).append(',')
                    .append(height).append(',').append(height == 436 ? 1 : 2).append('\n');
        }
        if (directory == null) return;
        File out = new File(directory);
        assertTrue(out.isDirectory() || out.mkdirs());
        String name = (entering ? "entry" : "exit") + (captions ? "-captions" : "-plain")
                + (animated ? "" : "-animations-off") + (height == 436 ? "" : "-font2");
        Files.write(new File(out, name + ".csv").toPath(),
                frames.toString().getBytes(StandardCharsets.UTF_8));
    }
}
