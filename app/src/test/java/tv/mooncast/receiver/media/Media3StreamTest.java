package tv.mooncast.receiver.media;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.C;
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

/**
 * How a playlist of media3 is read for the rules of a stream that is loaded again: the
 * number of its first piece, where its pieces start and end in thousandths of a second,
 * and whether it says that it drops none. The playlist is one media3 would have made
 * of a stream; nothing of media3 plays here.
 */
public class Media3StreamTest {
    /** A playlist whose pieces are so long, in millionths of a second, one after the other. */
    private static HlsMediaPlaylist playlist(int kind, long first, long... lengthsUs) {
        List<HlsMediaPlaylist.Segment> pieces = new ArrayList<>();
        long startUs = 0;
        for (int i = 0; i < lengthsUs.length; i++) {
            pieces.add(new HlsMediaPlaylist.Segment("long-" + (first + i) + ".ts", null, "",
                    lengthsUs[i], 0, startUs, null, null, null, 0, C.LENGTH_UNSET, false,
                    Collections.emptyList()));
            startUs += lengthsUs[i];
        }
        return new HlsMediaPlaylist(kind, "http://192.0.2.1/live/live.m3u8",
                Collections.emptyList(), C.TIME_UNSET, false, 0, false, 0, first, 3, 4_000_000,
                C.TIME_UNSET, true, false, false, null, pieces, Collections.emptyList(),
                new HlsMediaPlaylist.ServerControl(C.TIME_UNSET, false, C.TIME_UNSET,
                        C.TIME_UNSET, false),
                Collections.emptyMap(), Collections.emptyList());
    }

    @Test public void aPlaylistIsReadByTheNumberOfItsFirstPieceAndWhereItsPiecesStart() {
        HlsMediaPlaylist read = playlist(HlsMediaPlaylist.PLAYLIST_TYPE_UNKNOWN, 100,
                4_000_000, 4_004_000, 3_996_000);
        StreamReload.Listed listed = Media3Stream.listed(read);
        assertEquals(100, listed.first);
        assertArrayEquals(new long[] {0, 4_000, 8_004, 12_000}, listed.startsMs);
        assertFalse("a stream that slides drops its pieces", listed.forGood);
        assertSame("the same for the same reading", read, listed.read);
    }

    @Test public void aPlaylistOfTheEventKindSaysThatItDropsNoPiece() {
        assertTrue(Media3Stream.listed(playlist(HlsMediaPlaylist.PLAYLIST_TYPE_EVENT, 0,
                4_000_000, 4_000_000)).forGood);
        assertFalse(Media3Stream.listed(playlist(HlsMediaPlaylist.PLAYLIST_TYPE_VOD, 0,
                4_000_000)).forGood);
    }

    /** What the rule makes of it: the piece a player stood at, found again by its number. */
    @Test public void thePieceAPlayerStoodAtIsFoundAgainInAPlaylistReadLater() {
        StreamReload.Listed had = Media3Stream.listed(playlist(
                HlsMediaPlaylist.PLAYLIST_TYPE_UNKNOWN, 100, 4_000_000, 4_000_000, 4_000_000));
        StreamReload.Listed now = Media3Stream.listed(playlist(
                HlsMediaPlaylist.PLAYLIST_TYPE_UNKNOWN, 101, 4_000_000, 4_000_000, 4_000_000));
        KeptPiece kept = KeptPiece.at(had.first, had.startsMs, 9_500, had.forGood);
        assertEquals(5_500, kept.in(now.first, now.startsMs));
    }

    @Test public void aPlaylistThatListsNoPieceIsOneNoPlayerStandsIn() {
        StreamReload.Listed empty = Media3Stream.listed(
                playlist(HlsMediaPlaylist.PLAYLIST_TYPE_UNKNOWN, 100));
        assertArrayEquals(new long[] {0}, empty.startsMs);
        assertEquals(null, KeptPiece.at(empty.first, empty.startsMs, 0, empty.forGood));
    }
}
