package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.List;
import org.junit.Test;

/** The names a relay gives its player, and how long each lasts. */
public class RelayNamesTest {
    /** The time, in milliseconds, as the test sets it. */
    private long now = 1_000;
    private final RelayNames<String> names = new RelayNames<>(() -> now);

    private static RelayNames.Maker<String> as(String address) {
        return number -> number + " " + address;
    }

    private String name(RelayNames<String>.Reading reading, String address) {
        return reading.name(address, as(address));
    }

    /** The number {@code reading} names {@code address} by. */
    private int number(RelayNames<String>.Reading reading, String address) {
        return Integer.parseInt(name(reading, address).split(" ")[0]);
    }

    /**
     * The video under the name 0, whose master names {@code count} playlists: their numbers
     * are 1 to {@code count}, as a player is given them, and a piece is named after them.
     */
    private void master(int count) {
        names.first("top", "0 top");
        RelayNames<String>.Reading master = names.reading(0);
        for (int i = 1; i <= count; i++) assertEquals(i, number(master, "list " + i));
        master.done();
    }

    @Test public void aNameLastsAsLongAsTheLastReadingOfAPlaylistNamesIt() {
        master(1);
        RelayNames<String>.Reading first = names.reading(1);
        assertEquals("2 a", name(first, "a"));
        assertEquals("3 b", name(first, "b"));
        assertEquals("2 a", name(first, "a"));
        first.done();

        // The playlist read again, as one of a stream without an end: its window moved.
        RelayNames<String>.Reading again = names.reading(1);
        assertEquals("3 b", name(again, "b"));
        assertEquals("4 c", name(again, "c"));
        // Before it is done, the names of the reading before it stand.
        assertEquals("2 a", names.get(2));
        again.done();
        // A player that failed to fetch the piece asks for it again, though the playlist
        // no longer names it: it stands for the time the network is waited for, and more.
        now += RelayNames.GRACE_MS - 1;
        assertEquals("2 a", names.get(2));
        now += 1;
        assertNull(names.get(2));
        assertEquals("3 b", names.get(3));
        assertEquals("4 c", names.get(4));
        assertEquals("1 list 1", names.get(1));
        assertEquals("0 top", names.get(0));
    }

    @Test public void aNameNamedAgainBeforeItGoesStands() {
        master(1);
        RelayNames<String>.Reading first = names.reading(1);
        name(first, "a");
        first.done();
        RelayNames<String>.Reading second = names.reading(1);
        name(second, "b");
        second.done();
        now += RelayNames.GRACE_MS / 2;
        RelayNames<String>.Reading third = names.reading(1);
        name(third, "a");
        third.done();
        now += RelayNames.GRACE_MS;
        assertEquals("2 a", names.get(2));
        assertNull(names.get(3));
    }

    @Test public void aStreamReadAgainAndAgainHoldsFewNames() {
        master(1);
        // A window of three pieces of 2 s that slides by one at each reading, every 2 s.
        int most = 0;
        for (int reading = 0; reading < 40_000; reading++) {
            RelayNames<String>.Reading window = names.reading(1);
            for (int piece = reading; piece < reading + 3; piece++) name(window, piece + ".ts");
            window.done();
            most = Math.max(most, names.size());
            now += 2_000;
        }
        // The video, its playlist, the window and what left it within the grace.
        assertEquals(2 + 3 + RelayNames.GRACE_MS / 2_000, most);
    }

    @Test public void twoReadingsThatEndInTheOtherOrderLeaveTheLaterOneStanding() {
        master(1);
        RelayNames<String>.Reading older = names.reading(1);
        RelayNames<String>.Reading newer = names.reading(1);
        assertEquals("2 a", name(older, "a"));
        assertEquals("3 b", name(older, "b"));
        assertEquals("3 b", name(newer, "b"));
        assertEquals("4 c", name(newer, "c"));
        newer.done();
        older.done();
        now += RelayNames.GRACE_MS;
        assertNull(names.get(2));
        assertEquals("3 b", names.get(3));
        assertEquals("4 c", names.get(4));
    }

    @Test public void aNameAnotherPlaylistStillNamesStands() {
        master(2);
        RelayNames<String>.Reading one = names.reading(1);
        name(one, "shared");
        one.done();
        RelayNames<String>.Reading two = names.reading(2);
        name(two, "shared");
        two.done();
        RelayNames<String>.Reading oneAgain = names.reading(1);
        name(oneAgain, "other");
        oneAgain.done();
        now += RelayNames.GRACE_MS;
        assertEquals("3 shared", names.get(3));
    }

    @Test public void whatAForgottenPlaylistNamedGoesInItsTurn() {
        // The master read again names its playlist under a new address each time, as a
        // sender may once the player is prepared again: 2061 pieces a playlist.
        names.first("top", "0 top");
        for (int round = 0; round < 5; round++) {
            RelayNames<String>.Reading master = names.reading(0);
            int playlist = number(master, "playlist of round " + round);
            master.done();
            RelayNames<String>.Reading media = names.reading(playlist);
            for (int piece = 0; piece < 2061; piece++) name(media, round + "/" + piece);
            media.done();
            // The playlist no longer named goes after the grace, then what it named.
            now += RelayNames.GRACE_MS;
            names.size();
            now += RelayNames.GRACE_MS;
            assertEquals("round " + round, 1 + 1 + 2061, names.size());
        }
    }

    @Test public void aPlaylistAnotherPlaylistStillNamesKeepsWhatItNamed() {
        names.first("top", "0 top");
        RelayNames<String>.Reading master = names.reading(0);
        int playlist = number(master, "playlist");
        int named = number(master, "other");
        master.done();
        // Another playlist names the same one, as a playlist of a playlist would.
        RelayNames<String>.Reading other = names.reading(named);
        assertEquals(playlist, number(other, "playlist"));
        other.done();
        RelayNames<String>.Reading media = names.reading(playlist);
        name(media, "piece");
        media.done();
        RelayNames<String>.Reading masterAgain = names.reading(0);
        name(masterAgain, "other");
        masterAgain.done();
        now += 2 * RelayNames.GRACE_MS;
        assertEquals(playlist + " playlist", names.get(playlist));
        assertEquals(4, names.size());
    }

    @Test public void manyPlaylistsOfManyPiecesKeepEveryName() {
        // The master lists 17 playlists. The player reads three with 2061 pieces each.
        RelayNames<String>.Reading master = names.reading(0);
        for (int i = 0; i < 17; i++) name(master, "playlist " + i);
        master.done();
        for (int playlist = 1; playlist <= 3; playlist++) {
            RelayNames<String>.Reading reading = names.reading(playlist);
            for (int piece = 0; piece < 2061; piece++) name(reading, playlist + "/" + piece);
            reading.done();
        }
        assertEquals(17 + 3 * 2061, names.size());
        assertEquals("1 playlist 0", names.get(1));
        assertEquals("18 1/0", names.get(18));
    }

    /** A reading of {@code playlist} that names {@code count} pieces; its first piece's number. */
    private int read(int playlist, int count) {
        RelayNames<String>.Reading reading = names.reading(playlist);
        int first = number(reading, playlist + "/0");
        for (int piece = 1; piece < count; piece++) name(reading, playlist + "/" + piece);
        reading.done();
        return first;
    }

    @Test public void playlistsOfTenHoursReadInTurnMakeRoomFromTheOneLeastAskedFor() {
        // Ten hours in pieces of 5 s: 7200 a playlist, and a master that names 17. The
        // player changes its quality once a minute, as it may while it settles.
        master(17);
        int[] firsts = new int[18];
        for (int playlist = 1; playlist <= 17; playlist++) {
            firsts[playlist] = read(playlist, 7200);
            names.asked(firsts[playlist]);
            assertTrue("playlist " + playlist, names.size() <= RelayNames.MAX_NAMES);
            now += RelayNames.IN_USE_MS;
        }
        for (int playlist = 16; playlist <= 17; playlist++) {
            for (int piece = 0; piece < 7200; piece++) {
                assertEquals(playlist + "/" + piece, (firsts[playlist] + piece) + " " + playlist
                        + "/" + piece, names.get(firsts[playlist] + piece));
            }
        }
        // The first playlist was let go: asked for one of its names, the relay reads it
        // again, and every piece has its name back.
        assertNull(names.get(firsts[1]));
        assertEquals(1, names.letGoBy(firsts[1] + 7199));
        assertEquals(firsts[1], read(1, 7200));
        assertEquals((firsts[1] + 7199) + " 1/7199", names.get(firsts[1] + 7199));
        assertEquals(-1, names.letGoBy(firsts[1]));
        assertTrue(names.size() <= RelayNames.MAX_NAMES);
    }

    @Test public void aPlaylistInUseIsLetGoOnlyAsALastResort() {
        master(3);
        int first = read(1, 10_000);
        now += 1_000;
        int second = read(2, 10_000);
        now += 1_000;
        // The pieces of the first are still asked for: the second is asked for the least lately.
        names.asked(first + 5);
        now += 1_000;
        RelayNames<String>.Reading third = names.reading(3);
        for (int piece = 0; piece < 15_000; piece++) name(third, "3/" + piece);
        third.done();
        assertEquals(List.of("playlist 2, 10000 names, asked for 2 s ago"), third.madeRoom());
        assertEquals(first + " 1/0", names.get(first));
        assertEquals((first + 9_999) + " 1/9999", names.get(first + 9_999));
        assertNull(names.get(second));
        assertEquals(2, names.letGoBy(second));
        assertTrue(names.size() <= RelayNames.MAX_NAMES);
        // Past the minute, the one asked for the least lately still goes first.
        now += RelayNames.IN_USE_MS;
        names.asked(first);
        RelayNames<String>.Reading again = names.reading(2);
        for (int piece = 0; piece < 10_000; piece++) name(again, "2/" + piece);
        again.done();
        assertEquals(List.of("playlist 3, 15000 names, not asked for 60 s"), again.madeRoom());
        assertEquals(second + " 2/0", names.get(second));
        assertEquals(first + " 1/0", names.get(first));
    }

    @Test public void playlistsOfTenHoursReadWithinAMinuteAreAllNamed() {
        // The player changes its quality every 12 s while it settles: five playlists of 7200.
        master(5);
        int[] firsts = new int[6];
        for (int playlist = 1; playlist <= 5; playlist++) {
            firsts[playlist] = read(playlist, 7200);
            names.asked(firsts[playlist]);
            assertTrue("playlist " + playlist, names.size() <= RelayNames.MAX_NAMES);
            now += 12_000;
        }
        for (int playlist = 2; playlist <= 5; playlist++) {
            assertEquals(firsts[playlist] + " " + playlist + "/0", names.get(firsts[playlist]));
        }
        assertNull(names.get(firsts[1]));
        assertEquals(1, names.letGoBy(firsts[1]));
    }

    @Test public void aReadingThatWouldGoPastTheBoundIsRefusedAndLeavesNothing() {
        master(2);
        RelayNames<String>.Reading kept = names.reading(1);
        String first = name(kept, "kept");
        kept.done();
        RelayNames<String>.Reading reading = names.reading(2);
        try {
            for (int i = 0; ; i++) name(reading, "piece " + i);
        } catch (RelayNames.FullException full) {
            assertEquals("it would name more than " + RelayNames.MAX_NAMES
                    + " resources at once", full.getMessage());
        }
        assertEquals(RelayNames.MAX_NAMES, names.size());
        // The other playlist made room, in use as it was, before the reading was refused.
        assertEquals(List.of("playlist 1, 1 names, asked for 0 s ago"), reading.madeRoom());
        reading.abandoned();
        assertEquals(3, names.size());
        assertNull(names.get(3));
        assertEquals(1, names.letGoBy(3));
        try {
            reading.done();
        } catch (RuntimeException again) {
            fail("a reading over is over");
        }
        assertEquals(3, names.size());
        // Read again, it gives its name back.
        RelayNames<String>.Reading back = names.reading(1);
        assertEquals(first, name(back, "kept"));
        back.done();
        assertEquals(first, names.get(3));
    }
}
