package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import android.graphics.Bitmap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.music.MusicHost;
import tv.mooncast.receiver.music.NowPlaying;

/** The first song-to-video transition, with its 702 ms image/none-to-JPEG gap. */
public final class MusicFirstVideoArtworkTest {
    @Test public void unchangedIdentityNeverShowsAPhotographBeforeItsVideoCover() throws Exception {
        for (boolean animate : new boolean[] {true, false}) {
            Replay r = new Replay(animate);
            r.at(0); // 08:48:24.332: a video sheet repeats the song's identity.
            r.music.onTrackInfo(new TrackInfo("Track", "Artist", ""), r.host.nanoTime());
            r.refresh();
            r.at(23); // 08:48:24.355: image/none.
            r.music.onArtwork(null);
            r.refresh();
            r.at(671); // 08:48:25.003: the same sender borrows the screen.
            r.music.onScreenLent();
            for (long sheet : new long[] {675, 699}) {
                r.at(sheet);
                r.music.onTrackInfo(new TrackInfo("Track", "Artist", ""), r.host.nanoTime());
                r.refresh();
            }
            r.at(725); // 08:48:25.057: the video's JPEG, 702 ms after image/none.
            Bitmap next = allocate(Bitmap.class);
            r.music.onArtwork(next);
            r.refresh();
            r.at(805); // The blur completes 80 ms later.
            r.rig.complete();
            r.at(2_148); // 08:48:26.480: the sound stream closes.
            r.music.onSoundClosed();
            r.at(3_484); // 08:48:27.816: the media window covers this screen.
            assertSame(next, r.music.artwork());
            assertEquals("no landscape decode is needed for this transition", 0,
                    r.rig.landscapeRequests());
            r.rig.visible(false);
        }
    }

    private static final class Replay {
        final MusicSceneRig rig = new MusicSceneRig();
        final Host host = new Host();
        final NowPlaying<Bitmap> music = new NowPlaying<>(host, () -> false);
        long nextTick;

        Replay(boolean animate) throws Exception {
            field(rig.screen, "music", music);
            rig.animations(animate);
            rig.landscapeDecoder(false); // Fast photo decode must not conceal the defect.
            host.now = -2_000;
            rig.time(host.now);
            music.onSessionOpened("Sender");
            music.onSoundOpened();
            music.onTrackInfo(new TrackInfo("Track", "Artist", "Album"), host.nanoTime());
            music.onArtwork(allocate(Bitmap.class));
            refresh();
            rig.complete();
            at(-800);
        }

        void refresh() throws Exception { rig.refresh(); }

        void at(long target) throws Exception {
            while (host.now < target) {
                host.now = Math.min(target, host.now + 16);
                rig.time(host.now);
                while (host.runOne()) { }
                if (host.now >= nextTick) {
                    nextTick = host.now + 500;
                    refresh();
                }
                rig.frame();
                assertEquals("landscape at " + host.now + " ms", 0, rig.landscape(), 0);
                assertEquals("credit at " + host.now + " ms", 0, rig.credit(), 0);
            }
        }
    }

    private static final class Host implements MusicHost {
        private record Task(long at, Runnable run) { }
        final List<Task> tasks = new ArrayList<>();
        long now;
        @Override public long nanoTime() { return now * 1_000_000L; }
        @Override public void openMusicScreen() { }
        @Override public void onViewerSilenced(boolean value) { }
        @Override public void later(Runnable run, long delay) {
            tasks.add(new Task(now + delay, run));
        }
        boolean runOne() {
            Task task = tasks.stream().filter(t -> t.at <= now)
                    .min(Comparator.comparingLong(Task::at)).orElse(null);
            if (task == null) return false;
            tasks.remove(task);
            task.run.run();
            return true;
        }
    }
}
