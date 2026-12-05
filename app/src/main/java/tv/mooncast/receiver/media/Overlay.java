package tv.mooncast.receiver.media;

import java.util.Objects;

/**
 * What is laid over a video played from its address, at one moment: a sign that it
 * waits, the words that it waits for its network, the HUD with its times, a sign that it
 * is paused. The screen draws what this says
 * and decides nothing; when each thing shows is the rule of {@link OverlayRules}.
 * Immutable, and equal to another that reads the same on the screen, so that a screen is
 * told of a change and not of every look at the player.
 */
public final class Overlay {
    /** How much of the HUD of the reference layout is up over the video. */
    public enum Hud {
        /** None: the picture alone. */
        HIDDEN,
        /** The round button and the line of progress, for a moment, over the veil: no words. */
        MINIMAL,
        /** All of it: veil, title, button, times and line. */
        FULL
    }

    /** The initial picture is awaited, or a later wait for data has lasted long enough. */
    public final boolean waiting;
    /**
     * The video played or was paused: a wait now is one in the course of the video, and
     * not that of its start.
     */
    public final boolean started;
    /**
     * The network of the video is lost and waited for ({@link NetworkWait}): the screen
     * says so in words, whatever else is over the video.
     */
    public final boolean network;
    /** How much of the HUD is up. */
    public final Hud hud;
    public final boolean paused;
    /**
     * What plays is a sound without pictures: its card says so, with the title, and no HUD
     * of a video is drawn over it.
     */
    public final boolean sound;
    /**
     * The time played, as {@link ScreenTimes#played} writes it, or
     * {@link ScreenTimes#soundPlayed} for a sound without pictures.
     */
    public final String played;
    /**
     * The length as {@link ScreenTimes#length} writes it, or {@link ScreenTimes#soundLength}
     * for a sound without pictures; null for what has no end.
     */
    public final String length;
    /** How far the video is, in thousandths of its length; 0 without a length. */
    public final int thousandths;
    /** The title the media itself carries, or null: never its address. */
    public final String title;
    /** Title and channel supplied by the sender for this video. */
    record Heading(String title, String channel) {}
    private final Heading heading;
    /**
     * The screen keeps the device from sleeping and from its screen saver. Nothing that
     * is laid over the video: what its screen does for it meanwhile, by the rule of
     * {@link Wakefulness}, told with the rest so that the screen hears of it as of any
     * change.
     */
    public final boolean awake;
    /**
     * The tracks the video plays, as far as its player told them: what the HUD says under
     * its bar, "Audio · …" and "Sous-titres · …".
     */
    public final HudTracks tracks;
    /** The selected video speed, or zero when speed cannot be selected. */
    public final float speed;
    /**
     * Black covers the picture: the last one of the video before, on the screen kept for what
     * its sender hands over next ({@link KeptScreen}), until the next draws its own.
     */
    public final boolean covered;

    Overlay(boolean waiting, boolean started, boolean network, Hud hud, boolean paused,
            boolean sound, String played, String length, int thousandths, String title,
            boolean awake, HudTracks tracks) {
        this(waiting, started, network, hud, paused, sound, played, length, thousandths, title,
                awake, tracks, false, 0, null);
    }

    private Overlay(boolean waiting, boolean started, boolean network, Hud hud,
            boolean paused, boolean sound, String played, String length, int thousandths,
            String title, boolean awake, HudTracks tracks, boolean covered, float speed,
            Heading heading) {
        this.covered = covered;
        this.awake = awake;
        this.tracks = tracks;
        this.speed = speed;
        this.waiting = waiting;
        this.started = started;
        this.network = network;
        this.hud = hud;
        this.paused = paused;
        this.sound = sound;
        this.played = played;
        this.length = length;
        this.thousandths = thousandths;
        this.title = title;
        this.heading = heading;
    }

    /**
     * What a video that showed pictures leaves on its kept screen ({@link KeptScreen}):
     * black, with no HUD or ring. The ring comes with the next video, if one comes.
     */
    public static Overlay keptDark() {
        return new Overlay(false, false, false, Hud.HIDDEN, false, false, "", null, 0, null,
                true, HudTracks.UNKNOWN, true, 0, null);
    }

    /**
     * The same, with the ring of MoonCast: a video ended or was taken back, or a following
     * video failed, before its first picture. The screen stays ready for what its sender sends next.
     */
    public static Overlay keptWaiting() {
        return keptDark().keptOver(true);
    }

    /**
     * The same as this, its ring shown, and black over the picture when {@code covered}: a
     * video that follows on the screen kept for it ({@link KeptScreen#onIt}).
     */
    Overlay keptOver(boolean covered) {
        return new Overlay(true, started, network, hud, paused, sound, played, length,
                thousandths, title, awake, tracks, covered, covered ? 0 : speed, heading);
    }

    /** Address-sound face for a clip, with no live claim before its duration is known. */
    Overlay asSound(long positionMs, long durationMs, boolean prepared, boolean paused) {
        return new Overlay(waiting || !prepared, started, network, Hud.FULL, paused, true,
                ScreenTimes.soundPlayed(positionMs, durationMs),
                !prepared ? "" : durationMs <= 0 ? null : ScreenTimes.soundLength(durationMs),
                thousandths, title, awake, tracks);
    }

    /** The same card waits between clips, without showing a pause left by the sender. */
    Overlay waitingForClip() { return waitingForClip(false); }

    Overlay waitingForClip(boolean paused) {
        return new Overlay(!paused, started, false, hud, paused, sound, played, length,
                thousandths, title, !paused, tracks);
    }

    /** Initial loading leaves a pause or an explicit control visible, with any old image covered. */
    Overlay beforePicture(boolean cover, boolean requestedHud) {
        boolean controls = paused || requestedHud;
        return new Overlay(controls ? waiting : true, controls && started, network,
                controls ? hud : Hud.HIDDEN, paused, sound, played, length,
                thousandths, title, awake, tracks, cover || covered, 0, heading);
    }

    Overlay withSpeed(float rate) {
        if (speed == rate) return this;
        return new Overlay(waiting, started, network, hud, paused, sound, played, length,
                thousandths, title, awake, tracks, covered, rate, heading);
    }

    Overlay withHeading(Heading words) {
        return new Overlay(waiting, started, network, hud, paused, sound, played, length,
                thousandths, title, awake, tracks, covered, speed, words);
    }

    /** A choice menu keeps the full HUD visible without changing playback or its timer. */
    public Overlay withTrackMenu() {
        if (sound || covered) return this;
        return new Overlay(waiting, started, network, Hud.FULL, paused, false, played, length,
                thousandths, title, awake, tracks, covered, speed, heading);
    }

    /** True for what has no end: a stream that is still being made. */
    public boolean live() { return length == null; }

    /**
     * How much of the HUD of the reference layout is up over a video: {@link Hud#HIDDEN} over a sound
     * without pictures, which never has it, and what {@link #hud} says over a video.
     */
    public Hud videoHudState() { return sound ? Hud.HIDDEN : hud; }

    /**
     * The title the full HUD shows, or null. The sign of a wait and the words that the
     * network is waited for stand in the middle of the screen, where a long title reaches:
     * the title gives way to them while they show, as the reference layout draws no title while its
     * video loads. The rest of the HUD stays as it was.
     */
    public String hudTitle() {
        if (waiting || network) return null;
        return heading != null && heading.title() != null ? heading.title() : title;
    }

    /** The channel on the line below the title, when the sender supplies it. */
    public String hudChannel() { return waiting || network || heading == null ? null : heading.channel(); }

    /**
     * The thin ring of a wait stands in a pill of glass in the middle: a video loads, or
     * waits before it ever played (state 21 of the design). A sound
     * without pictures says that it waits in its card ({@link SoundFace}), and the message
     * of a lost network takes the place of the ring.
     */
    public boolean waitInTheMiddle() { return waiting && !started && !network && !sound; }

    /**
     * The small thin ring of a wait stands in a dark disc at the bottom left: a video that
     * played waits for data, and its picture is not covered (state 26).
     */
    public boolean waitInTheCorner() { return waiting && started && !network && !sound; }

    /**
     * The message that the network is lost stands in glass at the bottom (state 27). A
     * sound without pictures says it in its card.
     */
    public boolean networkMessage() { return network && !sound; }

    @Override public boolean equals(Object other) {
        if (!(other instanceof Overlay)) return false;
        Overlay that = (Overlay) other;
        return waiting == that.waiting && started == that.started && network == that.network
                && hud == that.hud
                && paused == that.paused
                && sound == that.sound && thousandths == that.thousandths && played.equals(that.played)
                && Objects.equals(length, that.length) && Objects.equals(title, that.title)
                && Objects.equals(heading, that.heading)
                && awake == that.awake && tracks.equals(that.tracks)
                && covered == that.covered && speed == that.speed;
    }

    @Override public int hashCode() {
        return Objects.hash(waiting, started, network, hud, paused, sound, played, length,
                thousandths, title, awake, tracks, covered, speed, heading);
    }

    @Override public String toString() {
        return (covered ? "black over the picture, " : "")
                + (waiting ? started ? "waiting in its course " : "waiting to start " : "")
                + (network ? "without its network " : "")
                + (paused ? "paused " : "")
                + (hud == Hud.FULL ? "full HUD " : hud == Hud.MINIMAL ? "minimal HUD " : "")
                + (sound ? "sound " : "") + played + " of " + (length == null ? "a stream without end" : length)
                + (title == null ? "" : ", \"" + title + "\"")
                + (awake ? "" : ", the device left to sleep")
                + (tracks.equals(HudTracks.UNKNOWN) ? "" : ", " + tracks);
    }
}
