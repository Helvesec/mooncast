package tv.mooncast.receiver.media;

import java.util.function.BooleanSupplier;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** The media screen leaving, as chosen by its viewer or by the device. Main thread only. */
final class MediaDeparture {
    private final MediaScreens<MediaPresenter.Screen> screens;
    private final VideoShow videoShow;
    private final KeptScreen kept;
    private final MediaPresenter.Host host;
    private final ReceiverLog log;
    private final Runnable endForViewer;

    MediaDeparture(MediaScreens<MediaPresenter.Screen> screens, VideoShow videoShow,
            KeptScreen kept, MediaPresenter.Host host, ReceiverLog log, Runnable endForViewer) {
        this.screens = screens;
        this.videoShow = videoShow;
        this.kept = kept;
        this.host = host;
        this.log = log;
        this.endForViewer = endForViewer;
    }

    /**
     * A screen is gone. When the viewer left it, what it showed stops at once and the
     * receiver core is asked to end it, which tells the sender.
     */
    void detach(MediaPresenter.Screen gone, boolean viewerLeft) {
        detach(gone, viewerLeft, "left");
    }

    /** The same, the journal saying how the screen went ({@link ScreenStop#said}). */
    private void detach(MediaPresenter.Screen gone, boolean viewerLeft, String how) {
        if (!screens.detach(gone, viewerLeft)) return;
        log.info("The media screen was " + how + ": " + (videoShow.plays() ? "the video ends"
                : "the photo ends"));
        endForViewer.run();
    }

    /**
     * The screen is seen no longer, for {@code why}: what it showed ends, or stays for the
     * device to give the screen back ({@link #onScreenTaken}). The session that what was
     * shown covers is left first when nobody looks at either
     * ({@link ScreenStop#leavesTheSessionUnder}): what the core says next of what covered
     * it then finds the session gone, and brings no screen back in front of where the
     * viewer went.
     *
     * <p>The session may instead stay, the video of its sender over its music being a clip
     * of the track: the video then plays on for its sound, without its screen
     * ({@link VideoShow#playOnUnseen}).
     *
     * @param closing Android says that the screen is closing
     * @param leaveTheSessionUnder leaves the session under what was shown; true when the
     *        session stays instead, and what was shown is to play on for its music
     * @return true when what was shown stays, and the screen must not close
     */
    boolean onScreenStopped(MediaPresenter.Screen gone, ScreenStop why, boolean closing,
            BooleanSupplier leaveTheSessionUnder) {
        if (kept.on()) {
            leaveKeptScreen(gone, why, closing, leaveTheSessionUnder);
            return false;
        }
        boolean asMusic = why.leavesTheSessionUnder(closing, videoShow.staysWhenTaken())
                && leaveTheSessionUnder.getAsBoolean();
        if (why == ScreenStop.DEVICE_TOOK_IT) return onScreenTaken(gone);
        if ((asMusic || why == ScreenStop.VIEWER_LEFT && videoShow.directMusicClip())
                && videoShow.playOnUnseen()) {
            log.info("The media screen was " + why.said(closing) + ": the video plays on for"
                    + " its sound, without its screen");
            return false;
        }
        detach(gone, why == ScreenStop.VIEWER_LEFT, why.said(closing));
        return false;
    }

    void leaveKeptScreen(MediaPresenter.Screen gone, ScreenStop why, boolean closing,
            BooleanSupplier leaveTheSessionUnder) {
        boolean keepSound = kept.on() && why == ScreenStop.VIEWER_LEFT && videoShow.leftKeptScreen();
        kept.leave(gone, why, closing, leaveTheSessionUnder, keepSound);
    }

    /**
     * The device took the screen, to sleep or to show its screen saver. A paused video
     * stays, paused for its sender: it is on its screen again when the device gives it
     * back, and asks for one when it is told to go on ({@link VideoShow#layOver}). Anything else
     * ends as when the viewer left: a video would play on unseen.
     *
     * @return true when the video stays, and the screen must not close
     */
    boolean onScreenTaken(MediaPresenter.Screen gone) {
        if (!videoShow.staysWhenTaken()) {
            detach(gone, true, ScreenStop.DEVICE_TOOK_IT.said(false));
            return false;
        }
        if (!screens.takenByDevice(gone)) return false;
        log.info("The device took the media screen: the paused video stays for its return");
        host.onScreenTakenByDevice(true);
        return true;
    }
}
