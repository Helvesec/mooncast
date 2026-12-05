package tv.mooncast.receiver;

import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

public final class DetachedCardInflationTest {
    @Test public void eachDetachedLayoutBecomesTheRootOfACardWindow() throws Exception {
        for (String name : new String[] {"FailureCardActivity", "HomeCardViews",
            "MusicCardWindow", "PairingCodeActivity", "SoundCardWindow"}) {
            String source = new String(Files.readAllBytes(new File(
                    "src/main/java/tv/mooncast/receiver/" + name + ".java").toPath()),
                    StandardCharsets.UTF_8).replaceAll("\\s+", " ");
            int exception = source.indexOf("@SuppressLint(\"InflateParams\")");
            int detached = source.indexOf(".inflate(R.layout.", exception);
            int window = source.indexOf("CardWindow.", detached);
            assertTrue(name, exception >= 0 && detached > exception && window > detached);
        }
    }
}
