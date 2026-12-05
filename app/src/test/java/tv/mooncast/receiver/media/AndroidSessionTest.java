package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import android.media.session.PlaybackState;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.TrackInfo;

/** Executes the session's real publication order at a recording platform boundary. */
public final class AndroidSessionTest {
    private final Recording platform = new Recording();
    private final Words words = new Words();
    private final AndroidSession session = new AndroidSession(platform, words);

    @Test public void loadingAtTheRequestedPositionIsPublishedBeforeActivation() {
        session.open(facts(PlaybackStatus.LOADING, 5_233, 0, 1, null, false));

        assertEquals(List.of("open", "metadata", "state", "active true"), platform.calls);
        State initial = platform.states.get(0);
        assertEquals(PlaybackState.STATE_BUFFERING, initial.state);
        assertEquals(5_233, initial.positionMs);
        assertEquals(0f, initial.speed, 0f);
        assertEquals(519, initial.actions);
        assertSame("activation sees the state already published", initial,
                platform.activated.get(0));
        Description description = platform.descriptions.get(0);
        assertEquals(-1, description.durationMs);
        assertNull(description.title);
        assertNull(description.artist);
        assertEquals(List.of(), words.asked);
    }

    @Test public void subsequentPlaybackChangesKeepTheirPositionSpeedAndAvailableOrders() {
        session.open(facts(PlaybackStatus.LOADING, 5_233, 60_000, 1, "Title", false));
        platform.calls.clear();

        session.say(facts(PlaybackStatus.PLAYING, 6_000, 60_000, 1.25, "Title", true));
        session.say(facts(PlaybackStatus.PAUSED, 7_000, 60_000, 1.25, "Title", true));

        assertEquals(List.of("state", "state"), platform.calls);
        assertEquals("unchanged metadata is not republished", 1, platform.descriptions.size());
        State playing = platform.states.get(1);
        assertEquals(PlaybackState.STATE_PLAYING, playing.state);
        assertEquals(6_000, playing.positionMs);
        assertEquals(1.25f, playing.speed, 0f);
        assertEquals(847, playing.actions);
        State paused = platform.states.get(2);
        assertEquals(PlaybackState.STATE_PAUSED, paused.state);
        assertEquals(7_000, paused.positionMs);
        assertEquals(0f, paused.speed, 0f);
        assertEquals(847, paused.actions);
        assertEquals("updates do not activate again", 1, platform.activated.size());
    }

    @Test public void aChangedDescriptionIsPublishedBeforeItsNewState() {
        session.open(facts(PlaybackStatus.LOADING, 0, 0, null));
        platform.calls.clear();

        session.say(facts(PlaybackStatus.PLAYING, 2_000, 80_000, "Loaded title"));

        assertEquals(List.of("metadata", "state"), platform.calls);
        Description loaded = platform.descriptions.get(1);
        assertEquals(80_000, loaded.durationMs);
        assertEquals("Loaded title", loaded.title);
        assertNull(loaded.artist);
    }

    @Test public void namedSoundKeepsTheCardsUntitledAndOriginLabels() {
        SessionFacts unnamed = facts(PlaybackStatus.LOADING, 0, 0, null)
                .namedAs(new TrackInfo("", "", ""), "Sender");
        session.open(unnamed);

        Description initial = platform.descriptions.get(0);
        assertEquals("Untitled", initial.title);
        assertEquals("Source: Sender", initial.artist);
        assertEquals(List.of("untitled", "origin Sender"), words.asked);

        session.say(unnamed);
        assertEquals("unchanged labels are not read again", 2, words.asked.size());
        session.say(facts(PlaybackStatus.PLAYING, 2_000, 60_000, null)
                .namedAs(new TrackInfo("Track", "Artist", "Album"), "Sender"));
        Description named = platform.descriptions.get(1);
        assertEquals("Track", named.title);
        assertEquals("Artist", named.artist);
        assertEquals("an artist needs no origin label", 2, words.asked.size());
    }

    @Test public void theUnnamedSenderUsesTheLabelsEmptyOrigin() {
        session.open(facts(PlaybackStatus.LOADING, 0, 0, null)
                .namedAs(new TrackInfo("Track", "", ""), null));

        Description initial = platform.descriptions.get(0);
        assertEquals("Track", initial.title);
        assertEquals("Source", initial.artist);
        assertEquals(List.of("origin "), words.asked);
    }

    @Test public void closingDeactivatesBeforeReleaseAndIgnoresLaterUpdates() {
        SessionFacts initial = facts(PlaybackStatus.LOADING, 5_233, 0, null);
        session.say(initial);
        session.close();
        assertEquals(List.of(), platform.calls);
        session.open(initial);
        platform.calls.clear();

        session.close();
        session.close();
        session.say(facts(PlaybackStatus.PLAYING, 7_000, 60_000, "Title"));

        assertEquals(List.of("active false", "release"), platform.calls);
        assertEquals(1, platform.states.size());
    }

    @Test public void reopeningPublishesEvenAnIdenticalDescriptionBeforeActivation() {
        SessionFacts initial = facts(PlaybackStatus.LOADING, 5_233, 0, null);
        session.open(initial);
        session.close();
        platform.calls.clear();

        session.open(initial);

        assertEquals(List.of("open", "metadata", "state", "active true"), platform.calls);
        assertEquals(2, platform.descriptions.size());
        assertSame(platform.states.get(1), platform.activated.get(1));
    }

    private static SessionFacts facts(PlaybackStatus status, long positionMs, long durationMs,
            String title) {
        return facts(status, positionMs, durationMs, 1, title, false);
    }

    private static SessionFacts facts(PlaybackStatus status, long positionMs, long durationMs,
            double wantedRate, String title, boolean moves) {
        return new SessionFacts(status, positionMs, durationMs, wantedRate, title, moves);
    }

    private static final class Recording implements AndroidSession.Platform {
        final List<String> calls = new ArrayList<>();
        final List<Description> descriptions = new ArrayList<>();
        final List<State> states = new ArrayList<>();
        final List<State> activated = new ArrayList<>();
        private State state;

        @Override public void open() {
            state = null;
            calls.add("open");
        }

        @Override public void setMetadata(long durationMs, String title, String artist) {
            calls.add("metadata");
            descriptions.add(new Description(durationMs, title, artist));
        }

        @Override public void setPlaybackState(int state, long positionMs, float speed,
                long actions) {
            calls.add("state");
            this.state = new State(state, positionMs, speed, actions);
            states.add(this.state);
        }

        @Override public void setActive(boolean active) {
            calls.add("active " + active);
            if (active) activated.add(state);
        }

        @Override public void release() { calls.add("release"); }
    }

    private static final class Description {
        final long durationMs;
        final String title;
        final String artist;
        Description(long durationMs, String title, String artist) {
            this.durationMs = durationMs;
            this.title = title;
            this.artist = artist;
        }
    }

    private static final class State {
        final int state;
        final long positionMs;
        final float speed;
        final long actions;
        State(int state, long positionMs, float speed, long actions) {
            this.state = state;
            this.positionMs = positionMs;
            this.speed = speed;
            this.actions = actions;
        }
    }

    private static final class Words implements AndroidSession.Labels {
        final List<String> asked = new ArrayList<>();
        @Override public String untitled() {
            asked.add("untitled");
            return "Untitled";
        }
        @Override public String origin(String sender) {
            asked.add("origin " + sender);
            return sender.isEmpty() ? "Source" : "Source: " + sender;
        }
    }
}
