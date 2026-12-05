package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;

import java.util.Map;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;

public class StartHoldTest {
    /** What a page of Safari hands over, on an iPhone as on a Mac. */
    private static final PlaybackRequest PAGE = from("com.apple.WebKit.GPU");
    /** What X hands over as its viewer swipes from one video to the next. */
    private static final PlaybackRequest APP = from("com.atebits.Tweetie2");

    private static PlaybackRequest from(String client) {
        Map<String, Object> said = client == null ? Map.of() : Map.of("clientBundleID", client);
        return new PlaybackRequest("http://192.0.2.1/clip.mp4", 0, 0, 1, said);
    }

    /** The hold a phone was tried with: "playing" 1502 ms after "loading". */
    @Test public void theRuleIsOneAndAHalfSeconds() {
        assertEquals(1_500, StartHold.RULE_MS);
    }

    /** A bench that asks for nothing gets the rule, not a video of a page that is not held. */
    @Test public void aBenchThatAsksForNothingGetsTheRule() {
        assertEquals(StartHold.RULE_MS, StartHold.millis(StartHold.BY_RULE, PAGE));
    }

    @Test public void theWebPageRuleIncludesOtherWebKitProcesses() {
        for (String client : new String[] {"com.apple.WebKit.WebContent", "com.apple.WebKit.Networking"}) {
            assertEquals(client, StartHold.RULE_MS, StartHold.millis(StartHold.BY_RULE, from(client)));
        }
        assertEquals(0, StartHold.millis(StartHold.BY_RULE, from("com.apple.WebKitOther.GPU")));
    }

    /**
     * What an app hands over is not held as a rule: it plays with a player of its own, and
     * was seen to pay for the hold, not to need it. Nor is what a sender hands over that
     * names no client.
     */
    @Test public void whatAnAppHandsOverIsNotHeldAsARule() {
        assertEquals(0, StartHold.millis(StartHold.BY_RULE, APP));
        assertEquals(0, StartHold.millis(StartHold.BY_RULE, from("com.google.ios.youtube")));
        assertEquals(0, StartHold.millis(StartHold.BY_RULE, from(null)));
    }

    /**
     * A trial looks for how long the hold must be: its hold lasts what it asked for, and
     * 0 is no hold at all, the witness of every such trial. It is the same whoever hands
     * the video over.
     */
    @Test public void aTrialHoldsForExactlyWhatItAsked() {
        for (PlaybackRequest request : new PlaybackRequest[] {PAGE, APP}) {
            assertEquals(500, StartHold.millis(500, request));
            assertEquals(3_000, StartHold.millis(3_000, request));
            assertEquals(0, StartHold.millis(0, request));
        }
    }
}
