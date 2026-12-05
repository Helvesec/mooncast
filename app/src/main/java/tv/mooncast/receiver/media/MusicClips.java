package tv.mooncast.receiver.media;

import java.util.Set;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * The bounded choice to hear successive music clips from one device and app in a card.
 * Only observed music clients in the allowlist qualify; all state belongs to the main thread.
 */
final class MusicClips {
    /** Measured end-to-play transitions took 728–933 ms; allow 1.5 s from the first end. */
    static final long FOLLOW_MS = 1_500;
    private static final Set<String> CLIENTS = Set.of("com.google.ios.youtubemusic");
    private final MainThread main;
    private final ReceiverLog log;
    private boolean direct;
    private boolean sessionMusic;
    private String device;
    private Object client;
    private boolean heard;
    private long endedAt = -1;
    private ExpiredClip expired;

    /** Identity retained only to explain a missed handover, never to extend its window. */
    private static final class ExpiredClip {
        final long endedAt;
        final String device;
        final Object client;
        final boolean musicUnder;

        ExpiredClip(long endedAt, String device, Object client, boolean musicUnder) {
            this.endedAt = endedAt;
            this.device = device;
            this.client = client;
            this.musicUnder = musicUnder;
        }

        boolean matches(PlaybackRequest request, boolean musicUnder, boolean mirrorUnder) {
            return !mirrorUnder && this.musicUnder == musicUnder && sameSender(request, device, client);
        }
    }

    MusicClips(MainThread main) { this(main, ReceiverLog.NONE); }

    MusicClips(MainThread main, ReceiverLog log) { this.main = main; this.log = log; }

    /** One decision for a play request, shared by replacement, presence and player setup. */
    static final class Next {
        final PlaybackRequest request;
        final boolean direct, sessionMusic, follows;

        Next(PlaybackRequest request, boolean direct, boolean sessionMusic, boolean follows) {
            this.request = request;
            this.direct = direct;
            this.sessionMusic = sessionMusic;
            this.follows = follows;
        }
    }

    /** Only an observed music client waits for a song after withdrawing its video. */
    static boolean waitsForSong(PlaybackRequest request) {
        Object client = request.parameters.get("clientBundleID");
        return client instanceof String && CLIENTS.contains(client);
    }

    /** An identified non-music app cannot revive an old, inactive music presentation. */
    static boolean returnsClosedMusic(PlaybackRequest request) {
        Object client = request.parameters.get("clientBundleID");
        return !(client instanceof String) || ((String) client).trim().isEmpty()
                || CLIENTS.contains(client);
    }

    Next next(PlaybackRequest request, boolean musicUnder, boolean mirrorUnder) {
        Object client = request.parameters.get("clientBundleID");
        boolean direct = !musicUnder && !mirrorUnder && CLIENTS.contains(
                client instanceof String ? client : "");
        long now = main.nowMs();
        long elapsed = now - endedAt;
        boolean follows = follows(request, musicUnder, mirrorUnder, elapsed);
        if (follows) log.info("The music clip follows in the card, " + elapsed
                + " ms after the previous clip ended");
        long late = heard && endedAt >= 0 && matches(request, musicUnder, mirrorUnder) ? elapsed
                : expired != null && expired.matches(request, musicUnder, mirrorUnder)
                        ? now - expired.endedAt : -1;
        if (!follows && late >= FOLLOW_MS && late < FOLLOW_MS + KeptScreen.LATE_WITHIN_MS) {
            log.info("A play came too late for the music clip card, " + late
                    + " ms after the previous clip ended");
        }
        return new Next(request, direct, musicUnder && !mirrorUnder, follows);
    }

    /** A new protocol session may still belong to the same device and music app. */
    void start(Next next) {
        direct = next.direct;
        sessionMusic = next.sessionMusic;
        device = next.request.senderDevice;
        client = next.request.parameters.get("clientBundleID");
        heard = next.follows;
        endedAt = -1;
        expired = null;
    }

    private boolean follows(PlaybackRequest request, boolean musicUnder, boolean mirrorUnder,
            long elapsed) {
        return matches(request, musicUnder, mirrorUnder) && heard && endedAt >= 0
                && elapsed < FOLLOW_MS;
    }

    private boolean matches(PlaybackRequest request, boolean musicUnder, boolean mirrorUnder) {
        return !mirrorUnder && canFollow() && (direct && !musicUnder || sessionMusic && musicUnder)
                && sameSender(request, device, client);
    }

    private static boolean sameSender(PlaybackRequest request, String device, Object client) {
        return device != null && device.equals(request.senderDevice)
                && client instanceof String && client.equals(request.parameters.get("clientBundleID"));
    }

    long remainingMs() {
        return endedAt < 0 ? 0 : Math.max(0, FOLLOW_MS - (main.nowMs() - endedAt));
    }

    String device() { return device; }

    boolean direct() { return direct; }

    boolean music() { return direct || sessionMusic; }

    boolean canFollow() { return music() && client instanceof String && CLIENTS.contains(client); }

    /** Duplicate stops after a natural end must not extend the handover deadline. */
    void ended() { if (music() && endedAt < 0) endedAt = main.nowMs(); }

    void heardAlone() { if (music()) heard = true; }

    void seen() { heard = false; }

    void expired() {
        ExpiredClip previous = heard && canFollow() && endedAt >= 0
                ? new ExpiredClip(endedAt, device, client, sessionMusic) : null;
        forget();
        expired = previous;
    }

    void forget() {
        sessionMusic = false;
        direct = false;
        device = null;
        client = null;
        heard = false;
        endedAt = -1;
        expired = null;
    }
}
