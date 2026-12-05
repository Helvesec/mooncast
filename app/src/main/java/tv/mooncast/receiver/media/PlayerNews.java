package tv.mooncast.receiver.media;

import java.util.function.Supplier;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * What a piece of news from a player means for a video played from its address. Each
 * player says it in its own way and gives it here by its meaning. The player of the
 * platform gives a number: those read by {@link #of} are the ones of
 * {@code android.media.MediaPlayer}, written out so that the rule is tested without one.
 */
public enum PlayerNews {
    /** The player ran out of data and waits for more ({@code MEDIA_INFO_BUFFERING_START}). */
    STALLED,
    /** The player has data again ({@code MEDIA_INFO_BUFFERING_END}). */
    RESUMED,
    /** The first picture is on screen ({@code MEDIA_INFO_VIDEO_RENDERING_START}). */
    FIRST_PICTURE,
    /**
     * The pictures cannot be decoded, and the player goes on with the sound alone
     * ({@code MEDIA_INFO_VIDEO_NOT_PLAYING}). Measured with an iPhone and a video 853 wide
     * on an emulator whose decoders take even widths only: no decoder was created, the
     * sound played for 33 s over a black screen, and the sender was told "playing". For
     * the sender this is a video that cannot be played.
     */
    NO_PICTURE,
    /**
     * The sound cannot be decoded, and the player goes on with the pictures alone
     * ({@code MEDIA_INFO_AUDIO_NOT_PLAYING}). Measured on the bench with a video whose
     * sound is AC-3 or E-AC-3, on an emulator that has no decoder of either: the video
     * played to its end without a sound, and the sender was told "playing". For the
     * sender this is a video that cannot be played, as one without its pictures is:
     * it takes the video back, and plays it with its sound.
     */
    NO_SOUND,
    /**
     * The player took another quality of the video, as one that reads a live stream of
     * several does when the network changes. Nothing the sender needs to know; it is
     * worth a line in the log, which is where a trial sees that the quality changed.
     */
    QUALITY,
    /**
     * The player cannot keep up with the video: pictures it dropped because they were
     * decoded too late, a sound that ran dry, or a live stream that no longer holds the
     * piece the player was at. The video goes on; nothing the sender needs to know. It
     * is worth a line in the log, which is where a trial tells a device that is too slow
     * from a network that is.
     */
    SLOW,
    /**
     * The player shows another track of captions, or none any more: what the caption
     * setting of Android asks of the tracks of text the video has. Nothing the sender
     * needs to know; it is worth a line in the log, which is where a trial reads which
     * track was taken and why.
     */
    CAPTIONS,
    /**
     * The player plays another track of sound, the one the sender of the video chose in the
     * player of its device, or keeps its own when none answers the choice. Nothing the
     * sender needs to know; it is worth a line in the log, which is where a trial reads
     * which track was taken and why.
     */
    SOUND,
    /** Anything else: nothing the sender or the viewer needs to know. */
    OTHER;

    /** @param what the first number of a report of the player of the platform */
    public static PlayerNews of(int what) {
        switch (what) {
            case 701: return STALLED;
            case 702: return RESUMED;
            case 3: return FIRST_PICTURE;
            case 805: return NO_PICTURE;
            case 804: return NO_SOUND;
            default: return OTHER;
        }
    }

    /**
     * The line this news is worth in the log, from what the player said of it; null for
     * news that are acted on, or that mean nothing here.
     */
    public String logged(String said) {
        switch (this) {
            case QUALITY: return "its pictures are now " + said;
            case SLOW: return "cannot keep up: " + said;
            case CAPTIONS: return "its captions: " + said;
            case SOUND: return "its sound: " + said;
            default: return null;
        }
    }

    /** True for news after which the video is given up: its sender takes it back. */
    public boolean endsTheVideo() { return this == NO_PICTURE || this == NO_SOUND; }

    /**
     * Writes down the pictures the player dropped that it did not say yet, before it goes:
     * what it says of them as it stops would come after its release, and a video stopped as
     * it plays left them out of the log. Measures are read only when there is news to log.
     */
    static void sayDroppedUnsaid(PlatformPlayer player, ReceiverLog log,
            Supplier<String> measures) {
        if (player == null) return;
        int dropped;
        try {
            dropped = player.droppedUnsaid();
        } catch (RuntimeException unknown) {
            return;
        }
        if (dropped <= 0) return;
        log.info("Player: " + SLOW.logged(dropped + " more pictures dropped, decoded"
                + " too late to be shown, counted as it is released") + ", " + measures.get());
    }
}
