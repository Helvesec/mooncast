package tv.mooncast.receiver.music;

import java.util.ArrayList;
import java.util.List;
import tv.mooncast.receiver.media.MainThread;

/**
 * The one audio focus the receiver asks the device for, shared by all that it plays: the
 * sound of a session, and a video or a sound played from its address.
 *
 * <p>Android gives the focus to one asker at a time, and two parts of one app that ask
 * each for themselves take it from each other like two apps would. The sound of a
 * session ends its session when the focus is taken from it for good
 * ({@link SoundFocus}): a sender that mirrors its screen and then hands over a video
 * would have its session ended by its own video. So each part asks here. The device is
 * asked when the first of them wants the focus and given it back when the last has no
 * more use for it; all that hold a share hear when another app takes the focus and when
 * it comes back, and none hears of the others.
 *
 * <p>A sender that brings a screen in front has not yielded to the app still in front
 * while that screen opens. A permanent loss during that arrival is kept until the
 * screen comes, when the focus is asked for once more. A player with an early loading
 * screen completes its own arrival once prepared with a surface; a sound in a card
 * completes it when playback starts. Address playback has at most three seconds from
 * its play request. A session's three seconds start at its first focus request for
 * sound during the arrival, not its connection; gaps between tracks do not restart
 * them. At that deadline, or when the last share gives up its arrival, a permanent
 * loss still pending is delivered without taking focus back. A gain while the loss is protected clears that retained loss. Earlier
 * presentation keeps the ordinary loss rules, even when the viewer later leaves.
 *
 * <p>Used from the main thread only.
 */
public final class SharedFocus {
    /** Covers a short competing startup and the 1.5-second web hold, not a slow load. */
    private static final long ARRIVAL_LIMIT_MS = 3_000;
    /** One that plays, told what becomes of the focus it has a share of. */
    public interface Listener {
        /** Another app took the focus for good: every share is gone. */
        void onLost();

        /** The last share gave up its arrival while a permanent loss was still retained. */
        default void onAbandonedWithLoss() { onLost(); }

        /** Another app took the focus and will give it back. */
        void onLostForAMoment();

        void onRegained();

        /** A protected arrival lost focus and must wait silently for another grant. */
        default void onWaitingForFocus() {}

        /** The protected arrival renewed its focus without a transient pause. */
        default void onFocusReclaimed() {}

        /** An arrival could not take focus back and lost its share. */
        default void onRequestRefused() {}

        /** First presentation after the initial focus request was refused. */
        default void onArrivedAfterRefusal() {}

        /** The original arrival ended, after any retained permanent loss was delivered. */
        default void onArrivalEnded() {}
    }

    /** The share of one part of the receiver: the focus as that part asks for it. */
    public final class Part implements SoundFocus.Platform {
        private Listener listener;
        /** This playback has not reached its first presentation yet. */
        private boolean arriving;
        /** The window itself presents a session; a loading player's window does not. */
        private boolean arrivesWithWindow;
        /** A card can play now, but a temporary focus pause may still prevent its arrival. */
        private boolean playbackReady;
        private boolean refusedOnArrival;
        /** The deadline once the first sound or address play request has started it. */
        private long arrivalUntilMs;
        /** Rejects a dequeued callback belonging to an earlier arrival. */
        private long arrivalVersion;
        /** Null before a session's first sound and after the arrival ends. */
        private Runnable arrivalDeadline;

        private Part() {}

        /** Who hears what becomes of the focus while this share is held. */
        public void tell(Listener heard) { listener = heard; }

        @Override public void beginArrival() { begin(true); }

        @Override public void beginPlaybackArrival() { begin(false); }

        private void begin(boolean withWindow) {
            clearArrival();
            arriving = !inFront;
            arrivesWithWindow = withWindow;
            if (arriving && !withWindow) startArrivalDeadline();
        }

        private void startArrivalDeadline() {
            arrivalUntilMs = main.nowMs() + ARRIVAL_LIMIT_MS;
            long version = arrivalVersion;
            arrivalDeadline = () -> {
                if (version != arrivalVersion) return;
                long ended = clearArrival();
                settleLoss();
                tellArrivalEnded(ended);
            };
            main.postDelayed(arrivalDeadline, ARRIVAL_LIMIT_MS);
        }

        private boolean protectsArrival() {
            return arriving && (arrivalDeadline == null || main.nowMs() < arrivalUntilMs);
        }

        /** A delayed main-thread callback must not extend protection past its deadline. */
        private boolean expireIfDue() {
            if (!arriving || protectsArrival()) return false;
            long ended = clearArrival();
            settleLoss();
            tellArrivalEnded(ended);
            return true;
        }

        private long clearArrival() {
            arrivalVersion++;
            if (arrivalDeadline != null) main.removeCallbacks(arrivalDeadline);
            arrivalDeadline = null;
            arriving = false;
            playbackReady = false;
            refusedOnArrival = false;
            return arrivalVersion;
        }

        private void tellArrivalEnded(long version) {
            if (version == arrivalVersion && listener != null) listener.onArrivalEnded();
        }

        @Override public boolean awaitingArrival() {
            return !expireIfDue() && protectsArrival();
        }

        @Override public void readyToPlay(boolean ready) {
            if (expireIfDue()) return;
            playbackReady = arriving && ready;
            if (playbackReady && holding.contains(this)) reclaim();
        }

        @Override public void arrived() {
            if (expireIfDue() || !arriving) return;
            boolean retry = refusedOnArrival;
            long ended = clearArrival();
            if (holding.contains(this)) reclaim();
            tellArrived(ended, retry);
        }

        private void tellArrived(long version, boolean retry) {
            if (retry && version == arrivalVersion && listener != null) {
                listener.onArrivedAfterRefusal();
            }
            tellArrivalEnded(version);
        }

        @Override public void cancelArrival() {
            boolean ended = arriving;
            long version = clearArrival();
            settleLoss();
            if (ended) tellArrivalEnded(version);
        }

        @Override public boolean request() {
            if (arriving && arrivesWithWindow && arrivalDeadline == null) startArrivalDeadline();
            if (holding.contains(this)) return true;
            if (holding.isEmpty() && !askPlatform()) {
                refusedOnArrival = protectsArrival();
                return false;
            }
            refusedOnArrival = false;
            holding.add(this);
            return true;
        }

        @Override public boolean canPlaySound() {
            return platformHeld && !momentaryLoss && holding.contains(this);
        }

        @Override public void abandon() {
            playbackReady = false;
            if (!holding.remove(this)) return;
            if (holding.isEmpty()) {
                boolean lost = lostWhileArriving;
                boolean requested = platformRequested;
                platformRequested = false;
                platformHeld = false;
                lostWhileArriving = false;
                momentaryLoss = false;
                if (requested) platform.abandon();
                if (lost) {
                    clearArrival();
                    if (listener != null) listener.onAbandonedWithLoss();
                }
            } else {
                settleLoss();
            }
        }
    }

    private final SoundFocus.Platform platform;
    private final MainThread main;
    /** The parts whose request was accepted and that have not given it back. */
    private final List<Part> holding = new ArrayList<>();
    /** Arrivals can precede their first sound, and outlive a sound closed between tracks. */
    private final List<Part> parts = new ArrayList<>();
    private boolean inFront;
    /** The platform owns a request that we can cancel, including one still waiting for a grant. */
    private boolean platformRequested;
    private boolean platformHeld;
    private boolean lostWhileArriving;
    private boolean momentaryLoss;

    /**
     * @param platform the focus of the device, whose news must be passed to this
     * @param main the playback thread and monotonic clock for arrival deadlines
     */
    public SharedFocus(SoundFocus.Platform platform, MainThread main) {
        this.platform = platform;
        this.main = main;
    }

    public Part part() {
        Part part = new Part();
        parts.add(part);
        return part;
    }

    private boolean askPlatform() {
        platformRequested = platform.request();
        platformHeld = platformRequested && platform.canPlaySound();
        return platformRequested;
    }

    /** A playback window gained or lost focus. Leaving never begins another arrival. */
    public void screenInFront(boolean shown) {
        inFront = shown;
        if (!shown) return;
        boolean presented = false;
        List<Runnable> arrived = new ArrayList<>();
        for (Part part : parts) {
            if (!part.arriving || !part.arrivesWithWindow) continue;
            boolean timely = part.protectsArrival();
            boolean retry = timely && part.refusedOnArrival;
            presented |= timely && holding.contains(part);
            long version = part.clearArrival();
            arrived.add(() -> part.tellArrived(version, retry));
        }
        if (presented) reclaim();
        else settleLoss();
        for (Runnable tell : arrived) tell.run();
    }

    /** The device says that another app took the focus for good. */
    public void onLost() {
        platformRequested = false;
        platformHeld = false;
        if (awaitingPresentation()) {
            boolean newlyLost = !lostWhileArriving;
            lostWhileArriving = true;
            if (newlyLost) {
                for (Part part : new ArrayList<>(holding)) {
                    if (part.listener != null) part.listener.onWaitingForFocus();
                }
            }
            for (Part part : holding) {
                if (part.protectsArrival() && part.playbackReady) {
                    reclaim();
                    break;
                }
            }
            return;
        }
        lose();
    }

    /** Delivers a permanent loss once no arriving playback has a reason to reclaim it. */
    private void settleLoss() {
        if (lostWhileArriving && !awaitingPresentation()) lose();
    }

    private boolean awaitingPresentation() {
        for (Part part : holding) if (part.protectsArrival()) return true;
        return false;
    }

    private void lose() {
        lostWhileArriving = false;
        momentaryLoss = false;
        List<Part> held = new ArrayList<>(holding);
        // The device has taken its focus back already: nothing is left to give back.
        holding.clear();
        for (Part part : held) {
            part.playbackReady = false;
            if (part.listener != null) part.listener.onLost();
        }
    }

    /** Ready playback completes a pending focus request once, even when it is refused. */
    private void reclaim() {
        if (!lostWhileArriving || holding.isEmpty()) return;
        lostWhileArriving = false;
        if (askPlatform()) {
            if (platformHeld) {
                if (momentaryLoss) resume();
                else for (Part part : new ArrayList<>(holding)) {
                    if (part.listener != null) part.listener.onFocusReclaimed();
                }
            }
        } else {
            momentaryLoss = false;
            List<Part> refused = new ArrayList<>(holding);
            holding.clear();
            for (Part part : refused) {
                part.playbackReady = false;
                if (part.listener != null) part.listener.onRequestRefused();
            }
        }
    }

    /** The device says that another app took the focus and will give it back. */
    public void onLostForAMoment() {
        momentaryLoss = !holding.isEmpty();
        for (Part part : new ArrayList<>(holding)) {
            if (part.listener != null) part.listener.onLostForAMoment();
        }
    }

    /** The device says that the focus is back. */
    public void onRegained() {
        settleLoss();
        lostWhileArriving = false;
        platformHeld = !holding.isEmpty();
        platformRequested = platformHeld;
        resume();
    }

    private void resume() {
        momentaryLoss = false;
        for (Part part : new ArrayList<>(holding)) {
            if (part.listener != null) part.listener.onRegained();
        }
    }
}
