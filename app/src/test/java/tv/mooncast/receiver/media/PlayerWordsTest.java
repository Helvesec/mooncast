package tv.mooncast.receiver.media;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.UnknownHostException;
import org.junit.Test;

public class PlayerWordsTest {
    @Test public void mediaErrorKeepsTheUrlOutOfTheJournal() {
        String marker = "fixture-client.invalid";
        IOException error = new IOException("Failed to read https://" + marker + "/video");
        String description = PlayerWords.error(2001, "ERROR_CODE_IO_UNSPECIFIED", error);

        assertTrue(description.contains("IOException"));
        assertFalse("The player error exposed the URL host", description.contains(marker));
    }

    @Test public void nestedNetworkErrorKeepsTheAddressOutOfTheJournal() {
        String marker = "fixture-client.invalid";
        IOException error = new IOException("Network error", new UnknownHostException(marker));
        String description = PlayerWords.error(2001, "ERROR_CODE_IO_UNSPECIFIED", error);

        assertTrue(description.contains("UnknownHostException"));
        assertFalse("The player error exposed the unresolved host", description.contains(marker));
    }
}
