package tv.mooncast.receiver;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.music.MusicHost;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.playback.AudioPosition;

/** Accessibility keys reach the shared aim without becoming journal entries. */
public final class CardAimPrivacyTest {
    @Test public void aCardPressSynthesizedRepeatAndReleaseLogOrdersWithoutKeys() {
        Rig rig = new Rig();
        rig.open();
        LaidCardRemote.Orders orders = SessionCards.cardOrders(null, rig.music, null,
                () -> rig.now);
        LaidCardRemote card = new LaidCardRemote(at -> {}, rig::later, () -> false,
                orders, new ReceiverLog() {
                    @Override public void info(String line) { rig.journal.add(line); }
                    @Override public void warn(String line, Throwable cause) {
                        rig.journal.add(line);
                    }
                }, 400);
        card.take();
        assertTrue(card.key(KeyEvent.KEYCODE_DPAD_DOWN, true, 0, rig.now));
        assertTrue(card.key(KeyEvent.KEYCODE_DPAD_DOWN, false, 0, rig.now));
        long from = rig.music.positionMs();
        assertTrue(card.key(KeyEvent.KEYCODE_DPAD_RIGHT, true, 0, rig.now));
        assertEquals(from + 10_000, rig.music.barAim().shownPositionMs());
        rig.advance(400); // CardRemote manufactures the first repeat, without another key.
        assertEquals(from + 20_400, rig.music.barAim().shownPositionMs());
        assertTrue(card.key(KeyEvent.KEYCODE_DPAD_RIGHT, false, 0, rig.now));
        rig.advance(400);
        assertEquals("the release still sends the accumulated final target", 2,
                rig.commands.size());
        assertTrue(rig.journal.stream().anyMatch(line -> line.startsWith("Bar aim order=")));
        assertFalse(rig.journal.stream().anyMatch(line -> line.startsWith("Bar aim DOWN")
                || line.startsWith("Bar aim UP") || line.contains("step direction=")));
    }

    private static final class Rig implements MusicHost {
        private record Task(long at, long sequence, Runnable run) {}
        private final PriorityQueue<Task> tasks = new PriorityQueue<>(Comparator
                .comparingLong(Task::at).thenComparingLong(Task::sequence));
        final List<String> journal = new ArrayList<>();
        final List<MusicCommand> commands = new ArrayList<>();
        final NowPlaying<Bitmap> music = new NowPlaying<>(this, () -> false);
        private final Object stream = new Object();
        long now = 1_000_000;
        long sequence;

        void open() {
            music.onSessionOpened("");
            music.onSoundOpened();
            music.onTrackInfo(new TrackInfo("\u25a1", "", ""), nanoTime());
            music.onPlaybackState(TrackPlaybackState.PLAYING, nanoTime());
            music.onProgress(new TrackProgress(30_000, 240_000, nanoTime(),
                    audioPosition().samplePosition, 44_100), nanoTime());
            advance(NowPlaying.OPEN_DELAY_MS);
            assertTrue(music.attach(new NowPlaying.Screen() {
                @Override public void onTrackChanged() {}
                @Override public void onMusicEnded() {}
            }));
            assertTrue(music.timesShown());
        }

        void advance(long elapsed) {
            long end = now + elapsed;
            while (!tasks.isEmpty() && tasks.peek().at <= end) {
                Task task = tasks.remove();
                now = task.at;
                music.tick(nanoTime(), true);
                task.run.run();
            }
            now = end;
            music.tick(nanoTime(), true);
        }

        @Override public long nanoTime() { return now * 1_000_000; }
        @Override public AudioPosition.Snapshot audioPosition() {
            return new AudioPosition.Snapshot(now * 44_100 / 1000, 44_100,
                    nanoTime(), stream);
        }
        @Override public void later(Runnable run, long delay) {
            tasks.add(new Task(now + delay, sequence++, run));
        }
        @Override public void musicCommand(MusicCommand command,
                Consumer<MusicCommand.Result> completed) {
            commands.add(command);
            later(() -> completed.accept(MusicCommand.Result.ACKNOWLEDGED), 10);
        }
        @Override public void musicAimLog(String line) { journal.add(line); }
        @Override public void openMusicScreen() {}
        @Override public void onViewerSilenced(boolean silenced) { fail("unexpected mute"); }
    }
}
