package tv.mooncast.receiver.media;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * The names a relay gives its player for the resources of one video, each a number, and
 * what each stands for. A name lasts as long as the last reading of a playlist names it,
 * and {@link #GRACE_MS} after that: a playlist read again, as one of a stream without an
 * end is, names new pieces and stops naming old ones, and only those that no playlist has
 * named for that long are forgotten. The first name, 0, is the address the player was
 * given, and lasts as long as the video.
 *
 * <p>A video on demand names all its pieces at once, in each playlist the player reads.
 * A master may name 17 playlists, with three read and more than 2000 pieces in each.
 * Names forgotten by their age, past 4096 of them,
 * were the ones of the sound the player then asked for, and it was answered that they were
 * not there. Here nothing that a playlist names is forgotten while there is room, up to
 * {@link #MAX_NAMES}. A reading that would go past it first makes room: the names no
 * playlist names go, then those of the playlist its player has not asked anything of for
 * the longest ({@link #letGoBy}), which come back under the same names when the player
 * asks for one of them and the relay reads that playlist again.
 *
 * <p>It is given the time, so that the rule is tested without waiting.
 *
 * @param <N> what a name stands for
 */
final class RelayNames<N> {
    /**
     * How many names may stand at once: few enough for what is kept of each, its address,
     * to stay small beside the video. A video of 2 h 52 in 2061 pieces, as measured on
     * 17 November 2026, names three times that many in the three playlists its player read;
     * one of ten hours names 7200 a playlist, and the bound holds four of those and a half.
     * Past it, the names of the playlist the player asked for the least lately make room.
     */
    static final int MAX_NAMES = 32_768;
    /**
     * How long a playlist one of whose names was asked for is said to be in use: a player
     * reads one playlist of its video, one of its sound, and changes its quality from one to
     * another within this time while it settles. Room is made from the playlist asked for the
     * least lately, which is one in use only when all are: its names come back when the
     * relay reads it again, and the log says that it was in use.
     */
    static final long IN_USE_MS = 60_000;
    /**
     * How long a name stands once no playlist names it. A player that loaded a piece of a
     * stream without an end and failed to fetch it asks for it again, the same piece, though
     * the playlist has moved on in the meantime; and a video whose network is lost is waited
     * for {@link NetworkWait#LASTS_MS}, its player asking again every few seconds. With
     * the server of the pieces away for 9 s, a piece
     * the playlist had stopped naming was asked again three times, and answered that it was
     * not there, the video ended. The wait for the network and half a minute more.
     */
    static final long GRACE_MS = NetworkWait.LASTS_MS + 30_000;

    /** Makes what a new name stands for. */
    interface Maker<N> {
        N make(int number);
    }

    /** A reading would name more than {@link #MAX_NAMES} resources: none of it is kept. */
    static final class FullException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        FullException(String why) {
            super(why);
        }
    }

    private static final class Held<N> {
        final N value;
        final String address;
        /** How many readings of a playlist that last name it, or name it now. */
        int readings;
        /** It was in a playlist given to the player: the player may ask for it. */
        boolean given;
        /** The playlist whose reading named it last. */
        int namedBy;
        /** When it goes, once no reading names it. */
        long goesAtMs;

        Held(N value, String address) {
            this.value = value;
            this.address = address;
        }
    }

    /** What the reading of a playlist that stands named, and in which order it began. */
    private static final class Last {
        final long order;
        final Set<Integer> named;
        /** When the player last asked for one of these names, or was given them. */
        long askedAtMs;

        Last(long order, Set<Integer> named, long askedAtMs) {
            this.order = order;
            this.named = named;
            this.askedAtMs = askedAtMs;
        }
    }

    /**
     * What a playlist named when its names were let go to make room: each name in the order
     * the playlist gave them, with the hash of its address. Read again, the playlist gives
     * a resource at the same place, at the same address, its name back.
     */
    private static final class LetGo {
        final int[] numbers;
        final int[] hashes;

        LetGo(int[] numbers, int[] hashes) {
            this.numbers = numbers;
            this.hashes = hashes;
        }
    }

    private final LongSupplier clockMs;
    private final Map<Integer, Held<N>> byNumber = new HashMap<>();
    private final Map<String, Integer> byAddress = new HashMap<>();
    /** For each playlist, by its number, what its last reading named. */
    private final Map<Integer, Last> lastNamed = new HashMap<>();
    /** The names no reading names, with when each goes, in that order. */
    private final ArrayDeque<long[]> going = new ArrayDeque<>();
    /** For each playlist whose names were let go to make room, by its number, what they were. */
    private final Map<Integer, LetGo> letGo = new HashMap<>();
    private int next = 1;
    private long begun;

    /** {@code clockMs} counts milliseconds, and never goes back. */
    RelayNames(LongSupplier clockMs) {
        this.clockMs = clockMs;
    }

    /** Gives the name 0 to {@code value}, the address the player is given first. */
    synchronized void first(String address, N value) {
        Held<N> held = new Held<>(value, address);
        byNumber.put(0, held);
        byAddress.put(address, 0);
    }

    /** What the name {@code number} stands for, or null when it stands for nothing. */
    synchronized N get(int number) {
        goNow();
        Held<N> held = byNumber.get(number);
        return held == null ? null : held.value;
    }

    /** How many names stand: for the tests. */
    synchronized int size() {
        goNow();
        return byNumber.size();
    }

    /** Starts a reading of the playlist named {@code playlist}. */
    synchronized Reading reading(int playlist) {
        return new Reading(playlist, ++begun);
    }

    /**
     * The player asked for the name {@code number}: the playlist that named it, and the
     * playlist it is, are in use ({@link #IN_USE_MS}).
     */
    synchronized void asked(int number) {
        long now = clockMs.getAsLong();
        Held<N> held = byNumber.get(number);
        if (held == null) return;
        Last by = lastNamed.get(held.namedBy);
        if (by != null) by.askedAtMs = now;
        Last own = lastNamed.get(number);
        if (own != null) own.askedAtMs = now;
    }

    /**
     * The playlist that named {@code number} before its names were let go to make room, or
     * -1 when no such playlist did: read again, it gives the name back.
     */
    synchronized int letGoBy(int number) {
        for (Map.Entry<Integer, LetGo> playlist : letGo.entrySet()) {
            for (int was : playlist.getValue().numbers) {
                if (was == number) return playlist.getKey();
            }
        }
        return -1;
    }

    /**
     * One reading of a playlist: the names it gives last from the first, and once it is
     * {@link #done} they stand in place of those the reading before it gave.
     */
    final class Reading {
        private final int playlist;
        private final long order;
        private final Set<Integer> named = new LinkedHashSet<>();
        /** What was let go to make room for this reading, in words for the log. */
        private final List<String> madeRoom = new ArrayList<>();
        private boolean over;

        private Reading(int playlist, long order) {
            this.playlist = playlist;
            this.order = order;
        }

        /**
         * What the resource at {@code address} is named by, made by {@code maker} when it
         * has no name yet.
         *
         * @throws FullException when it would be a name past {@link #MAX_NAMES}
         */
        N name(String address, Maker<N> maker) {
            synchronized (RelayNames.this) {
                Integer number = byAddress.get(address);
                if (number == null) {
                    if (byNumber.size() >= MAX_NAMES) makeRoom(playlist, madeRoom);
                    if (byNumber.size() >= MAX_NAMES) {
                        throw new FullException("it would name more than " + MAX_NAMES
                                + " resources at once");
                    }
                    number = nameBack(letGo.get(playlist), named.size(), address);
                    byNumber.put(number, new Held<>(maker.make(number), address));
                    byAddress.put(address, number);
                }
                Held<N> held = byNumber.get(number);
                held.namedBy = playlist;
                if (named.add(number)) held.readings++;
                return held.value;
            }
        }

        /** What was let go to make room for this reading, in words for the log. */
        List<String> madeRoom() {
            synchronized (RelayNames.this) {
                return new ArrayList<>(madeRoom);
            }
        }

        /**
         * The reading is whole and given to the player: what it names stands, and what only
         * the reading before it named goes after {@link #GRACE_MS}. A reading that ends after
         * a later one of the same playlist stands in place of nothing: the later one does.
         */
        void done() {
            synchronized (RelayNames.this) {
                if (over) return;
                over = true;
                for (int number : named) byNumber.get(number).given = true;
                Last before = lastNamed.get(playlist);
                if (before != null && before.order > order) {
                    let(named);
                } else {
                    lastNamed.put(playlist, new Last(order, named, clockMs.getAsLong()));
                    letGo.remove(playlist);
                    if (before != null) let(before.named);
                }
                goNow();
            }
        }

        /** The reading is given up: what only it named, and was never given, goes now. */
        void abandoned() {
            synchronized (RelayNames.this) {
                if (over) return;
                over = true;
                let(named);
            }
        }
    }

    /**
     * {@code numbers} are named by one reading fewer. Those no reading names any more go,
     * after {@link #GRACE_MS} when the player was given them, and now when it was not: a
     * name never given was never asked for, so it has no reading of its own, and forgetting
     * it goes no further.
     */
    private void let(Set<Integer> numbers) {
        long now = clockMs.getAsLong();
        for (int number : numbers) {
            Held<N> held = byNumber.get(number);
            if (held == null || --held.readings > 0 || number == 0) continue;
            if (held.given) {
                held.goesAtMs = now + GRACE_MS;
                going.add(new long[] {number, held.goesAtMs});
            } else {
                forget(number);
            }
        }
    }

    /** Forgets the names whose time has come, and that no reading named since. */
    private void goNow() {
        long now = clockMs.getAsLong();
        while (!going.isEmpty() && going.peek()[1] <= now) {
            long[] goes = going.poll();
            int number = (int) goes[0];
            Held<N> held = byNumber.get(number);
            // Named again since, or let go again later: another entry stands for it.
            if (held != null && held.readings == 0 && held.goesAtMs == goes[1]) forget(number);
        }
    }

    /**
     * The number of a new name, at {@code rank} in its reading, for {@code address}: the one
     * it had when its playlist was let go, if it is at the same place under the same address
     * and its number is free; a new one otherwise.
     */
    private int nameBack(LetGo was, int rank, String address) {
        if (was != null && rank < was.numbers.length && was.hashes[rank] == address.hashCode()
                && !byNumber.containsKey(was.numbers[rank])) {
            return was.numbers[rank];
        }
        return next++;
    }

    /**
     * Makes room for one name in a reading of {@code reading}: the names whose time has come
     * go, then those no playlist names, the oldest first, then the names of the playlist
     * whose names the player asked for the least lately, even one in use ({@link
     * #IN_USE_MS}) when no other is left: never the video itself, nor the playlist being
     * read. A player reads two playlists at once, and the playlist let go comes back when it
     * is read again; refusing the reading would end the video. What a playlist named is then
     * kept in {@link #letGo}, a number and a hash each, and goes now; the playlist itself
     * keeps its name. What was let go is said in {@code said}.
     */
    private void makeRoom(int reading, List<String> said) {
        goNow();
        while (byNumber.size() >= MAX_NAMES && !going.isEmpty()) {
            long[] goes = going.poll();
            int number = (int) goes[0];
            Held<N> held = byNumber.get(number);
            if (held != null && held.readings == 0 && held.goesAtMs == goes[1]) forget(number);
        }
        long now = clockMs.getAsLong();
        while (byNumber.size() >= MAX_NAMES) {
            int least = -1;
            Last leastLast = null;
            for (Map.Entry<Integer, Last> playlist : lastNamed.entrySet()) {
                int number = playlist.getKey();
                Last last = playlist.getValue();
                if (number == 0 || number == reading) continue;
                if (leastLast == null || last.askedAtMs < leastLast.askedAtMs) {
                    least = number;
                    leastLast = last;
                }
            }
            if (leastLast == null) return;
            lastNamed.remove(least);
            int[] numbers = new int[leastLast.named.size()];
            int[] hashes = new int[numbers.length];
            int rank = 0;
            for (int number : leastLast.named) {
                Held<N> held = byNumber.get(number);
                numbers[rank] = number;
                hashes[rank++] = held == null ? 0 : held.address.hashCode();
                if (held != null && --held.readings == 0 && number != 0) forget(number);
            }
            letGo.put(least, new LetGo(numbers, hashes));
            long agoMs = now - leastLast.askedAtMs;
            said.add("playlist " + least + ", " + numbers.length + " names, "
                    + (agoMs < IN_USE_MS ? "asked for " + agoMs / 1000 + " s ago"
                            : "not asked for " + agoMs / 1000 + " s"));
        }
    }

    /**
     * Forgets the name {@code number}. When it is a playlist, what its last reading named
     * is named by one reading fewer: the player can no longer ask for that playlist, and
     * those of its names no other playlist names go in their turn, after their own
     * {@link #GRACE_MS}. They are let go through {@link #going}, never by forgetting them
     * here: a chain of playlists is followed one link at a time, not by recursion.
     */
    private void forget(int number) {
        Held<N> held = byNumber.remove(number);
        if (held == null) return;
        byAddress.remove(held.address);
        letGo.remove(number);
        Last last = lastNamed.remove(number);
        if (last != null) let(last.named);
    }
}
