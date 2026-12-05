package tv.mooncast.receiver.harness;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import tv.mooncast.receiver.airplay.MediaSelection;
import tv.mooncast.receiver.airplay.Photo;
import tv.mooncast.receiver.airplay.PlaybackListener;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackSink;
import tv.mooncast.receiver.airplay.PlaybackState;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.SenderResources;

/**
 * A playback sink that plays nothing: it keeps what it is asked, answers with the state a
 * test gives it, and reports the statuses a test tells it to, as a player would.
 *
 * <p>Its calls are written into the journal of the mirroring sink of the same receiver, each
 * with the prefix {@code playback}, so that a test reads the order of both from one list.
 */
final class CollectingPlaybackSink implements PlaybackSink {
    private final CollectingSink journal;
    private final List<PlaybackRequest> requests = new ArrayList<>();
    private final List<PlaybackListener> listeners = new ArrayList<>();
    private final List<Photo> photos = new ArrayList<>();
    private final List<SenderResources> senders = new ArrayList<>();
    /** When each play request and each reading of the state came, on the clock of nanoTime. */
    private final List<Long> playTimesNs = new ArrayList<>();
    private final List<Long> readTimesNs = new ArrayList<>();
    private volatile PlaybackState state = PlaybackState.NOT_READY;
    /** Whether this host says it plays a video whose address only its sender reads. */
    private volatile boolean throughSender;

    CollectingPlaybackSink(CollectingSink journal) {
        this.journal = journal;
    }

    @Override public void onPlay(PlaybackRequest request, PlaybackListener listener) {
        onPlay(request, listener, null);
    }

    @Override public boolean playsThroughSender() { return throughSender; }

    @Override public void onPlay(PlaybackRequest request, PlaybackListener listener,
            SenderResources sender) {
        synchronized (this) {
            requests.add(request);
            listeners.add(listener);
            senders.add(sender);
            playTimesNs.add(System.nanoTime());
        }
        journal.note("playback play " + request.location);
    }

    @Override public void onSeek(double positionSeconds) {
        journal.note(String.format(Locale.ROOT, "playback seek %.3f", positionSeconds));
    }

    @Override public void onRate(double rate) {
        journal.note(String.format(Locale.ROOT, "playback rate %.1f", rate));
    }

    @Override public void onMuted(boolean muted) { journal.note("playback muted " + muted); }

    @Override public void onVolume(double decibels) { journal.note("playback volume " + decibels); }

    @Override public void onSelection(MediaSelection chosen) {
        journal.note("playback selection " + chosen);
    }

    @Override public void onStop() { journal.note("playback stop"); }

    @Override public PlaybackState playbackState() {
        synchronized (this) {
            readTimesNs.add(System.nanoTime());
        }
        return state;
    }

    @Override public void onPhoto(Photo photo) {
        synchronized (this) {
            photos.add(photo);
        }
        journal.note("playback photo " + photo.assetKey);
    }

    @Override public void onPhotoCleared() { journal.note("playback photoCleared"); }

    /** From now on this host takes a video whose address only its sender reads. */
    void playThroughSender() { throughSender = true; }

    /** What the play request number {@code index}, counted from 0, asks its sender with. */
    synchronized SenderResources sender(int index) { return senders.get(index); }

    /** What {@link #playbackState} answers from now on. */
    void state(PlaybackState value) { state = value; }

    /** Reports {@code status} for the video asked for last, as its player would. */
    void report(PlaybackStatus status) { listener(listeners().size() - 1).onPlaybackStatus(status); }

    /** The listener given with the play request number {@code index}, counted from 0. */
    PlaybackListener listener(int index) { return listeners().get(index); }

    synchronized List<PlaybackRequest> requests() { return new ArrayList<>(requests); }
    synchronized List<Photo> photos() { return new ArrayList<>(photos); }

    /** How many times the state was asked for. */
    synchronized int reads() { return readTimesNs.size(); }

    /**
     * When the state was asked for, in milliseconds after the play request number
     * {@code index}, counted from 0; a reading before it has a negative time.
     */
    synchronized List<Long> readsAfterPlay(int index) {
        List<Long> after = new ArrayList<>();
        for (long read : readTimesNs) after.add((read - playTimesNs.get(index)) / 1_000_000L);
        return after;
    }
    private synchronized List<PlaybackListener> listeners() { return new ArrayList<>(listeners); }
}
