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
import tv.mooncast.receiver.media.HandRunThread;

/**
 * A play/pause pressed between an order the sender accepted and the state it then says, at
 * the pace measured with an iPhone: accepted about 10 ms after the order, said 45 to 680 ms
 * after it.
 */
public class OrderedStateReplayTest {
    private static final int OK = KeyEvent.KEYCODE_DPAD_CENTER;
    private static final MusicCommand PLAY = MusicCommand.PLAY;
    private static final MusicCommand PAUSE = MusicCommand.PAUSE;
    private static final MusicCommand PLAY_PAUSE = MusicCommand.PLAY_PAUSE;

    /** The second OK sent PLAY again: accepted, no effect, "playing" 24 ms after it. */
    @Test public void okAfterAnAcceptedPlayPausesThoughPausedIsStillSaid() {
        try (Rig rig = new Rig()) {
            rig.plays();
            rig.state(TrackPlaybackState.PAUSED);
            rig.ok();
            rig.at(10);
            rig.accepted();
            rig.at(520);
            assertTrue("nothing shown is predicted", rig.music.knownPaused());
            rig.ok();
            assertEquals(List.of(PLAY, PAUSE), rig.commands);
            assertTrue(rig.music.knownPaused());
            rig.at(530);
            rig.accepted();
            rig.at(544);
            rig.state(TrackPlaybackState.PLAYING);
            assertFalse(rig.music.knownPaused());
            rig.at(700);
            rig.ok();
            assertEquals("the late answer to the first order is not that to the second",
                    List.of(PLAY, PAUSE, PLAY), rig.commands);
        }
    }

    @Test public void okAfterAnAcceptedPausePlaysUntilTheSlowestAnswer() {
        for (long press : new long[] {91, 300, 679, 1_009}) {
            try (Rig rig = new Rig()) {
                rig.plays();
                rig.ok();
                rig.at(10);
                rig.accepted();
                rig.at(press);
                assertFalse(rig.music.knownPaused());
                rig.ok();
                assertEquals("" + press, List.of(PAUSE, PLAY), rig.commands);
            }
        }
    }

    /** Past the bounded time the sender's word rules again; a bounce repeats the order. */
    @Test public void neitherABounceNorALatePressInverts() {
        for (long press : new long[] {10, 89, 1_010, 5_000}) {
            try (Rig rig = new Rig()) {
                rig.plays();
                rig.ok();
                rig.at(10);
                rig.accepted();
                rig.at(press);
                rig.ok();
                assertEquals("" + press, List.of(PAUSE, PAUSE), rig.commands);
            }
        }
        assertEquals(1_000, OrderedState.STANDS_MS);
        assertEquals(80, OrderedState.BOUNCE_MS);
    }

    /** The state still said is then the one before both orders: read, it undid the second. */
    @Test public void aBounceOfTheSecondOrderRepeatsIt() {
        for (boolean paused : new boolean[] {true, false}) {
            for (long press : new long[] {530, 570, 609}) {
                try (Rig rig = new Rig()) {
                    MusicCommand first = paused ? PLAY : PAUSE;
                    MusicCommand second = paused ? PAUSE : PLAY;
                    rig.plays();
                    if (paused) rig.state(TrackPlaybackState.PAUSED);
                    rig.ok();
                    rig.at(10);
                    rig.accepted();
                    rig.at(520);
                    rig.ok();
                    rig.at(530);
                    rig.accepted();
                    rig.at(press);
                    rig.ok();
                    assertEquals("" + press, List.of(first, second, second), rig.commands);
                }
            }
        }
    }

    /** "paused" at 375 ms answers; "playing" 24 ms later is the burst of {@link HeldPause}. */
    @Test public void theBurstOfAnAcceptedPauseStaysHeldAndOkPlays() {
        for (long burst : new long[] {15, 24, 84}) {
            try (Rig rig = new Rig()) {
                rig.plays();
                rig.ok();
                rig.at(49);
                rig.accepted();
                rig.at(375);
                rig.state(TrackPlaybackState.PAUSED);
                rig.at(375 + burst);
                rig.state(TrackPlaybackState.PLAYING);
                assertTrue(rig.music.knownPaused());
                rig.at(700);
                rig.ok();
                assertEquals(List.of(PAUSE, PLAY), rig.commands);
            }
        }
    }

    /** PLAY pressed before the answer of PAUSE: its "paused" comes late, and is drawn as said. */
    @Test public void aLateAnswerToTheOrderBeforeLeavesTheNewestOneStanding() {
        try (Rig rig = new Rig()) {
            rig.plays();
            rig.ok();
            rig.at(10);
            rig.accepted();
            rig.at(200);
            rig.ok();
            rig.at(210);
            rig.accepted();
            rig.at(375);
            rig.state(TrackPlaybackState.PAUSED);
            assertTrue(rig.music.knownPaused());
            rig.at(500);
            rig.ok();
            assertEquals(List.of(PAUSE, PLAY, PAUSE), rig.commands);
        }
    }

    /** Once answered, a contrary state said by the phone itself rules at once. */
    @Test public void theSendersAnswerEndsItAndAContraryStateThenRules() {
        try (Rig rig = new Rig()) {
            rig.plays();
            rig.state(TrackPlaybackState.PAUSED);
            rig.ok();
            rig.at(10);
            rig.accepted();
            rig.at(60);
            rig.state(TrackPlaybackState.PLAYING);
            rig.at(400);
            rig.state(TrackPlaybackState.PAUSED);
            rig.at(500);
            rig.ok();
            assertEquals(List.of(PLAY, PLAY), rig.commands);
        }
        try (Rig rig = new Rig()) {
            rig.plays();
            rig.state(TrackPlaybackState.PAUSED);
            rig.ok();
            rig.at(10);
            rig.accepted();
            rig.at(1_100);
            rig.state(TrackPlaybackState.PAUSED);
            rig.ok();
            assertEquals(List.of(PLAY, PLAY), rig.commands);
        }
    }

    @Test public void anOrderNotAcceptedChangesNothing() {
        for (MusicCommand.Result result : new MusicCommand.Result[] {
                MusicCommand.Result.TIMED_OUT, MusicCommand.Result.BUSY}) {
            try (Rig rig = new Rig()) {
                rig.plays();
                rig.state(TrackPlaybackState.PAUSED);
                rig.ok();
                rig.at(10);
                rig.completion.accept(result);
                rig.at(300);
                rig.ok();
                assertEquals(result.name(), List.of(PLAY, PLAY), rig.commands);
                rig.at(310);
                rig.accepted();
                rig.at(500);
                rig.ok();
                rig.at(510);
                rig.completion.accept(result);
                rig.at(700);
                rig.ok();
                assertEquals("the accepted play still stands",
                        List.of(PLAY, PLAY, PAUSE, PAUSE), rig.commands);
            }
        }
    }

    /** With no state said, PLAY_PAUSE stays itself; over an accepted order it inverts it. */
    @Test public void anAcceptedToggleInvertsOnlyWhatStood() {
        try (Rig rig = new Rig()) {
            rig.opens();
            rig.ok();
            rig.at(10);
            rig.accepted();
            rig.at(300);
            rig.ok();
            rig.at(310);
            rig.accepted();
            assertEquals(List.of(PLAY_PAUSE, PLAY_PAUSE), rig.commands);
            rig.music.onViewerCommand(PAUSE);
            rig.accepted();
            rig.music.onViewerCommand(PLAY_PAUSE);
            rig.accepted();
            rig.at(500);
            rig.ok();
            assertEquals(PAUSE, rig.commands.get(4));
        }
    }

    @Test public void streamsAndSessionsStartWithoutIt() {
        try (Rig rig = new Rig()) {
            rig.plays();
            rig.ok();
            rig.at(10);
            rig.accepted();
            rig.music.onSoundOpened();
            rig.at(300);
            rig.ok();
            assertEquals("a new stream is unknown", List.of(PAUSE, PLAY_PAUSE), rig.commands);
            rig.at(310);
            rig.accepted();
            rig.music.onViewerCommand(PLAY);
            rig.accepted();
            rig.music.onSessionClosed();
            rig.commands.clear();
            rig.opens();
            rig.ok();
            assertEquals(List.of(PLAY_PAUSE), rig.commands);
        }
        try (Rig rig = new Rig()) {
            rig.plays();
            rig.music.onViewerCommand(PLAY);
            rig.accepted();
            rig.at(200);
            rig.music.onSoundClosed();
            rig.at(300);
            rig.ok();
            assertEquals("a stream that closes is shown paused", List.of(PLAY, PLAY),
                    rig.commands);
        }
    }

    /** MEDIA_PAUSE and the orders of the media session say what they mean, whatever stands. */
    @Test public void explicitOrdersStayThemselves() {
        try (Rig rig = new Rig()) {
            rig.plays();
            rig.ok();
            rig.at(10);
            rig.accepted();
            rig.at(300);
            rig.music.onViewerKey(KeyEvent.KEYCODE_MEDIA_PAUSE);
            rig.at(310);
            rig.accepted();
            rig.music.onViewerCommand(PAUSE);
            assertEquals(List.of(PAUSE, PAUSE, PAUSE), rig.commands);
            rig.at(320);
            rig.accepted();
            rig.at(500);
            rig.music.onViewerKey(KeyEvent.KEYCODE_MEDIA_PLAY);
            assertEquals("the play key toggles, as OK does", PLAY, rig.commands.get(3));
        }
    }

    private static final class Rig implements MusicHost, AutoCloseable {
        final HandRunThread main = new HandRunThread();
        final NowPlaying<String> music = new NowPlaying<>(this, () -> false);
        final List<MusicCommand> commands = new ArrayList<>();
        Consumer<MusicCommand.Result> completion;
        long start;

        void opens() {
            music.onSessionOpened("Sender");
            music.onSoundOpened();
            music.onTrackInfo(new TrackInfo("Track", "Artist", "Album"), nanoTime());
            main.pass(NowPlaying.OPEN_DELAY_MS);
            assertTrue(music.attach(new NowPlaying.Screen() {
                @Override public void onTrackChanged() { }
                @Override public void onMusicEnded() { }
            }));
            start = main.nowMs();
        }
        void plays() {
            opens();
            state(TrackPlaybackState.PLAYING);
        }
        void at(long ms) { main.pass(start + ms - main.nowMs()); }
        void ok() { music.onViewerKey(OK); }
        void accepted() { completion.accept(MusicCommand.Result.ACCEPTED); }
        void state(TrackPlaybackState state) { music.onPlaybackState(state, nanoTime()); }
        @Override public void openMusicScreen() { }
        @Override public long nanoTime() { return main.nowMs() * 1_000_000L; }
        @Override public void later(Runnable task, long delayMs) { main.postDelayed(task, delayMs); }
        @Override public void onViewerSilenced(boolean silenced) { }
        @Override public void musicCommand(MusicCommand command,
                Consumer<MusicCommand.Result> completed) {
            commands.add(command);
            completion = completed;
        }
        @Override public void close() { music.onSessionClosed(); }
    }
}
