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

/** Real bubble callbacks, including their synthesized 200 ms repeats, reach the shared aim. */
public final class CardAccelerationTest {
    @Test public void exactBubbleHoldsOnShortAndLongTracksPlayingAndPaused() throws Exception {
        long[] lengths = {240_000, 4_560_000};
        long[] durations = {1_000, 2_000, 3_000, 5_000};
        long[][] pausedTargets = {{110_000, 210_000, 239_000, 239_000},
                {110_000, 210_000, 360_000, 960_000}};
        for (int length = 0; length < lengths.length; length++) {
            for (boolean paused : new boolean[] {false, true}) {
                for (int hold = 0; hold < durations.length; hold++) {
                    Rig rig = new Rig(lengths[length], paused);
                    rig.card.key(KeyEvent.KEYCODE_DPAD_RIGHT, true, 0, rig.now);
                    rig.advance(durations[hold]);
                    rig.card.key(KeyEvent.KEYCODE_DPAD_RIGHT, false, 0, rig.now);
                    long expected = Math.min(lengths[length] - 1_000,
                            pausedTargets[length][hold] + (paused ? 0 : durations[hold]));
                    assertEquals(length + "/" + paused + "/" + durations[hold], expected,
                            rig.music.barAim().shownPositionMs());
                    rig.advance(300);
                    long finalTarget = Math.min(lengths[length] - 1_000,
                            expected + (paused ? 0 : 300));
                    assertEquals(List.of(70_000L, finalTarget), rig.targets());
                    assertFalse(rig.journal.stream().anyMatch(line -> line.startsWith("Bar aim DOWN")
                            || line.startsWith("Bar aim UP") || line.contains("step direction=")));
                }
            }
        }
    }

    @Test public void eventTimeSurvivesTheBubbleBindingWhenDeliveryWasLate() throws Exception {
        Rig rig = new Rig(4_560_000, true);
        long first = rig.now - 1_900;
        rig.card.key(KeyEvent.KEYCODE_DPAD_RIGHT, true, 0, first);
        rig.advance(394);
        assertEquals(100_000, rig.music.barAim().shownPositionMs());
        rig.advance(800);
        assertEquals(250_000, rig.music.barAim().shownPositionMs());
    }

    private static final class Rig implements MusicHost {
        private record Task(long at, long sequence, Runnable run) {}
        final PriorityQueue<Task> tasks = new PriorityQueue<>(Comparator
                .comparingLong(Task::at).thenComparingLong(Task::sequence));
        final List<String> journal = new ArrayList<>();
        final List<MusicCommand> commands = new ArrayList<>();
        final NowPlaying<Bitmap> music = new NowPlaying<>(this, () -> false);
        final Object stream = new Object();
        final LaidCardRemote card;
        boolean playing = true;
        long now = 1_000_000;
        long sample;
        long sequence;

        Rig(long length, boolean paused) throws Exception {
            music.onSessionOpened("");
            music.onSoundOpened();
            music.onTrackInfo(new TrackInfo("\u25a1", "", ""), nanoTime());
            music.onPlaybackState(TrackPlaybackState.PLAYING, nanoTime());
            report(length);
            advance(NowPlaying.OPEN_DELAY_MS);
            assertTrue(music.attach(new NowPlaying.Screen() {
                @Override public void onTrackChanged() { }
                @Override public void onMusicEnded() { }
            }));
            report(length);
            if (paused) {
                music.onPlaybackState(TrackPlaybackState.PAUSED, nanoTime());
                playing = false;
            }
            assertEquals(60_000, music.positionMs());
            LaidCardRemote made;
            LaidCardRemote.Orders orders = SessionCards.cardOrders(null, music, null, () -> now);
            try {
                made = LaidCardRemote.class.getDeclaredConstructor(
                        tv.mooncast.receiver.music.CardRemote.Marks.class,
                        tv.mooncast.receiver.music.CardRemote.Later.class,
                        java.util.function.BooleanSupplier.class, LaidCardRemote.Orders.class,
                        ReceiverLog.class, long.class, java.util.function.LongSupplier.class)
                        .newInstance((tv.mooncast.receiver.music.CardRemote.Marks) at -> {},
                                (tv.mooncast.receiver.music.CardRemote.Later) this::later,
                                (java.util.function.BooleanSupplier) () -> false, orders,
                                ReceiverLog.NONE, 394, (java.util.function.LongSupplier) () -> now);
            } catch (NoSuchMethodException previousProduct) {
                made = new LaidCardRemote(at -> {}, this::later, () -> false,
                        orders, ReceiverLog.NONE, 394);
            }
            card = made;
            card.take();
            card.key(KeyEvent.KEYCODE_DPAD_DOWN, true, 0, now);
            card.key(KeyEvent.KEYCODE_DPAD_DOWN, false, 0, now);
        }

        void report(long length) {
            music.onProgress(new TrackProgress(60_000, length, nanoTime(), sample, 44_100),
                    nanoTime());
            music.tick(nanoTime(), playing);
        }

        void moveTo(long at) {
            if (playing) sample += (at - now) * 44_100 / 1000;
            now = at;
            music.tick(nanoTime(), playing);
        }

        void advance(long elapsed) {
            long end = now + elapsed;
            while (!tasks.isEmpty() && tasks.peek().at <= end) {
                Task task = tasks.remove();
                moveTo(task.at);
                task.run.run();
            }
            moveTo(end);
        }

        List<Long> targets() { return commands.stream().map(MusicCommand::positionMs).toList(); }
        @Override public long nanoTime() { return now * 1_000_000; }
        @Override public AudioPosition.Snapshot audioPosition() {
            return new AudioPosition.Snapshot(sample, 44_100, nanoTime(), stream);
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
        @Override public void openMusicScreen() { }
        @Override public void onViewerSilenced(boolean silenced) { fail("unexpected mute"); }
    }
}
