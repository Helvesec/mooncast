package tv.mooncast.receiver.media;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;

public class MusicClipsTest {
    private static final String MUSIC = "com.google.ios.youtubemusic";
    private final HandRunThread main = new HandRunThread();
    private final MusicClips clips = new MusicClips(main);

    @Test public void onlyTheObservedExactMusicClientStartsADirectClip() {
        assertFalse(start(request(MUSIC, "sender-a", "first"), false, false));
        assertTrue(clips.direct());

        for (String client : List.of("", "unobserved.music.app", "com.google.ios.youtube",
                "com.apple.mobilesafari", "com.apple.WebKit.GPU", MUSIC + ".extension",
                "COM.GOOGLE.IOS.YOUTUBEMUSIC", " " + MUSIC, MUSIC + " ")) {
            assertFalse(start(request(client, "sender-a", "first"), false, false));
            assertFalse(client, clips.direct());
        }
    }

    @Test public void missingAndNonTextClientIdentifiersAreNotMusicClients() {
        Object nameLikeAnId = new Object() {
            @Override public String toString() { return MUSIC; }
        };
        for (Object client : List.of(17L, true, new byte[] {1}, List.of(MUSIC),
                Map.of("name", MUSIC), nameLikeAnId)) {
            assertFalse(start(request(client, "sender-a", "first"), false, false));
            assertFalse("a " + client.getClass().getSimpleName() + " is no bundle ID",
                    clips.direct());
        }
        assertFalse(start(request(null, "sender-a", "first"), false, false));
        assertFalse(clips.direct());
    }

    @Test public void aClipOverAMirrorDoesNotRetainADirectChoice() {
        heard("sender-a");
        assertFalse(start(request(MUSIC, "sender-a", "next"), false, true));
        assertFalse(clips.direct());
        clips.heardAlone();

        assertFalse("the mirror clip did not retain a direct-clip choice",
                start(request(MUSIC, "sender-a", "again"), false, false));
        assertTrue(clips.direct());
    }

    @Test public void theSameSenderKeepsItsChoiceAcrossDifferentClipAddresses() {
        heard("sender-a");

        assertTrue(start(request(MUSIC, "sender-a", "next"), false, false));
        assertTrue(clips.direct());
        clips.ended();
        assertTrue("the next track keeps that choice until explicitly seen or forgotten",
                start(request(MUSIC, "sender-a", "third"), false, false));
    }

    @Test public void theSameAddressDoesNotCarryAChoiceToAnotherSender() {
        heard("sender-a");

        assertFalse(start(request(MUSIC, "sender-b", "first"), false, false));
        assertTrue(clips.direct());
        assertFalse("the replaced sender's choice is no longer retained",
                start(request(MUSIC, "sender-a", "first"), false, false));
    }

    @Test public void anUnidentifiedSenderNeverInheritsOrRetainsTheChoice() {
        heard("");
        assertFalse(start(request(MUSIC, "", "first"), false, false));
        heard("sender-a");
        assertFalse(start(request(MUSIC, null, "first"), false, false));
        assertTrue(clips.direct());
        clips.heardAlone();
        assertFalse(start(request(MUSIC, null, "first"), false, false));
        assertFalse(start(request(MUSIC, "sender-a", "first"), false, false));
    }

    @Test public void returningToTheImageClearsTheChoiceForFollowingClips() {
        heard("sender-a");
        clips.seen();

        assertTrue("returning does not change the kind of the current video", clips.direct());
        assertFalse(start(request(MUSIC, "sender-a", "next"), false, false));
        clips.heardAlone();
        clips.ended();
        assertTrue("leaving it again is a new choice",
                start(request(MUSIC, "sender-a", "third"), false, false));
    }

    @Test public void forgettingPlaybackClearsBothTheCurrentKindAndTheChoice() {
        heard("sender-a");
        clips.forget();
        assertFalse(clips.direct());
        clips.heardAlone();

        assertFalse(start(request(MUSIC, "sender-a", "next"), false, false));
        assertTrue(clips.direct());
    }

    @Test public void anOrdinaryVideoClearsTheMusicChoiceEvenForTheSameSender() {
        heard("sender-a");
        assertFalse(start(request("com.google.ios.youtube", "sender-a", "first"),
                false, false));
        assertFalse(clips.direct());
        clips.heardAlone();

        assertFalse(start(request(MUSIC, "sender-a", "next"), false, false));
    }

    @Test public void onlyAnEndedClipWithinTheDeadlineCanPassItsChoice() {
        heard("sender-a");
        main.pass(MusicClips.FOLLOW_MS - 1);
        assertTrue(start(request(MUSIC, "sender-a", "second"), false, false));
        assertFalse("an active clip cannot pass its choice to a replacement",
                start(request(MUSIC, "sender-a", "third"), false, false));
        clips.heardAlone();
        clips.ended();
        main.pass(1_000);
        clips.ended();
        main.pass(500);
        assertFalse("a duplicate stop cannot extend the deadline",
                start(request(MUSIC, "sender-a", "late"), false, false));
    }

    @Test public void aReplacementWhilePlayingNeverInheritsTheChoiceEvenNearClockZero() {
        start(request(MUSIC, "sender-a", "first"), false, false);
        clips.heardAlone();
        main.pass(100);
        assertFalse(start(request(MUSIC, "sender-a", "next"), false, false));
    }

    private boolean start(PlaybackRequest request, boolean music, boolean mirror) {
        MusicClips.Next next = clips.next(request, music, mirror);
        clips.start(next);
        return next.follows;
    }

    @Test public void aDecisionAtTheWindowEdgeIsNotReevaluatedWhileOpening() {
        heard("sender-a");
        main.pass(MusicClips.FOLLOW_MS - 1);
        MusicClips.Next next = clips.next(request(MUSIC, "sender-a", "second"), false, false);
        main.elapseWithoutRunning(1);
        clips.start(next);
        assertTrue(next.follows);
        clips.ended();
        assertTrue("the accepted clip kept the viewer's choice",
                clips.next(request(MUSIC, "sender-a", "third"), false, false).follows);
    }

    private void heard(String sender) {
        assertFalse(start(request(MUSIC, sender, "first"), false, false));
        assertTrue(clips.direct());
        clips.heardAlone();
        clips.ended();
    }

    private static PlaybackRequest request(Object client, String sender, String video) {
        Map<String, Object> parameters = client == null ? Map.of()
                : Map.of("clientBundleID", client);
        return new PlaybackRequest("https://example.test/" + video + ".mp4", 0, 0, 1,
                parameters).withSenderSession("play-" + video)
                .withSenderDevice(sender == null || sender.isEmpty() ? sender
                        : sender.equals("sender-a") ? "0x02005e10abc1" : "0x02005e10abc2");
    }
}
