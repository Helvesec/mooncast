package tv.mooncast.receiver.media;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import tv.mooncast.receiver.airplay.MediaAddress;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * Tells whether a playlist of the web, or one of the playlists it names, names what only
 * the sender reads: whether a video of the web needs a {@link SenderRelay}. It is asked on
 * the thread that opens the relay, and reads the playlists named on threads of its own.
 */
final class PlaylistLook {
    /** How many are read at a time, and how long the look may last in all. */
    private static final int LOOKERS = 4;
    private static final long LOOK_MS = 8_000;

    private final WebFetch web;
    private final ReceiverLog log;

    PlaylistLook(WebFetch web, ReceiverLog log) {
        this.web = web;
        this.log = log;
    }

    /**
     * True when the playlist {@code text} of the web, read at {@code base}, or one of the
     * playlists it names, names what only the sender reads. Those playlists are read a
     * few at a time: {@link SenderRelay#MAX_LOOKS} of them at the most, for
     * {@link #LOOK_MS} in all.
     */
    boolean needsSender(String text, String base) throws RelayFailure {
        List<String> below = new ArrayList<>();
        for (String[] named : HlsPlaylist.named(text, base)) {
            MediaAddress.Reach reach = MediaAddress.reach(named[0]);
            if (reach == MediaAddress.Reach.SENDER) return true;
            if (reach == MediaAddress.Reach.PLAYER
                    && named[1].equals(HlsPlaylist.Kind.PLAYLIST.name())
                    && !below.contains(named[0])) {
                below.add(named[0]);
            }
        }
        if (below.isEmpty()) return false;
        if (below.size() > SenderRelay.MAX_LOOKS) {
            log.info("Relay: the video names " + below.size() + " playlists; the first "
                    + SenderRelay.MAX_LOOKS + " are looked into");
            below = below.subList(0, SenderRelay.MAX_LOOKS);
        }
        ExecutorService lookers = Executors.newFixedThreadPool(
                Math.min(LOOKERS, below.size()), task -> {
                    Thread thread = new Thread(task, "relay-look");
                    thread.setDaemon(true);
                    return thread;
                });
        try {
            ExecutorCompletionService<Boolean> looks = new ExecutorCompletionService<>(lookers);
            for (String address : below) {
                looks.submit(() -> namesWhatOnlyTheSenderReads(address));
            }
            long giveUpAt = System.nanoTime() + LOOK_MS * 1_000_000L;
            for (int looked = 0; looked < below.size(); looked++) {
                Future<Boolean> next = looks.poll(giveUpAt - System.nanoTime(),
                        TimeUnit.NANOSECONDS);
                if (next == null) {
                    log.info("Relay: the look ends after " + LOOK_MS + " ms, " + looked
                            + " of " + below.size() + " playlists read");
                    return false;
                }
                try {
                    if (next.get()) return true;
                } catch (ExecutionException unread) {
                    // The player failed on something; this playlist is not what tells why.
                }
            }
            return false;
        } catch (InterruptedException over) {
            Thread.currentThread().interrupt();
            throw new RelayFailure(502, "the relay is closed");
        } finally {
            lookers.shutdownNow();
        }
    }

    /** True when the playlist of the web at {@code address} names what only the sender reads. */
    private boolean namesWhatOnlyTheSenderReads(String address) throws IOException {
        WebFetch.Fetched below = web.get(address, SenderRelay.MAX_PLAYLIST_BYTES);
        if (!HlsPlaylist.looksLikeOne(below.body)) return false;
        for (String[] deeper : HlsPlaylist.named(
                new String(below.body, StandardCharsets.UTF_8), below.address)) {
            if (MediaAddress.reach(deeper[0]) == MediaAddress.Reach.SENDER) return true;
        }
        return false;
    }
}
