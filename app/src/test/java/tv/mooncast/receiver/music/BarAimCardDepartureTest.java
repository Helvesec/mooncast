package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackProgress;

/** A gesture already made on the card survives its delayed departure. */
public final class BarAimCardDepartureTest {
    @Test public void hidingTheCardDoesNotDiscardItsWaitingFinalOrder() {
        Host host = new Host();
        NowPlaying<String> music = new NowPlaying<>(host, () -> false);
        music.onSessionOpened("");
        music.onSoundOpened();
        music.onTrackInfo(new TrackInfo("\u25a1", "", ""), host.nanoTime());
        music.onProgress(new TrackProgress(30_000, 240_000, host.nanoTime()), host.nanoTime());
        music.onViewerWentElsewhere(false);
        assertTrue(host.laid);
        assertTrue(music.keepsPresentation());
        music.barAim().side(true, 0, host.now);
        host.advance(100);
        music.barAim().side(true, 0, host.now);
        host.advance(100);
        music.barAim().endGesture(); // Back down removes the card's mark.
        assertEquals(1, host.commands.size());
        host.advance(50);
        music.onViewerHidTheCard(); // Back up hides it before the minimum send gap.
        assertTrue(host.lifted);
        assertFalse(music.keepsPresentation());

        host.advance(450);

        assertEquals(2, host.commands.size());
        assertEquals(50_700, host.commands.get(1).positionMs());
        assertEquals(List.of(10_000L, 10_700L), host.sentAt);
    }

    private static final class Host implements MusicHost {
        private record Task(long due, long sequence, Runnable run) {}
        final PriorityQueue<Task> tasks = new PriorityQueue<>(
                Comparator.comparingLong(Task::due).thenComparingLong(Task::sequence));
        final List<MusicCommand> commands = new ArrayList<>();
        final List<Long> sentAt = new ArrayList<>();
        long now = 10_000;
        long sequence;
        boolean laid;
        boolean lifted;
        public long nanoTime() { return now * 1_000_000; }
        public void openMusicScreen() {}
        public void onViewerSilenced(boolean silenced) {}
        public NowPlaying.Screen layMusicCard() {
            laid = true;
            return new NowPlaying.Screen() {
                public void onTrackChanged() {}
                public void onMusicEnded() { lifted = true; }
            };
        }
        public void musicCommand(MusicCommand command, Consumer<MusicCommand.Result> completed) {
            commands.add(command);
            sentAt.add(now);
            completed.accept(MusicCommand.Result.ACKNOWLEDGED);
        }
        public void later(Runnable run, long delayMs) {
            tasks.add(new Task(now + delayMs, ++sequence, run));
        }
        void advance(long ms) {
            long until = now + ms;
            while (!tasks.isEmpty() && tasks.peek().due <= until) {
                Task next = tasks.remove();
                now = next.due;
                next.run.run();
            }
            now = until;
        }
    }
}
