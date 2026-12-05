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
public final class AndroidSoundFocus implements SoundFocus.Platform,
        AudioManager.OnAudioFocusChangeListener {
    private final AudioManager audio;
    private final ReceiverLog log;
    private final AudioFocusRequest request;
    private SharedFocus focus;

    public AndroidSoundFocus(AudioManager audio, Handler main, ReceiverLog log) {
        this.audio = audio;
        this.log = log;
        // Asked as a focus that will be given back: an app that plays then waits for it and
        // starts again, where a focus taken for good would have it stop altogether.
        request = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build())
                .setOnAudioFocusChangeListener(this, main)
                .build();
    }

    /** Who hears of the focus being taken and coming back. */
    public void tell(SharedFocus listener) { focus = listener; }

    @Override public boolean request() {
        int result = audio.requestAudioFocus(request);
        boolean granted = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        log.info(granted ? "Audio focus taken"
                : "Audio focus refused (code " + result + "): the sound plays all the same");
        return granted;
    }

    @Override public void abandon() {
        audio.abandonAudioFocusRequest(request);
        log.info("Audio focus given back");
    }

    @Override public void onAudioFocusChange(int change) {
        if (focus == null) return;
        if (change == AudioManager.AUDIOFOCUS_LOSS) {
            log.info("Another app took the audio focus for good");
            focus.onLost();
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            log.info("Another app took the audio focus for a moment");
            focus.onLostForAMoment();
        } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
            log.info("The audio focus came back");
            focus.onRegained();
        }
        // A loss that only asks for a lower volume is served by the system itself.
    }
}
