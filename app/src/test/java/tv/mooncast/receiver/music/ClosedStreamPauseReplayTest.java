package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.media.HandRunThread;
import tv.mooncast.receiver.playback.AudioPosition;

/**
 * An iPhone whose music stream closes while its session goes on, replayed at its measured pace
 * (milliseconds after the first fact of each case). A stream that nothing follows leaves the
 * music paused, on its screen or in its card, and the next play/pause asks to play; the end of
 * the session, and a video of the sender, still end it.
 */
public class ClosedStreamPauseReplayTest {
    private static final TrackInfo TRACK = new TrackInfo("Track", "Artist", "Album");
    private static final TrackInfo NEXT = new TrackInfo("Next", "Artist", "Album");
    private static final long DEADLINE = NowPlaying.CLOSE_DELAY_MS;

    private static final class Shown implements NowPlaying.Screen {
        int ended;
        @Override public void onTrackChanged() { }
        @Override public void onMusicEnded() { ended++; }
    }

    private static final class Rig implements MusicHost, NowPlaying.Holder, AutoCloseable {
        final HandRunThread main = new HandRunThread();
        final NowPlaying<String> music = new NowPlaying<>(this, this);
        final List<MusicCommand> commands = new ArrayList<>();
        final List<Shown> cards = new ArrayList<>();
        Consumer<MusicCommand.Result> completion;
        boolean media;
        int opens;
        long start;
        AudioPosition.Snapshot output;

        @Override public boolean holdsScreen() { return media; }
        @Override public void openMusicScreen() { opens++; }
        @Override public NowPlaying.Screen layMusicCard() {
            Shown card = new Shown();
            cards.add(card);
            return card;
        }
        @Override public long nanoTime() { return main.nowMs() * 1_000_000L; }
        @Override public AudioPosition.Snapshot audioPosition() { return output; }
        @Override public void later(Runnable task, long delayMs) {
            main.postDelayed(task, delayMs);
        }
        @Override public void onViewerSilenced(boolean silenced) { }
        @Override public void musicCommand(MusicCommand command,
                Consumer<MusicCommand.Result> completed) {
            commands.add(command);
            completion = completed;
        }
        @Override public void close() { music.onSessionClosed(); }

        /** The music plays on its screen, or in its card; the replay starts now. */
        Shown playing(boolean inCard) {
            music.onSessionOpened("Sender");
            music.onSoundOpened();
            music.onTrackInfo(TRACK, nanoTime());
            music.onArtwork("cover");
            state(TrackPlaybackState.PLAYING);
            music.onProgress(new TrackProgress(5_000, 180_000, nanoTime(), -1, 0), nanoTime());
            main.pass(NowPlaying.OPEN_DELAY_MS);
            Shown screen = new Shown();
            assertTrue(music.attach(screen));
            start = main.nowMs();
            if (!inCard) return screen;
            assertTrue(music.onScreenHidden(screen, false, true));
            return cards.get(0);
        }

        /** Passes until {@code atMs} after the start of the replay. */
        void at(long atMs) { main.pass(start + atMs - main.nowMs()); }
        void state(TrackPlaybackState state) { music.onPlaybackState(state, nanoTime()); }
        void key(int code) { music.onViewerKey(code); }
        void accepted() { completion.accept(MusicCommand.Result.ACCEPTED); }

        /** The video of the sender takes the screen, as the media screen does. */
        void lend() {
            media = true;
            music.onScreenLent();
            music.onMediaShowing(true);
        }

        void giveBack() {
            media = false;
            music.onMediaShowing(false);
            music.onScreenReturned();
        }

        /** What the screen or the card says; sound arrives only while its stream is open. */
        MusicFace.State face() {
            boolean playing = music.soundOpen() && !music.knownPaused();
            return MusicFace.of(music.track(), music.senderName(), playing, music.silenced(),
                    music.restored(), music.positionMs(), music.durationMs()).state;
        }

        /**
         * Spotify paused on the phone, at the pace of its answer to a pause: "paused", no cover
         * at 12 ms, "playing" at 24 ms, the cover again at 62 ms, the stream closed at 2 054 ms.
         */
        void spotifyPausedOnThePhone() {
            state(TrackPlaybackState.PAUSED);
            at(12);
            music.onArtwork(null);
            at(24);
            state(TrackPlaybackState.PLAYING);
            at(62);
            music.onArtwork("cover");
            at(2_054);
            music.onSoundClosed();
        }

        /** Paused just past the deadline of a stream closed at {@code closedMs}, not before. */
        void pausedAtTheDeadline(long closedMs, Shown shown) {
            at(closedMs + DEADLINE - 1);
            assertFalse(music.knownPaused());
            at(closedMs + DEADLINE);
            assertTrue("nothing followed the stream: a pause", music.knownPaused());
            assertEquals(0, shown.ended);
            assertEquals(MusicFace.State.PAUSED, face());
        }
    }

    /**
     * Spotify paused on the phone: "paused", no cover 12 ms later, "playing" at 24 ms, the cover
     * again at 62 ms, the stream closed at 2 054 ms; the burst and its pace are those that answer
     * a pause. The music closed three seconds after its stream. It now stays paused, and the next
     * OK or play key asks to play; the stream it brings back plays on the same screen or card.
     */
    @Test public void spotifyPausedOnThePhoneStaysPausedAndTheNextKeyResumesIt() {
        for (boolean inCard : new boolean[] {false, true}) {
            for (int code : new int[] {KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_MEDIA_PLAY}) {
                try (Rig rig = new Rig()) {
                    Shown shown = rig.playing(inCard);
                    rig.spotifyPausedOnThePhone();
                    rig.pausedAtTheDeadline(2_054, shown);
                    rig.at(15_000);
                    assertEquals("the music stays while the phone is connected", 0, shown.ended);
                    assertEquals(MusicFace.State.PAUSED, rig.face());
                    assertEquals(TRACK, rig.music.track());
                    assertEquals(1, rig.opens);
                    assertEquals(inCard ? 1 : 0, rig.cards.size());

                    rig.key(code);
                    assertEquals(List.of(MusicCommand.PLAY), rig.commands);
                    rig.at(15_049);
                    rig.accepted();
                    rig.at(16_100);
                    rig.music.onSoundOpened();
                    rig.state(TrackPlaybackState.PLAYING);
                    assertTrue("SETUP and playing still await heard output", rig.music.knownPaused());
                    rig.at(16_220);
                    rig.output = new AudioPosition.Snapshot(100_001, 44_100, rig.nanoTime(),
                            new Object());
                    rig.music.tick(rig.nanoTime(), true);
                    assertFalse(rig.music.knownPaused());
                    rig.at(30_000);
                    assertEquals(0, shown.ended);
                    assertEquals(1, rig.opens);
                    assertEquals(inCard ? 1 : 0, rig.cards.size());
                }
            }
        }
    }

    /**
     * Within the deadline of the stream closed by a pause made on the phone, the screen and the
     * card already say "En pause": OK and the play keys ask to play, as they do past it. They
     * asked to pause, which the paused phone ignored, until the deadline. The pause key pauses.
     */
    @Test public void withinTheDeadlineThePlayKeysFollowThePausedFace() {
        int[] codes = {KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_MEDIA_PAUSE};
        for (boolean inCard : new boolean[] {false, true}) {
            for (int code : codes) {
                for (long pressMs : new long[] {2_054 + 1_000, 3_500, 2_054 + DEADLINE - 1}) {
                    try (Rig rig = new Rig()) {
                        rig.playing(inCard);
                        rig.spotifyPausedOnThePhone();
                        rig.at(pressMs);
                        assertFalse("within the deadline", rig.music.knownPaused());
                        assertEquals(MusicFace.State.PAUSED, rig.face());
                        rig.key(code);
                        MusicCommand asked = code == KeyEvent.KEYCODE_MEDIA_PAUSE
                                ? MusicCommand.PAUSE : MusicCommand.PLAY;
                        String press = code + " at " + pressMs + (inCard ? " in card" : "");
                        assertEquals(press, List.of(asked), rig.commands);
                    }
                }
            }
        }
    }

    /**
     * A stream closed after "playing" alone, as an iPhone closed one with its session open and
     * nothing said for 89 s: OK a second after the close asks to play, as the face says paused.
     */
    @Test public void aStreamClosedAfterPlayingAloneAsksToPlayWithinTheDeadline() {
        for (boolean inCard : new boolean[] {false, true}) {
            try (Rig rig = new Rig()) {
                rig.playing(inCard);
                rig.at(500);
                rig.state(TrackPlaybackState.PLAYING);
                rig.at(1_000);
                rig.music.onSoundClosed();
                rig.at(2_000);
                assertEquals(MusicFace.State.PAUSED, rig.face());
                rig.key(KeyEvent.KEYCODE_DPAD_CENTER);
                assertEquals(List.of(MusicCommand.PLAY), rig.commands);
            }
        }
    }

    /**
     * An undeclared gap between two tracks that both play: the stream closed and the next one
     * opened 3 280 ms later. The face says paused within it, and OK asks to play, which the
     * playing phone ignores, rather than pausing the next track. Once it plays, OK pauses.
     */
    @Test public void aPressInAnUndeclaredGapBetweenTwoTracksAsksToPlay() {
        try (Rig rig = new Rig()) {
            Shown screen = rig.playing(false);
            rig.music.onSoundClosed();
            rig.at(1_000);
            assertEquals(MusicFace.State.PAUSED, rig.face());
            rig.key(KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals(List.of(MusicCommand.PLAY), rig.commands);
            rig.at(1_049);
            rig.accepted();
            rig.at(3_280);
            rig.music.onSoundOpened();
            rig.music.onTrackInfo(NEXT, rig.nanoTime());
            rig.state(TrackPlaybackState.PLAYING);
            rig.at(20_000);
            assertTrue(rig.music.soundOpen());
            assertFalse(rig.music.knownPaused());
            rig.commands.clear();
            rig.key(KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals(List.of(MusicCommand.PAUSE), rig.commands);
            assertEquals(0, screen.ended);
            assertEquals(1, rig.opens);
        }
    }

    /**
     * The viewer opens the app from the card within the deadline of a stream closed by a pause
     * made on the phone: nothing plays nor is held paused yet, and the home screen of the app
     * comes. Once the pause is held, the screen of the music comes over it, as the next sound's
     * does. The viewer stayed on the home screen instead.
     */
    @Test public void theAppOpenedWithinTheDeadlineGetsTheScreenOfTheHeldPause() {
        for (long openedMs : new long[] {3_000, 2_054 + DEADLINE - 1}) {
            try (Rig rig = new Rig()) {
                Shown card = rig.playing(true);
                rig.spotifyPausedOnThePhone();
                rig.at(openedMs);
                assertFalse(rig.music.onAppOpened());
                assertEquals("the card goes under the home screen", 1, card.ended);
                assertEquals(1, rig.opens);
                rig.at(2_054 + DEADLINE);
                assertTrue(rig.music.knownPaused());
                assertEquals("opened at " + openedMs, 2, rig.opens);
                Shown screen = new Shown();
                assertTrue(rig.music.attach(screen));
                assertEquals(MusicFace.State.PAUSED, rig.face());
                rig.key(KeyEvent.KEYCODE_DPAD_CENTER);
                assertEquals(List.of(MusicCommand.PLAY), rig.commands);
                rig.at(20_000);
                assertEquals(0, screen.ended);
                assertEquals(2, rig.opens);
                assertEquals(1, rig.cards.size());
            }
        }
    }

    /** YouTube Music paused on the phone said so: OK asks to play from the close on. */
    @Test public void aPauseSaidAloneAsksToPlayWithinTheDeadline() {
        try (Rig rig = new Rig()) {
            rig.playing(false);
            rig.state(TrackPlaybackState.PAUSED);
            rig.at(1_613);
            rig.music.onSoundClosed();
            rig.at(2_613);
            rig.key(KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals(List.of(MusicCommand.PLAY), rig.commands);
        }
    }

    /**
     * The stream closed under the video of the sender, which then gave the screen back: the
     * music awaits its sound again rather than a paused stream, and OK still pauses it.
     */
    @Test public void aStreamClosedUnderTheVideoStillPausesOnceGivenBack() {
        try (Rig rig = new Rig()) {
            rig.playing(false);
            rig.at(218);
            rig.lend();
            rig.at(2_024);
            rig.music.onSoundClosed();
            rig.at(141_379);
            rig.giveBack();
            rig.at(142_379);
            rig.key(KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals(List.of(MusicCommand.PAUSE), rig.commands);
        }
    }

    /**
     * YouTube Music paused on the phone: "paused" alone, the stream closed 1 613 ms later; the
     * screen stayed three minutes, the viewer left it with Home at 183 388 ms, and the phone
     * played again over a new stream at 186 351 ms.
     */
    @Test public void youTubeMusicPausedOnThePhoneStaysAsBefore() {
        try (Rig rig = new Rig()) {
            Shown screen = rig.playing(false);
            rig.state(TrackPlaybackState.PAUSED);
            rig.at(1_613);
            rig.music.onSoundClosed();
            rig.at(183_388);
            assertTrue(rig.music.knownPaused());
            assertEquals(MusicFace.State.PAUSED, rig.face());
            assertTrue(rig.music.onScreenHidden(screen, false, true));
            assertEquals(1, rig.cards.size());
            rig.at(186_351);
            rig.music.onSoundOpened();
            rig.state(TrackPlaybackState.PLAYING);
            assertFalse(rig.music.knownPaused());
            rig.at(200_000);
            assertEquals(0, rig.cards.get(0).ended);
            assertEquals(1, rig.opens);
        }
    }

    /**
     * A phone that stops playing here ends its session 152 ms after closing its stream; another
     * ended it 13 316 ms after, with nothing in between. The music ends with the session, and
     * no order goes to the phone.
     */
    @Test public void theEndOfTheSessionStillEndsTheMusic() {
        for (boolean inCard : new boolean[] {false, true}) {
            for (long endMs : new long[] {152, 13_316}) {
                try (Rig rig = new Rig()) {
                    Shown shown = rig.playing(inCard);
                    rig.music.onSoundClosed();
                    if (endMs > DEADLINE) rig.pausedAtTheDeadline(0, shown);
                    rig.at(endMs);
                    assertEquals(0, shown.ended);
                    rig.music.onSessionClosed();
                    assertEquals(1, shown.ended);
                    rig.at(endMs + 30_000);
                    assertEquals(1, rig.opens);
                    assertEquals(inCard ? 1 : 0, rig.cards.size());
                    assertTrue(rig.commands.isEmpty());
                }
            }
        }
    }

    /**
     * YouTube Music going to its video, in the card: "playing" at 0 and 33 ms, "paused" at 55,
     * "playing" at 122 and 133 ms, the video at 218 ms, "playing" at 624 ms, the stream closed
     * at 2 024 ms. The videos kept the screen until 141 379 ms, another took it at 143 438 ms,
     * and a stream opened at 147 603 ms as it gave the screen back. Nothing of it is a pause:
     * the card goes and comes as it did before closed streams were taken for pauses.
     */
    @Test public void aVideoOfTheSenderStillEndsTheMusicAsBefore() {
        try (Rig rig = new Rig()) {
            Shown card = rig.playing(true);
            rig.state(TrackPlaybackState.PLAYING);
            rig.at(33);
            rig.state(TrackPlaybackState.PLAYING);
            rig.at(55);
            rig.state(TrackPlaybackState.PAUSED);
            rig.at(122);
            rig.state(TrackPlaybackState.PLAYING);
            rig.at(133);
            rig.state(TrackPlaybackState.PLAYING);
            rig.at(218);
            rig.lend();
            assertEquals("the card goes under the video", 1, card.ended);
            rig.at(624);
            rig.state(TrackPlaybackState.PLAYING);
            rig.at(2_024);
            rig.music.onSoundClosed();
            rig.at(141_378);
            assertFalse(rig.music.knownPaused());
            rig.at(141_379);
            rig.giveBack();
            assertEquals(2, rig.cards.size());
            Shown back = rig.cards.get(1);
            rig.at(143_438);
            rig.lend();
            assertFalse(rig.music.knownPaused());
            assertEquals("the card goes under the next video", 1, back.ended);
            rig.at(147_603);
            rig.music.onSoundOpened();
            rig.giveBack();
            assertEquals("the card comes back with the sound", 3, rig.cards.size());
            rig.at(147_603 + 10_000);
            assertEquals(0, rig.cards.get(2).ended);
            assertFalse(rig.music.knownPaused());
            assertEquals(1, rig.opens);
        }
    }

    /**
     * A video that comes once the music is paused: the stream closed with nothing said, and the
     * video came 8 559 ms later. The music had ended three seconds after its stream; it now ends
     * when the video comes, and does not come back after it.
     */
    @Test public void aVideoAfterTheDeadlineEndsThePausedMusic() {
        for (boolean inCard : new boolean[] {false, true}) {
            try (Rig rig = new Rig()) {
                Shown shown = rig.playing(inCard);
                rig.music.onSoundClosed();
                rig.pausedAtTheDeadline(0, shown);
                rig.at(8_559);
                rig.lend();
                assertEquals(1, shown.ended);
                assertFalse(rig.music.knownPaused());
                rig.at(20_000);
                rig.giveBack();
                rig.at(40_000);
                assertEquals(1, rig.opens);
                assertEquals(inCard ? 1 : 0, rig.cards.size());
            }
        }
    }

    /**
     * A video that comes within the deadline: the stream closed, the video came at 2 372 ms and
     * gave the screen back at 2 821 ms. The music waits under it, then ends three seconds after
     * the screen came back with nothing, as before.
     */
    @Test public void aVideoWithinTheDeadlineLeavesTheMusicToEndAfterIt() {
        try (Rig rig = new Rig()) {
            Shown screen = rig.playing(false);
            rig.music.onSoundClosed();
            rig.at(2_372);
            rig.lend();
            rig.at(2_821);
            rig.giveBack();
            rig.at(2_821 + DEADLINE - 1);
            assertEquals(0, screen.ended);
            assertFalse(rig.music.knownPaused());
            rig.at(2_821 + DEADLINE);
            assertEquals(1, screen.ended);
        }
    }

    /**
     * Track changes: Spotify moved to the next track over its open stream (accepted at 11 ms,
     * its sheet and "playing" at 96 ms, no cover at 132 ms, "playing" at 145 ms); another
     * stream closed and the next opened 48 ms later. The music plays on, and OK pauses it.
     */
    @Test public void aTrackChangeKeepsTheMusicPlaying() {
        for (boolean reopened : new boolean[] {false, true}) {
            try (Rig rig = new Rig()) {
                Shown screen = rig.playing(false);
                if (reopened) {
                    rig.music.onSoundClosed();
                    rig.at(48);
                    rig.music.onSoundOpened();
                } else {
                    rig.key(KeyEvent.KEYCODE_MEDIA_NEXT);
                    rig.at(11);
                    rig.accepted();
                    rig.commands.clear();
                }
                rig.at(96);
                rig.music.onTrackInfo(NEXT, rig.nanoTime());
                rig.state(TrackPlaybackState.PLAYING);
                rig.at(132);
                rig.music.onArtwork(null);
                rig.at(145);
                rig.state(TrackPlaybackState.PLAYING);
                rig.at(20_000);
                assertFalse(rig.music.knownPaused());
                assertEquals(0, screen.ended);
                assertEquals(1, rig.opens);
                rig.key(KeyEvent.KEYCODE_DPAD_CENTER);
                assertEquals(List.of(MusicCommand.PAUSE), rig.commands);
            }
        }
    }

    /**
     * A stream that comes back after the deadline: closed with nothing said, the next opened
     * 4 661 ms later. The music closed at three seconds and opened again a second after the
     * new stream; it now waits paused, and plays on the same screen or card.
     */
    @Test public void aStreamBackAfterTheDeadlinePlaysOnTheSameMusic() {
        for (boolean inCard : new boolean[] {false, true}) {
            try (Rig rig = new Rig()) {
                Shown shown = rig.playing(inCard);
                rig.music.onSoundClosed();
                rig.pausedAtTheDeadline(0, shown);
                rig.at(4_661);
                rig.music.onSoundOpened();
                assertFalse(rig.music.knownPaused());
                rig.at(20_000);
                assertEquals(0, shown.ended);
                assertEquals(1, rig.opens);
                assertEquals(inCard ? 1 : 0, rig.cards.size());
            }
        }
    }
}
