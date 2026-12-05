package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.playback.AudioPosition;
import tv.mooncast.receiver.playback.SeekOutputGain;

/** Actual music presentation, sender state and remote routing, with no Android device. */
public final class MusicSeekIntegrationTest {
    @Test public void nextPreviousAndAllOkFormsReleaseLocalGainThroughTheRealRemote() {
        for (int key : new int[] {KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE}) {
            Rig r = new Rig(); r.open(); r.hold();
            r.music.onViewerKey(key);
            assertEquals(1, r.ends());
            assertEquals(2, r.sent.size());
            if (key == KeyEvent.KEYCODE_MEDIA_NEXT) assertEquals(MusicCommand.NEXT, r.sent.get(1));
            else if (key == KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                assertEquals(MusicCommand.PREVIOUS, r.sent.get(1));
            else assertEquals(MusicCommand.PAUSE, r.sent.get(1));
        }
    }

    @Test public void homeSessionEndTrackChangeAndPicturesReleaseThroughRealLifecycle() {
        for (int cause = 0; cause < 4; cause++) {
            Rig r = new Rig(); r.open(); r.hold();
            switch (cause) {
                case 0 -> assertTrue(r.music.onScreenHidden(r.screen, false, true));
                case 1 -> r.music.onSessionClosed();
                case 2 -> r.music.onTrackInfo(new TrackInfo("\u25a0", "", ""), r.nanoTime());
                default -> r.music.onPictures();
            }
            assertEquals(1, r.ends());
            r.advance(5000);
            assertEquals(1, r.ends());
        }
    }

    @Test public void theRealTrackOnlyArmsTheConfirmationOfTheFinalOrder() {
        Rig r = new Rig(); r.open(); r.hold();
        r.report(r.sent.get(0).positionMs(), 1750);
        r.music.barAim().up(true, 1, r.now);
        r.advance(300);
        assertEquals(2, r.sent.size());
        assertFalse(r.hasAnchor());
        r.report(r.sent.get(0).positionMs(), 1750);
        assertFalse(r.hasAnchor());
        r.report(r.sent.get(1).positionMs(), 1750);
        assertTrue(r.hasAnchor());
    }

    @Test public void setupDoesNotReuseAConfirmationFromThePreviousStream() {
        Rig r = new Rig(); r.open();
        r.music.barAim().side(true, 0, r.now);
        r.advance(50); r.music.barAim().side(true, 1, r.now);
        r.report(r.sent.get(0).positionMs(), 1750);
        r.music.onSoundClosed();
        r.music.onSoundOpened();
        r.music.barAim().up(true, 1, r.now);
        r.advance(300);
        assertFalse(r.hasAnchor());
    }

    private static final class Rig implements MusicHost {
        private record Task(long due, long sequence, Runnable run) {}
        final SeekOutputGain gain = new SeekOutputGain();
        final PriorityQueue<Task> tasks = new PriorityQueue<>(
                Comparator.comparingLong(Task::due).thenComparingLong(Task::sequence));
        final List<MusicCommand> sent = new ArrayList<>();
        final List<String> log = new ArrayList<>();
        final NowPlaying<String> music = new NowPlaying<>(this, () -> false);
        final NowPlaying.Screen screen = new NowPlaying.Screen() {
            public void onTrackChanged() {}
            public void onMusicEnded() {}
        };
        final Object generation = new Object();
        long now = 1_000_000, sequence;
        void open() {
            music.onSessionOpened(""); music.onSoundOpened();
            music.onTrackInfo(new TrackInfo("\u25a1", "", ""), nanoTime());
            music.onPlaybackState(TrackPlaybackState.PLAYING, nanoTime());
            report(60_000, 0);
            advance(NowPlaying.OPEN_DELAY_MS);
            assertTrue(music.attach(screen));
            assertTrue(music.timesShown());
        }
        void hold() {
            music.barAim().side(true, 0, now);
            advance(400); music.barAim().side(true, 1, now);
            assertEquals(1, log.stream().filter(s -> s.contains("silence begin")).count());
        }
        void advance(long by) {
            long end = now + by;
            while (!tasks.isEmpty() && tasks.peek().due <= end) {
                Task t = tasks.remove(); now = t.due; t.run.run();
                music.tick(nanoTime(), true);
            }
            now = end; music.tick(nanoTime(), true);
        }
        void report(long position, long ahead) {
            music.onProgress(new TrackProgress(position, 240_000, nanoTime(),
                    audioPosition().samplePosition + ahead * 48, 48_000), nanoTime());
        }
        long ends() { return log.stream().filter(s -> s.contains("silence end")).count(); }
        boolean hasAnchor() {
            try {
                var field = SeekOutputGain.class.getDeclaredField("request"); field.setAccessible(true);
                Object request = ((java.util.concurrent.atomic.AtomicReference<?>) field.get(gain)).get();
                var anchor = request.getClass().getDeclaredMethod("anchor"); anchor.setAccessible(true);
                return (long) anchor.invoke(request) >= 0;
            } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
        }
        public AudioPosition.Snapshot audioPosition() {
            return new AudioPosition.Snapshot(now * 48, 48_000, nanoTime(), generation);
        }
        public SeekOutputGain seekOutputGain() { return gain; }
        public long nanoTime() { return now * 1_000_000; }
        public void later(Runnable task, long delay) { tasks.add(new Task(now + delay, sequence++, task)); }
        public void openMusicScreen() {}
        public void onViewerSilenced(boolean silenced) {}
        public void musicAimLog(String line) { log.add(line); }
        public void musicCommand(MusicCommand command, Consumer<MusicCommand.Result> complete) {
            sent.add(command);
            complete.accept(command.movesPosition() ? MusicCommand.Result.ACKNOWLEDGED
                    : MusicCommand.Result.ACCEPTED);
        }
    }
}
