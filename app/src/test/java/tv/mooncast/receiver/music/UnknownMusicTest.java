package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackProgress;

public final class UnknownMusicTest implements MusicHost {
    private final List<Runnable> later = new ArrayList<>();
    private final NowPlaying<String> music = new NowPlaying<>(this, () -> false);
    private final Shown screen = new Shown();

    private static final class Shown implements NowPlaying.Screen {
        int changes;
        @Override public void onTrackChanged() { changes++; }
        @Override public void onMusicEnded() {}
        @Override public void onOtherCard(boolean up) {}
        @Override public boolean uncovered() { return true; }
    }

    @Override public void openMusicScreen() {}
    @Override public NowPlaying.Screen layMusicCard() { return new Shown(); }
    @Override public void later(Runnable task, long delayMs) { later.add(task); }
    @Override public void onViewerSilenced(boolean silenced) {}

    private void playing() {
        music.onSessionOpened("Phone");
        music.onSoundOpened();
        for (Runnable task : List.copyOf(later)) task.run();
        later.clear();
        assertTrue(music.attach(screen));
        music.onTrackInfo(new TrackInfo("Title", "Artist", "Album"));
        music.onArtwork("Cover");
        progress(TrackProgress.Range.IN_TRACK, 1000, 60000);
    }

    private void progress(TrackProgress.Range range, long position, long duration) {
        music.onProgress(new TrackProgress(position, duration, 0, -1, 1000, range), 0);
    }

    private MusicFace face() {
        return MusicFace.of(music.track(), music.senderName(), true, false, false,
                music.positionMs(), music.durationMs());
    }

    private void assertUnknown() {
        assertEquals("", music.track().title);
        assertEquals("", music.track().artist);
        assertEquals("", music.track().album);
        assertNull(music.artwork());
        MusicFace face = face();
        assertTrue(face.unknown);
        assertEquals(MusicFace.State.STREAMING, face.state);
        assertFalse(face.progress);
    }

    @Test public void progressFromAnotherTrackHidesTheWholeDescriptionAndRefreshesTheCard() {
        playing();
        assertFalse(face().unknown);
        int before = screen.changes;

        progress(TrackProgress.Range.MISMATCH, 66000, 0);

        assertUnknown();
        assertEquals("Phone", face().sender);
        assertEquals(before + 1, screen.changes);
    }

    @Test public void anotherDescriptionAndSoundReopeningDoNotClearTheDoubt() {
        playing();
        progress(TrackProgress.Range.MISMATCH, 66000, 0);

        music.onTrackInfo(new TrackInfo("Next", "Next artist", "Next album"));
        music.onArtwork("Next cover");
        music.onSoundClosed();
        music.onSoundOpened();
        for (Runnable task : List.copyOf(later)) task.run();
        later.clear();

        assertUnknown();
    }

    @Test public void onlyAnInBoundsPositionRevealsTheLatestDescriptionAndCover() {
        playing();
        progress(TrackProgress.Range.MISMATCH, 66000, 0);
        music.onTrackInfo(new TrackInfo("Next", "Next artist", "Next album"));
        music.onArtwork("Next cover");
        int before = screen.changes;

        progress(TrackProgress.Range.UNKNOWN, 1000, 0);
        assertUnknown();
        progress(TrackProgress.Range.UNKNOWN, 60000, 60000);
        assertUnknown();
        assertEquals(before, screen.changes);
        progress(TrackProgress.Range.IN_TRACK, 10000, 60000);

        assertEquals("Next", music.track().title);
        assertEquals("Next artist", music.track().artist);
        assertEquals("Next album", music.track().album);
        assertEquals("Next cover", music.artwork());
        assertFalse(face().unknown);
        assertTrue(face().progress);
        assertEquals(before + 1, screen.changes);
    }

    @Test public void aSessionEndingForgetsTheDoubtAsWellAsTheOldDescription() {
        playing();
        progress(TrackProgress.Range.MISMATCH, 66000, 0);

        music.onSessionClosed();
        assertEquals("", music.track().title);
        assertNull(music.artwork());
        music.onSessionOpened("Another phone");
        music.onSoundOpened();
        music.onTrackInfo(new TrackInfo("New", "", ""));
        music.onArtwork("New cover");

        assertEquals("New", music.track().title);
        assertEquals("New cover", music.artwork());
        assertFalse(face().unknown);
        assertFalse(face().progress);
    }

    @Test public void anEmptyIdentityIsUnknownEvenWithAnOldCoverAlbumAndPosition() {
        playing();

        music.onTrackInfo(new TrackInfo("", "", "Old album"));

        assertEquals("Cover", music.artwork());
        MusicFace face = face();
        assertTrue(face.unknown);
        assertEquals("", face.title);
        assertEquals("", face.artist);
        assertEquals("", face.album);
        assertEquals(MusicFace.State.STREAMING, face.state);
        assertFalse(face.progress);
    }

    @Test public void aNamedTrackWithoutACoverRemainsKnown() {
        music.onSessionOpened("Phone");
        for (TrackInfo identity : new TrackInfo[] {
                new TrackInfo("Title", "", "Album"), new TrackInfo("", "Artist", "Album")}) {
            music.onTrackInfo(identity);
            progress(TrackProgress.Range.IN_TRACK, 1000, 60000);

            assertNull(music.artwork());
            assertFalse(face().unknown);
            assertEquals(MusicFace.State.NONE, face().state);
            assertTrue(face().progress);
        }
    }

    @Test public void anUnknownLengthAloneDoesNotHideANamedTrackOrItsCover() {
        playing();

        progress(TrackProgress.Range.UNKNOWN, 1000, 0);

        assertEquals("Title", music.track().title);
        assertEquals("Artist", music.track().artist);
        assertEquals("Album", music.track().album);
        assertEquals("Cover", music.artwork());
        assertFalse(face().unknown);
        // Its RTP anchor has not played: both times remain those of the applied report.
        assertTrue(face().progress);
        assertTrue(music.timesShown());
    }
}
