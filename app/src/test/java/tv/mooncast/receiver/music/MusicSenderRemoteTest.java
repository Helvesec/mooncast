package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;

/** Real music model: commands never invent a sender pause or a position. */
public final class MusicSenderRemoteTest {
    @Test public void playAndPauseAreExplicitAndWaitForTheSendersState() {
        Rig rig = new Rig();
        rig.open();
        rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(List.of(MusicCommand.PAUSE), rig.commands);
        rig.reply(MusicCommand.Result.ACCEPTED);
        assertFalse(rig.music.knownPaused());
        assertFalse(rig.music.silenced());
        rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(List.of(MusicCommand.PAUSE, MusicCommand.PAUSE), rig.commands);
        rig.reply(MusicCommand.Result.ACCEPTED);
        rig.music.onPlaybackState(TrackPlaybackState.PAUSED, 0);
        rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(MusicCommand.PLAY, rig.commands.get(2));
        rig.reply(MusicCommand.Result.ACCEPTED);
        assertTrue("only sender state resumes the music", rig.music.knownPaused());
        assertEquals(List.of(), rig.silences);
    }

    @Test public void oneRequestInFlightBoundsTrackChangesWithoutInventingPosition() {
        Rig rig = new Rig();
        rig.open();
        rig.music.onProgress(new TrackProgress(30_000, 180_000, 0), 0);
        rig.music.tick(400_000_000L, true);
        long position = rig.music.positionMs();
        assertTrue("the command uses a report bound to this track", rig.music.timesShown());
        assertTrue(position >= 30_000);
        rig.music.onViewerKey(KeyEvent.KEYCODE_MEDIA_NEXT);
        for (int i = 0; i < 30; i++) rig.music.onViewerKey(KeyEvent.KEYCODE_MEDIA_NEXT);
        assertEquals(List.of(MusicCommand.NEXT), rig.commands);
        assertEquals(30, rig.reasons.size());
        assertTrue(rig.reasons.stream().allMatch("BUSY:false"::equals));
        rig.reasons.clear();
        rig.reply(MusicCommand.Result.ACCEPTED);
        assertEquals(position, rig.music.positionMs());
        rig.music.onViewerKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        rig.reply(MusicCommand.Result.REJECTED);
        assertEquals(position, rig.music.positionMs());
        assertEquals(List.of(), rig.silences);
        assertEquals(List.of("REJECTED:false"), rig.reasons);
    }

    @Test public void padSidesNeverCommandOrPredictMusicTime() {
        Rig rig = new Rig();
        rig.open();
        rig.music.onProgress(new TrackProgress(30_000, 180_000, 0), 0);
        rig.music.tick(400_000_000L, true);
        long position = rig.music.positionMs();
        rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_LEFT);
        rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals(List.of(), rig.commands);
        assertEquals(position, rig.music.positionMs());
    }

    @Test public void playKeyFollowsSenderStateWhilePauseAndTrackKeysRemainExplicit() {
        Rig rig = new Rig();
        rig.open();
        int[] keys = {KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
                KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND};
        for (boolean paused : new boolean[] {false, true}) {
            rig.music.onPlaybackState(paused ? TrackPlaybackState.PAUSED
                    : TrackPlaybackState.PLAYING, 0);
            rig.commands.clear();
            for (int key : keys) {
                rig.music.onViewerKey(key);
                rig.reply(MusicCommand.Result.ACCEPTED);
                assertEquals(paused, rig.music.knownPaused());
            }
            assertEquals(List.of(paused ? MusicCommand.PLAY : MusicCommand.PAUSE,
                    MusicCommand.PAUSE, MusicCommand.NEXT, MusicCommand.NEXT,
                    MusicCommand.PREVIOUS, MusicCommand.PREVIOUS), rig.commands);
        }
    }

    @Test public void explicitPlayAndPauseFallbackDoNotInvertTheirMeaning() {
        Rig rig = new Rig();
        rig.open();
        for (MusicCommand command : new MusicCommand[] {MusicCommand.PAUSE, MusicCommand.PAUSE,
                MusicCommand.PLAY, MusicCommand.PLAY}) {
            rig.music.onViewerCommand(command);
            rig.reply(MusicCommand.Result.UNAVAILABLE);
        }
        assertEquals(List.of(true, false), rig.silences);
        assertEquals(List.of(MusicCommand.PAUSE, MusicCommand.PAUSE,
                MusicCommand.PLAY, MusicCommand.PLAY), rig.commands);
        rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        rig.reply(MusicCommand.Result.REJECTED);
        assertTrue(rig.music.silenced());
        rig.music.onViewerCommand(MusicCommand.PLAY);
        rig.reply(MusicCommand.Result.ACCEPTED);
        assertFalse("an acknowledged explicit play also clears local silence", rig.music.silenced());
    }

    @Test public void repeatedPhysicalPlayPressesFollowReportedPauseAndPlay() {
        Rig rig = new Rig();
        rig.open();
        for (boolean paused : new boolean[] {false, true, false, true}) {
            rig.music.onPlaybackState(paused ? TrackPlaybackState.PAUSED
                    : TrackPlaybackState.PLAYING, 0);
            rig.music.onViewerKey(KeyEvent.KEYCODE_MEDIA_PLAY);
            rig.reply(MusicCommand.Result.ACCEPTED);
        }
        assertEquals(List.of(MusicCommand.PAUSE, MusicCommand.PLAY,
                MusicCommand.PAUSE, MusicCommand.PLAY), rig.commands);
        assertTrue(rig.silences.isEmpty());
    }

    @Test public void physicalPlayWithoutDacpAlternatesLocalSilence() {
        Rig rig = new Rig();
        rig.open();
        for (int i = 0; i < 4; i++) {
            int before = rig.commands.size();
            rig.music.onViewerKey(KeyEvent.KEYCODE_MEDIA_PLAY);
            if (rig.commands.size() != before) rig.reply(MusicCommand.Result.UNAVAILABLE);
        }
        assertEquals(List.of(true, false, true, false), rig.silences);
        assertEquals(List.of(MusicCommand.PAUSE, MusicCommand.PAUSE), rig.commands);
    }

    @Test public void explicitSessionPlayNeverBecomesPause() {
        Rig rig = new Rig();
        rig.open();
        for (boolean paused : new boolean[] {false, true}) {
            rig.music.onPlaybackState(paused ? TrackPlaybackState.PAUSED
                    : TrackPlaybackState.PLAYING, 0);
            rig.music.onViewerCommand(MusicCommand.PLAY);
            rig.reply(MusicCommand.Result.ACCEPTED);
        }
        assertEquals(List.of(MusicCommand.PLAY, MusicCommand.PLAY), rig.commands);
    }

    @Test public void onlyUnavailableAndRejectedPlayPauseKeepTheLocalFallback() {
        for (MusicCommand.Result result : new MusicCommand.Result[] {
                MusicCommand.Result.UNAVAILABLE, MusicCommand.Result.REJECTED}) {
            Rig rig = new Rig();
            rig.open();
            rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
            rig.reply(result);
            assertTrue(result.name(), rig.music.silenced());
            assertFalse("local mute is never a sender pause", rig.music.knownPaused());
            assertEquals(List.of(result.name() + ":true"), rig.reasons);
        }
    }

    @Test public void fallbackLogReportsOnlyAnActualLocalSoundChange() {
        Rig rig = new Rig();
        rig.open();
        for (MusicCommand command : new MusicCommand[] {MusicCommand.PAUSE, MusicCommand.PAUSE,
                MusicCommand.PLAY, MusicCommand.PLAY}) {
            rig.music.onViewerCommand(command);
            rig.reply(MusicCommand.Result.REJECTED);
        }
        assertEquals(List.of(true, false), rig.silences);
        assertEquals(List.of("REJECTED:true", "REJECTED:false",
                "REJECTED:true", "REJECTED:false"), rig.reasons);
    }

    @Test public void timedOutMayHaveBeenObeyedAndClosedIsNotAViewerOrder() {
        for (MusicCommand.Result result : new MusicCommand.Result[] {
                MusicCommand.Result.TIMED_OUT, MusicCommand.Result.CLOSED}) {
            Rig rig = new Rig();
            rig.open();
            rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
            rig.reply(result);
            assertFalse(result.name(), rig.music.silenced());
            assertEquals(List.of(), rig.silences);
            assertEquals(result == MusicCommand.Result.TIMED_OUT
                    ? List.of("TIMED_OUT:false") : List.of(), rig.reasons);
            rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals("the next real press is not held", 2, rig.commands.size());
        }
    }

    @Test public void unavailablePressesAlternateWithTheLocalRestores() {
        Rig rig = new Rig();
        rig.open();
        // The sender remains PLAYING while five independent presses toggle local silence.
        for (int i = 0; i < 5; i++) {
            rig.music.tick(i * 1_000_000_000L, true);
            int before = rig.commands.size();
            rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
            if (rig.commands.size() != before) rig.reply(MusicCommand.Result.UNAVAILABLE);
            assertEquals(i % 2 == 0, rig.music.silenced());
        }
        assertEquals(List.of(true, false, true, false, true), rig.silences);
        assertEquals(List.of(MusicCommand.PAUSE, MusicCommand.PAUSE, MusicCommand.PAUSE),
                rig.commands);
    }

    @Test public void aMuteFallbackIsClearedLocallyEvenIfSenderControlHasBecomeAvailable() {
        Rig rig = new Rig();
        rig.open();
        rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        rig.reply(MusicCommand.Result.UNAVAILABLE);
        assertTrue(rig.music.silenced());
        rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        assertFalse(rig.music.silenced());
        assertEquals("the mute displayed on the TV is cleared before another remote order",
                1, rig.commands.size());
        rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(2, rig.commands.size());
        rig.reply(MusicCommand.Result.ACCEPTED);
        assertEquals(List.of(true, false), rig.silences);
    }

    @Test public void busyIsNotARejectedCommandAndNeverTogglesLocalSilence() {
        Rig rig = new Rig();
        rig.open();
        rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        rig.reply(MusicCommand.Result.BUSY);
        assertFalse(rig.music.silenced());
        assertEquals(List.of("BUSY:false"), rig.reasons);
        rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(2, rig.commands.size());
    }

    @Test public void sleepingDeviceCannotCommandTheSenderOrMuteOnALateFailure() {
        Rig rig = new Rig();
        rig.open();
        rig.awake = false;
        rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        for (int key : new int[] {KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
                KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND,
                KeyEvent.KEYCODE_DPAD_CENTER}) rig.music.onViewerKey(key);
        for (MusicCommand command : new MusicCommand[] {MusicCommand.PLAY, MusicCommand.PAUSE,
                MusicCommand.PLAY_PAUSE, MusicCommand.NEXT, MusicCommand.PREVIOUS,
                MusicCommand.position(40_000)}) rig.music.onViewerCommand(command);
        assertEquals(List.of(), rig.commands);
        rig.awake = true;
        rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        rig.awake = false;
        rig.reply(MusicCommand.Result.TIMED_OUT);
        assertEquals(List.of(), rig.silences);
    }

    @Test public void lateFailureCannotMuteAReplacementSessionOrAnAbsentPresentation() {
        Rig rig = new Rig();
        rig.open();
        rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        Consumer<MusicCommand.Result> old = rig.completion;
        rig.music.onSessionClosed();
        rig.open();
        rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        old.accept(MusicCommand.Result.REJECTED);
        assertFalse(rig.music.silenced());
        rig.reply(MusicCommand.Result.ACCEPTED);
        rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        rig.music.detach(rig.screen, true);
        rig.reply(MusicCommand.Result.REJECTED);
        assertFalse(rig.music.silenced());
    }

    @Test public void aNewStreamWithoutStateUsesDacpToggleWhileTrackKeysRemainExplicit() {
        Rig rig = new Rig();
        rig.open();
        rig.music.onSoundClosed();
        rig.music.onSoundOpened();
        rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        assertFalse(rig.music.silenced());
        assertEquals(List.of(MusicCommand.PLAY_PAUSE), rig.commands);
        rig.reply(MusicCommand.Result.ACCEPTED);
        rig.music.onViewerKey(KeyEvent.KEYCODE_MEDIA_NEXT);
        assertEquals(List.of(MusicCommand.PLAY_PAUSE, MusicCommand.NEXT), rig.commands);
        rig.reply(MusicCommand.Result.ACCEPTED);
        assertEquals(-1L, rig.music.positionMs());
    }

    @Test public void unknownStateOnlyFallsBackWhenDacpIsUnavailableOrRejected() {
        for (MusicCommand.Result result : new MusicCommand.Result[] {
                MusicCommand.Result.UNAVAILABLE, MusicCommand.Result.REJECTED,
                MusicCommand.Result.TIMED_OUT, MusicCommand.Result.CLOSED}) {
            Rig rig = new Rig();
            rig.open();
            rig.music.onSoundClosed();
            rig.music.onSoundOpened();
            rig.music.onViewerKey(KeyEvent.KEYCODE_MEDIA_PLAY);
            assertEquals(List.of(MusicCommand.PLAY_PAUSE), rig.commands);
            rig.reply(result);
            assertEquals(result == MusicCommand.Result.UNAVAILABLE
                    || result == MusicCommand.Result.REJECTED, rig.music.silenced());
        }
    }

    @Test public void assistantBurstAfterSleepStillNeverReachesMusicCommands() {
        Rig rig = new Rig();
        rig.open();
        CardOrders orders = new CardOrders();
        for (long time : new long[] {0, 500, 1000}) {
            if (orders.fromViewer(false, false, time)) {
                rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
            }
        }
        if (orders.fromViewer(true, false, 2000)) rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(List.of(), rig.commands);
        if (orders.fromViewer(true, true, 2001)) rig.music.onViewerKey(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals(List.of(MusicCommand.PAUSE), rig.commands);
    }

    private static final class Rig implements MusicHost {
        final List<MusicCommand> commands = new ArrayList<>();
        final List<Boolean> silences = new ArrayList<>();
        final List<String> reasons = new ArrayList<>();
        final List<Runnable> opening = new ArrayList<>();
        final NowPlaying.Screen screen = new NowPlaying.Screen() {
            @Override public void onTrackChanged() { }
            @Override public void onMusicEnded() { }
        };
        final NowPlaying<String> music = new NowPlaying<>(this, () -> false);
        Consumer<MusicCommand.Result> completion;
        boolean awake = true;
        void open() {
            music.onSessionOpened("Sender");
            music.onSoundOpened();
            for (Runnable task : new ArrayList<>(opening)) task.run();
            opening.clear();
            music.onTrackInfo(new TrackInfo("Track", "Artist", "Album"), 0);
            music.onPlaybackState(TrackPlaybackState.PLAYING, 0);
            assertTrue(music.attach(screen));
        }
        void reply(MusicCommand.Result result) { completion.accept(result); }
        @Override public void openMusicScreen() { }
        @Override public void later(Runnable task, long delayMs) {
            if (delayMs == NowPlaying.OPEN_DELAY_MS) opening.add(task);
        }
        @Override public boolean musicDeviceAwake() { return awake; }
        @Override public void musicCommand(MusicCommand command,
                Consumer<MusicCommand.Result> completed) {
            commands.add(command);
            completion = completed;
        }
        @Override public void onMusicCommandUnavailable(MusicCommand.Result reason, boolean mute) {
            reasons.add(reason.name() + ":" + mute);
        }
        @Override public void onViewerSilenced(boolean silenced) { silences.add(silenced); }
    }
}
