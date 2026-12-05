package tv.mooncast.receiver.media;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;

public final class PhotoDecoderPolicyTest {
    @Test public void untrustedPhotosUseTheMaintainedExifParser() throws Exception {
        String source = new String(Files.readAllBytes(Path.of("src/main/java/tv/mooncast/"
                + "receiver/media/PhotoDecoder.java")), StandardCharsets.UTF_8);
        assertTrue(source, source.contains("import androidx.exifinterface.media.ExifInterface;"));
        assertFalse(source, source.contains("import android.media.ExifInterface;"));
    }
}
