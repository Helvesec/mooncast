package tv.mooncast.receiver.playback;

import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;

/**
 * Plays the audio stream of a session. Each stream gets its own {@link AudioPlayer}, with its
 * own thread: nothing here makes the network thread wait.
 */
public final class AudioRenderer {
    private final PlaybackDelay delay;
    private final PlaybackStats stats;
    private final ReceiverLog log;
    private final AudioPlayer.Devices devices;
    private SenderClock clock;
    private float gain = 1f;
    /** Silenced by this device, whatever volume the sender sets. */
    private boolean silenced;
    /** Every session waits for its own decision on the main thread. */
    private boolean focusAudible;
    /** A screen stream belongs to this session even before its first codec configuration. */
    private boolean pictures;
    /** A state received before the stream opens applies to that first output. */
    private boolean pendingPause;
    /** A video or a photo of the sender covers the session. */
    private boolean covered;
    /** Written under the lock of the renderer; read without it by {@link #onOrderTaken}. */
    private volatile ResumeGate gate;
    /** What the stream that closed held at its pause, for the next one. */
    private SoundResume.HeldOver heldOver;
    private volatile AudioPlayer player;
    private final SeekOutputGain seekGain = new SeekOutputGain();

    public SeekOutputGain seekGain() { return seekGain; }

    public AudioRenderer(PlaybackDelay delay, PlaybackStats stats, ReceiverLog log) {
        this(delay, stats, log, new AudioPlayer.Devices() {});
    }

    AudioRenderer(PlaybackDelay delay, PlaybackStats stats, ReceiverLog log,
            AudioPlayer.Devices devices) {
        this.devices = devices;
        this.delay = delay;
        this.stats = stats;
        this.log = log;
        gate = new ResumeGate(devices.nanoTime());
    }

    /** A session starts; its sound is timed on {@code senderClock}, at full volume until told. */
    public synchronized void onSessionOpened(SenderClock senderClock) {
        seekGain.clear();
        clock = senderClock;
        gain = 1f;
        focusAudible = false;
        if (player != null) player.setGain(0);
        pictures = false;
        pendingPause = false;
        covered = false;
        heldOver = null;
        gate = new ResumeGate(devices.nanoTime());
    }

    public synchronized void onFormat(AudioFormat format) {
        boolean initiallyPaused = player == null && pendingPause;
        focusAudible = false;
        closePlayer();
        if (clock == null) return;
        SoundResume.HeldOver over = heldOver;
        heldOver = null;
        boolean goesOn = over != null && over.fits(format, clock) && !covered && !pictures;
        gate.streamOpened(initiallyPaused, goesOn);
        seekGain.streamOpened(devices.nanoTime().getAsLong());
        AudioPlayer started = new AudioPlayer(format, clock, delay, stats, log, heardGain(),
                devices, gate, goesOn ? over : null);
        started.seekGain(seekGain);
        started.setPaused(initiallyPaused);
        player = started;
        started.start();
    }

    /** The last sample the device reported as played, or null before output and after closing. */
    public AudioPosition.Snapshot position() {
        AudioPlayer current = player;
        return current == null ? null : current.position();
    }

    /** Never blocks: the frame is queued for the player's thread. */
    public void onFrame(AudioFrame frame) {
        AudioPlayer current = player;
        if (current != null) current.offer(frame);
    }

    public synchronized void onFlush() {
        AudioPlayer current = player;
        if (current != null) current.flush();
    }

    /**
     * Paused music discards ahead once and refuses sound until a playing state arrives, or
     * holds what it cut until then.
     * Screen sound is independent of the music player's state.
     */
    public synchronized void onTrackPlaybackState(TrackPlaybackState state) {
        if (pictures) return;
        AudioPlayer current = player;
        boolean paused = state != TrackPlaybackState.PLAYING;
        if (current == null) {
            pendingPause = paused;
        } else {
            gate.state(paused);
            current.setPaused(paused);
        }
    }

    /** Where the sender says its track is. */
    public synchronized void onTrackProgress(TrackProgress progress) { gate.progress(progress); }

    public synchronized void onTrackTitle(String title) { gate.title(title); }

    /**
     * The sender took an order of the viewer. Told on the thread that answers the order,
     * which does not wait for the renderer: closing a player holds it up to a second.
     */
    public void onOrderTaken(MusicCommand command) { gate.ordered(command); }

    /** A video or a photo of the sender covers the session, or no longer. */
    public synchronized void onCovered(boolean value) {
        if (value) seekGain.clear();
        covered = value;
        gate.covered(covered || pictures);
    }

    /** The effective music pause, including one received before the first audio format. */
    public synchronized boolean trackPaused() {
        AudioPlayer current = player;
        return current == null ? pendingPause : current.paused();
    }

    /** Pictures may begin before their first codec configuration arrives. */
    public synchronized void onPictures() {
        seekGain.clear();
        pictures = true;
        pendingPause = false;
        gate.covered(true);
        if (player != null) player.setPaused(false);
    }

    public synchronized void onVolume(double decibels) {
        gain = VolumeGain.fromDecibels(decibels);
        if (player != null) player.setGain(heardGain());
    }

    /**
     * Silences the sound on this device, or lets it be heard again at the volume the sender
     * set: for a viewer who turns it off, and while another app holds the audio focus. The
     * sound goes on being received and timed meanwhile.
     */
    public synchronized void setSilenced(boolean value) {
        silenced = value;
        if (player != null) player.setGain(heardGain());
    }

    /** A decision for the previous sender must never unmute a new session. */
    public synchronized void setFocusAudible(SenderClock target, boolean audible) {
        if (target != clock) return;
        focusAudible = audible;
        if (player != null) player.setGain(heardGain());
    }

    private float heardGain() {
        return VolumeGain.heard(gain, silenced || !focusAudible);
    }

    public synchronized void onClosed() {
        focusAudible = false;
        closePlayer();
    }

    private void closePlayer() {
        pendingPause = false;
        AudioPlayer current = player;
        player = null;
        if (current != null) {
            current.setGain(0);
            current.close();
            heldOver = current.heldOver();
            delay.left(PlaybackDelay.Medium.SOUND);
        }
    }
}
