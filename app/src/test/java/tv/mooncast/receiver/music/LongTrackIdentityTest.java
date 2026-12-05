package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Method;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.playback.AudioPosition;

public final class LongTrackIdentityTest implements MusicHost {
    private AudioPosition.Snapshot heard;

    @Override public AudioPosition.Snapshot audioPosition() { return heard; }
    @Override public void openMusicScreen() {}
    @Override public void later(Runnable task, long delayMs) {}
    @Override public void onViewerSilenced(boolean silenced) {}

    @Test public void aValidLongPositionRestoresTheLatestTrackAndCoverAfterAMismatch()
            throws Exception {
        for (int rate : new int[] {44_100, 48_000}) {
            for (long start : new long[] {0, 0xfffff000L}) {
                heard = null;
                NowPlaying<String> music = new NowPlaying<>(this, () -> false);
                music.onSessionOpened("Sender");
                music.onSoundOpened();
                music.onTrackInfo(new TrackInfo("Old track", "Old artist", "Old album"));
                music.onArtwork("Old cover");
                music.onProgress(parse(0, 66L * rate, 60L * rate, rate), 0);
                assertEquals("", music.track().title);
                assertNull(music.artwork());

                music.onTrackInfo(new TrackInfo("Long track", "Artist", "Album"));
                music.onArtwork("Cover");
                assertEquals("", music.track().title);
                assertNull(music.artwork());
                long current = (start + 14L * 3600 * rate) & 0xffffffffL;
                long end = (start + 15L * 3600 * rate) & 0xffffffffL;
                heard = new AudioPosition.Snapshot(current, rate, 0, new Object());
                music.onProgress(parse(start, current, end, rate), 0);

                assertEquals("Long track", music.track().title);
                assertEquals("Artist", music.track().artist);
                assertEquals("Album", music.track().album);
                assertEquals("Cover", music.artwork());
                assertEquals(14L * 3600 * 1000, music.positionMs());
                assertEquals(15L * 3600 * 1000, music.durationMs());
                MusicFace face = MusicFace.of(music.track(), music.senderName(), true,
                        false, false, music.positionMs(), music.durationMs());
                assertFalse(face.unknown);
                assertTrue(face.progress);
            }
        }
    }

    private static TrackProgress parse(long start, long current, long end, int rate)
            throws Exception {
        Method parse = TrackProgress.class.getDeclaredMethod("fromStreamPositions",
                long.class, long.class, long.class, int.class, long.class, long.class);
        parse.setAccessible(true);
        return (TrackProgress) parse.invoke(null, start, current, end, rate, 0L, current);
    }
}
