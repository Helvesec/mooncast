package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.media.HandRunThread;

/** The last share ends its retained loss, without taking the other app's focus back. */
public class SharedFocusAbandonmentTest {
    @Test public void theLastShareDeliversOnlyAStillRetainedPermanentLossOnce() {
        for (String loss : List.of("none", "temporary", "permanent", "regained")) {
            HandRunThread main = new HandRunThread();
            List<String> events = new ArrayList<>();
            SharedFocus shared = new SharedFocus(new SoundFocus.Platform() {
                @Override public boolean request() { events.add("request"); return true; }
                @Override public void abandon() { events.add("abandon"); }
            }, main);
            SharedFocus.Part part = shared.part();
            part.tell(new SharedFocus.Listener() {
                @Override public void onLost() { throw new AssertionError("use the closing path"); }
                @Override public void onAbandonedWithLoss() {
                    events.add("retained loss");
                    assertFalse(part.awaitingArrival());
                    assertEquals("the deadline is cancelled before notification",
                            0, main.pendingTasks());
                    part.abandon();
                    part.cancelArrival();
                }
                @Override public void onLostForAMoment() {}
                @Override public void onRegained() {}
            });
            part.beginPlaybackArrival();
            part.request();
            main.pass(500);
            if (loss.equals("temporary")) shared.onLostForAMoment();
            if (loss.equals("permanent") || loss.equals("regained")) shared.onLost();
            if (loss.equals("regained")) shared.onRegained();
            part.abandon();
            List<String> expected = loss.equals("permanent")
                    ? List.of("request", "retained loss") : List.of("request", "abandon");
            assertEquals(loss, expected, events);
            part.cancelArrival();
            main.pass(60_000);
            assertEquals("nothing is delivered twice: " + loss, expected, events);
            assertEquals(0, main.pendingTasks());
        }
    }
}
