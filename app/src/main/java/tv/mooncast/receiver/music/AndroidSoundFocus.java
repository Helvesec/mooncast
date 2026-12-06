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
    private final AudioManager audio;
    private final Handler main;
    private final ReceiverLog log;
    private AudioFocusRequest request;
    private long generation;
    private boolean granted;
    private SharedFocus focus;

    public AndroidSoundFocus(AudioManager audio, Handler main, ReceiverLog log) {
        this.audio = audio;
        this.main = main;
        this.log = log;
    }

    /** Who hears of the focus being taken and coming back. */
    public void tell(SharedFocus listener) { focus = listener; }

    @Override public boolean request() {
        long current = ++generation;
        unregisterRequest();
        // Asked as a focus that will be given back: an app that plays then waits for it and
        // starts again, where a focus taken for good would have it stop altogether.
        request = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build())
                .setAcceptsDelayedFocusGain(true)
                .setOnAudioFocusChangeListener(change -> {
                    if (current == generation && request != null) onAudioFocusChange(change);
                }, main)
                .build();
        int result = audio.requestAudioFocus(request);
        granted = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        boolean delayed = result == AudioManager.AUDIOFOCUS_REQUEST_DELAYED;
        if (granted) log.info("Audio focus taken");
        else if (delayed) log.info("Audio focus waiting for a grant");
        else {
            unregisterRequest();
            log.info("Audio focus refused (code " + result + ")");
        }
        return granted || delayed;
    }

    @Override public boolean canPlaySound() { return granted; }

    @Override public void abandon() {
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
        if (change == AudioManager.AUDIOFOCUS_LOSS) {
            AudioFocusRequest lost = request;
            ++generation;
            granted = false;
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
        } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
            granted = true;
            log.info("The audio focus came back");
            focus.onRegained();
        }
        // The mixer handles ducking without interrupting either player.
    }
}
