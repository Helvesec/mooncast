package tv.mooncast.receiver.media;

import static org.junit.Assert.*;

import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.media.DirectMusicClipTest.Fixture;

public class ClipSessionNameTest {
    @Test public void theMediaSessionNamesTheDirectClipAndTheSessionTrackLikeTheirCards() {
        for (boolean music : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                f.music = music;
                f.media.nameClipHeardAloneBy(() -> new TrackInfo("Music track", "Artist", ""),
                        () -> "Test sender");
                NotingPlayer first = f.play();
                f.attach();
                f.prepare(first);
                first.reports.onTitle("Direct clip");
                f.leave(false);
                f.main.pass(250);
                assertTrue(f.latest.named);
                assertEquals(music ? "Music track" : "Direct clip", f.latest.title);
                assertEquals(music ? "Artist" : null, f.latest.artist);
                assertEquals("Test sender", f.latest.origin);
            }
        }
    }
}
