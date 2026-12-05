package tv.mooncast.receiver.media;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import tv.mooncast.receiver.airplay.MediaSelection;
import tv.mooncast.receiver.airplay.PlaybackRequest;

/**
 * What the sender of the video that plays chose among its tracks, for its players: the one
 * that plays when it is said, and one made after, which reads it as it is born. An iPhone
 * chooses as it hands a video over, before a player is ready; and a slow player may be
 * replaced by a new one for the same video. Forgotten at the start of each video, so the
 * next one begins with no choice of its sender.
 *
 * <p>Main thread only, as the players.
 */
final class SenderTracks {
    /** A player of the video, told each change of what is chosen. */
    interface Reader {
        void onChosen(MediaSelection chosen);
    }

    private final List<Reader> readers = new ArrayList<>();
    private MediaSelection chosen = MediaSelection.NONE;
    private String senderSession;
    private final TelevisionTracks television = new TelevisionTracks(this::refresh);

    TelevisionTracks television() { return television; }

    void start(PlaybackRequest request) {
        senderSession = request.senderSession;
        television.session(request.senderDevice == null ? request.senderSession
                : request.senderDevice);
        forget();
    }

    void requested(MediaSelection raw) { television.senderRequested(raw); }

    /** The last channel of this video left, with no music session keeping its choices. */
    void ended(String session) {
        if (Objects.equals(senderSession, session)) television.endSession();
    }

    /** The sender said what is chosen now: its players are told when it changed. */
    void say(MediaSelection now) {
        if (now.equals(chosen)) return;
        chosen = now;
        refresh();
    }

    void refresh() {
        for (Reader reader : new ArrayList<>(readers)) reader.onChosen(chosen);
    }

    /** A new video begins: nothing is chosen. */
    void forget() {
        television.nextVideo();
        say(MediaSelection.NONE);
    }

    /** Tells {@code player} each change from now on, and returns what is chosen now. */
    MediaSelection read(Reader player) {
        if (!readers.contains(player)) readers.add(player);
        return chosen;
    }

    /** {@code player} is going away: it is told nothing more. */
    void leave(Reader player) {
        readers.remove(player);
    }
}
