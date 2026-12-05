package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** What a test sender turned away by the receiver is told. */
public final class SenderExceptionTest {
    @Test public void aRefusalForTheCodeSaysHowToPassIt() {
        for (String target : new String[] {"/pair-setup", "/play", "/pair-verify"}) {
            SenderException refused = SenderException.refused("POST", target, 470);
            assertEquals(SenderException.Reason.REFUSED, refused.reason());
            assertTrue(refused.getMessage(),
                    refused.getMessage().startsWith("POST " + target + " answered 470: "));
            assertTrue(refused.getMessage(), refused.getMessage().contains("requires the code"));
            assertTrue(refused.getMessage(), refused.getMessage().contains("--no-require-code"));
        }
    }

    @Test public void aRefusalOfTheCodeItselfOrOfAnotherKindSaysNothingMore() {
        // On the requests that carry the code, 470 is a wrong code or pairing held back.
        assertEquals("POST /pair-setup-pin answered 470",
                SenderException.refused("POST", "/pair-setup-pin", 470).getMessage());
        assertEquals("POST /pair-pin-start answered 470",
                SenderException.refused("POST", "/pair-pin-start", 470).getMessage());
        assertEquals("POST /play answered 404",
                SenderException.refused("POST", "/play", 404).getMessage());
        assertFalse(SenderException.codeHint("/reverse", 101).contains("code"));
    }
}
