package tv.mooncast.receiver.music;

import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Handler;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * The audio focus of Android as the receiver asks for it, once for all that it plays
 * ({@link SharedFocus}); its news come on {@code main}.
 */
public final class AndroidSoundFocus implements SoundFocus.Platform {
    private static final long RETRY_MS = 1_000;

    private final AudioManager audio;
    private final Handler main;
    private final ReceiverLog log;
    private AudioFocusRequest request;
    private long generation;
    private Runnable retry;
    private int lastResult = -1;
    private boolean granted;
    /** Once granted, a transient interruption belongs to Android and is never polled. */
    private boolean hasGranted;
    private SharedFocus focus;

    public AndroidSoundFocus(AudioManager audio, Handler main, ReceiverLog log) {
        this.audio = audio;
        this.main = main;
        this.log = log;
    }

    /** Who hears of the focus being taken and coming back. */
    public void tell(SharedFocus listener) { focus = listener; }

    @Override public boolean request() {
        stopRetry();
        unregisterRequest();
        hasGranted = false;
        lastResult = -1;
        if (!submit()) retryLater();
        // Even a hard refusal leaves a demand owned by SharedFocus and cancellable by it.
        return true;
    }

    private AudioFocusRequest makeRequest() {
        long current = ++generation;
        // Asked as a focus that will be given back: an app that plays then waits for it and
        // starts again, where a focus taken for good would have it stop altogether.
        return new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build())
                .setAcceptsDelayedFocusGain(true)
                .setOnAudioFocusChangeListener(change -> {
                    if (current == generation && request != null) onAudioFocusChange(change);
                }, main)
                .build();
    }

    private boolean submit() {
        // Reuse the listener of a delayed request. Android can confirm a request already at
        // the top of its stack without disturbing that position or notifying a different owner.
        if (request == null) request = makeRequest();
        int result = audio.requestAudioFocus(request);
        granted = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        if (result != lastResult) {
            if (granted) log.info("Audio focus taken");
            else if (result == AudioManager.AUDIOFOCUS_REQUEST_DELAYED) {
                log.info("Audio focus waiting for a grant");
            } else {
                log.info("Audio focus refused (code " + result + ")");
            }
        }
        lastResult = result;
        if (granted) hasGranted = true;
        else if (result != AudioManager.AUDIOFOCUS_REQUEST_DELAYED) unregisterRequest();
        return granted;
    }

    private void retryLater() {
        retry = new Runnable() {
            @Override public void run() {
                if (retry != this) return;
                retry = null;
                if (submit()) {
                    if (focus != null) focus.onRegained();
                } else {
                    retryLater();
                }
            }
        };
        main.postDelayed(retry, RETRY_MS);
    }

    private void stopRetry() {
        Runnable waiting = retry;
        retry = null;
        if (waiting != null) main.removeCallbacks(waiting);
    }

    @Override public boolean canPlaySound() { return granted; }

    @Override public void abandon() {
        stopRetry();
        hasGranted = false;
        unregisterRequest();
        log.info("Audio focus given back");
    }

    private void unregisterRequest() {
        AudioFocusRequest cancelled = request;
        request = null;
        granted = false;
        if (cancelled != null) audio.abandonAudioFocusRequest(cancelled);
    }

    private void onAudioFocusChange(int change) {
        if (focus == null) return;
        if (change == AudioManager.AUDIOFOCUS_GAIN) {
            if (granted) return;
            granted = true;
            hasGranted = true;
            stopRetry();
            log.info("The audio focus came back");
            focus.onRegained();
        } else if (!hasGranted) {
            // Loss notices before our first grant cannot pause or end unseen ownership.
            if (change == AudioManager.AUDIOFOCUS_LOSS) unregisterRequest();
        } else if (change == AudioManager.AUDIOFOCUS_LOSS) {
            AudioFocusRequest lost = request;
            ++generation;
            granted = false;
            hasGranted = false;
            log.info("Another app took the audio focus for good");
            try {
                focus.onLost();
            } finally {
                if (request == lost) unregisterRequest();
            }
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            granted = false;
            log.info("Another app took the audio focus for a moment");
            focus.onLostForAMoment();
        }
        // The mixer handles ducking without interrupting either player.
    }
}
