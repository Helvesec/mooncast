package tv.mooncast.receiver.card;

import android.graphics.Bitmap;
import android.view.View;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.R;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.music.MusicHost;
import tv.mooncast.receiver.music.NowPlaying;
import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;

/** The real bubble refresh receives new words immediately and never flashes a waiting sign. */
public final class MusicCardArtworkArrivalTest {
    @Test public void theRealSenderGapsKeepEmptyGlassThenDisplayTheCorrectImage() throws Exception {
        for (long gap : new long[] {20, 560, 1_100, 2_500}) {
            Fixture f = new Fixture();
            f.sheet("Before");
            f.music.onArtwork(allocate(Bitmap.class));
            f.card.refresh();
            f.at(5_000);
            f.music.onArtwork(null);
            f.sheet("After");
            assertEquals("After", f.title());
            assertNull(f.card.artwork.bitmap);
            assertEquals(View.GONE, f.card.note.visibility);
            f.at(5_000 + gap);
            f.card.refresh();
            assertEquals(View.GONE, f.card.note.visibility);
            Bitmap image = allocate(Bitmap.class);
            f.music.onArtwork(image);
            f.card.refresh();
            assertSame(image, f.card.artwork.bitmap);
            assertEquals(View.VISIBLE, f.card.artwork.visibility);
            assertEquals(View.GONE, f.card.note.visibility);
        }
    }

    @Test public void theExistingNoteOrQuestionAppearsOnlyAtTheDeadline() throws Exception {
        for (boolean known : new boolean[] {true, false}) {
            Fixture f = new Fixture();
            if (known) f.sheet("Track");
            f.card.refresh();
            assertEquals(View.GONE, f.card.note.visibility);
            f.at(2_999);
            f.card.refresh();
            assertEquals(View.GONE, f.card.note.visibility);
            f.at(3_000);
            f.card.refresh();
            assertEquals(View.VISIBLE, f.card.note.visibility);
            assertEquals(known ? R.drawable.card_music : R.drawable.card_question,
                    f.card.note.resource);
        }
    }

    private record Task(long at, Runnable run) { }
    private static final class Fixture implements MusicHost {
        long now;
        final List<Task> tasks = new ArrayList<>();
        final NowPlaying<Bitmap> music = new NowPlaying<>(this, () -> false);
        final MusicCardRefreshTest.Rig card = new MusicCardRefreshTest.Rig(music);
        Fixture() throws Exception { music.onSessionOpened("Sender"); card.follow(); }
        void sheet(String title) throws Exception {
            music.onTrackInfo(new TrackInfo(title, "", ""), nanoTime());
            card.refresh();
        }
        String title() throws Exception {
            Field title = card.type.getDeclaredField("titleView");
            title.setAccessible(true);
            Object view = title.get(card.card);
            return view.getClass().getField("text").get(view).toString();
        }
        void at(long target) {
            while (true) {
                tasks.sort(Comparator.comparingLong(Task::at));
                if (tasks.isEmpty() || tasks.get(0).at > target) break;
                Task task = tasks.remove(0);
                now = task.at;
                task.run.run();
            }
            now = target;
        }
        @Override public long nanoTime() { return now * 1_000_000; }
        @Override public void later(Runnable task, long delay) {
            tasks.add(new Task(now + delay, task));
        }
        @Override public void openMusicScreen() { }
        @Override public void onViewerSilenced(boolean silenced) { }
    }
}
