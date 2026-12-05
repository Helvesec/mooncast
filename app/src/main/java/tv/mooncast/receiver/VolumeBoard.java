package tv.mooncast.receiver;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.volume.VolumeFace;
import tv.mooncast.receiver.volume.VolumeNotice;
import tv.mooncast.receiver.volume.VolumeShown;

/**
 * Between the rule of {@link VolumeNotice} and what draws the volume a sender sets: each
 * face that reads it is told what to show at each change, and nothing once the time of the
 * last change is over. Nothing here wakes the device or opens a screen: a level shown while
 * no face reads it simply goes at its hour.
 *
 * <p>Used from the main thread only, the one {@link WhileInFront.Timer} runs its tasks on.
 */
final class VolumeBoard {
    private final VolumeNotice notice = new VolumeNotice();
    private final WhileInFront.Timer timer;
    private final LongSupplier clockMs;
    private final ReceiverLog log;
    private final List<VolumeFace> faces = new ArrayList<>();
    private final Runnable expire = this::expire;
    /** What the faces were told last; null for nothing. */
    private VolumeShown told;

    VolumeBoard(WhileInFront.Timer timer, LongSupplier clockMs, ReceiverLog log) {
        this.timer = timer;
        this.clockMs = clockMs;
        this.log = log;
    }

    /** A session opens, or takes over from another. */
    void onSessionOpened() {
        notice.opened(clockMs.getAsLong());
        follow();
    }

    void onSessionClosed() {
        notice.closed();
        follow();
    }

    /**
     * The sender set the volume of its session.
     *
     * @param heard the sound of the session is heard on this device
     * @param video the number of the video that plays now, 0 for none
     */
    void onSessionVolume(double decibels, boolean heard, int video) {
        long now = clockMs.getAsLong();
        shownAnew(notice.session(decibels, heard, video, now), now);
    }

    /** The video numbered {@code video} follows the volume its sender set on its session. */
    void onVideoVolume(int video) {
        long now = clockMs.getAsLong();
        shownAnew(notice.video(video, now), now);
    }

    /** The card of a pairing code or of a failure is up, or no longer. */
    void onOtherCard(boolean up) {
        notice.otherCard(up);
        follow();
    }

    /** {@code face} reads the volume from now on, and is told at once what is shown, or null. */
    void read(VolumeFace face) {
        follow();
        if (!faces.contains(face)) faces.add(face);
        face.onVolume(told);
    }

    void leave(VolumeFace face) {
        faces.remove(face);
    }

    private void shownAnew(boolean shown, long nowMs) {
        if (shown) {
            VolumeShown level = notice.at(nowMs);
            log.info("Volume shown: " + level);
            timer.cancel(expire);
            timer.after(VolumeNotice.SHOWN_MS, expire);
        }
        follow();
    }

    /** The time of the last change is over, unless the clock says it is not yet. */
    private void expire() {
        follow();
        if (told != null) {
            timer.after(Math.max(1, notice.endsAtMs() - clockMs.getAsLong()), expire);
        }
    }

    /** Tells each face what is shown now, when it is not what they were told last. */
    private void follow() {
        VolumeShown now = notice.at(clockMs.getAsLong());
        if (now == null) timer.cancel(expire);
        if (Objects.equals(now, told)) return;
        told = now;
        for (VolumeFace face : new ArrayList<>(faces)) face.onVolume(now);
    }
}
