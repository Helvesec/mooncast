package tv.mooncast.receiver.card;

import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/** Header-only JVM preview: native home cards and window composition are not simulated. */
public final class HomeHeaderRenderingTest {
    @Test public void theHomeHeaderKeepsItsLandscapeAndOfficialLogoWithoutTheMusicShade()
            throws Exception {
        try (AwtMusicPen home = new AwtMusicPen(1920, 1080);
                AwtMusicPen music = new AwtMusicPen(1920, 1080)) {
            MusicScreenRenderingTest.drawLandscape(home, false);
            MusicScreenRenderingTest.drawLandscape(music, true);
            assertTrue("home retains its existing landscape brightness",
                    (home.pixel(960, 540) & 255) > (music.pixel(960, 540) & 255));
            MusicScreenRenderingTest.header(home, false);
            String output = System.getenv("MOONCAST_CAPTURE_DIR");
            if (output != null && !output.isBlank()) {
                home.write(new File(output, "home-logo.png"));
                String policy = "{\n  \"native_capture\": false,\n"
                        + "  \"kind\": \"JVM rendering: official header over the home landscape\",\n"
                        + "  \"home_cards\": \"not rendered\",\n"
                        + "  \"clock\": \"host font metrics; native shadow not simulated\"\n}\n";
                Files.write(new File(output, "home-logo-policy.json").toPath(),
                        policy.getBytes(StandardCharsets.UTF_8));
            }
        }
    }
}
