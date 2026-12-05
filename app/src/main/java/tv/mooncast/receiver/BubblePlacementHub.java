package tv.mooncast.receiver;

import tv.mooncast.receiver.bubble.BubblePlacementRequests;
import tv.mooncast.receiver.card.BubbleRegion;

/** Main-thread lifetime of the launcher's one preference and the currently laid bubble. */
final class BubblePlacementHub {
    interface Home extends BubblePlacementRequests.Authority { String packageName(); }
    private static final long HOME_CHECK_MS = 500;
    private final Home home;
    private final String ownPackage;
    private final BubblePlacementRequests.Queue queue;
    private final BubblePlacementRequests requests;
    private final Runnable check = this::checkHome;
    private BubblePlacementRequests.Sink bubble;
    private boolean preferred;

    BubblePlacementHub(Home home, String ownPackage, BubblePlacementRequests.Queue queue,
            BubblePlacementRequests.Clock clock) {
        this.home = home;
        this.ownPackage = ownPackage;
        this.queue = queue;
        requests = new BubblePlacementRequests(home, queue, clock, this::changed);
    }

    BubblePlacementRequests requests() { return requests; }

    void attach(BubblePlacementRequests.Sink shown) {
        bubble = shown;
        requests.reapply();
    }

    void detach(BubblePlacementRequests.Sink removed) {
        if (bubble != removed) return;
        bubble = null;
        queue.remove(check);
    }

    void reapply() { requests.reapply(); }

    /** A launcher withdrawal or external window ends the placement preference. */
    void revoke() { requests.revoke(); }

    /** Existing accessibility events only revoke; seeing HOME never restores a stale request. */
    void windowSeen(String packageName) {
        if (!requests.hasPreference()) return;
        if (packageName == null || ownPackage.equals(packageName)
                || CardRemoteHearing.SYSTEM_UI.equals(packageName)) return;
        if (!packageName.equals(home.packageName())) revoke();
        else requests.refresh();
    }

    private void changed(BubbleRegion region) {
        preferred = region != null;
        queue.remove(check);
        if (preferred && bubble != null) queue.postDelayed(check, HOME_CHECK_MS);
        if (bubble != null) bubble.changed(region);
    }

    private void checkHome() {
        if (!preferred || bubble == null) return;
        requests.refresh();
        // A shown preference is checked even without accessibility or a new Binder call.
        // Attaching the next bubble revalidates an area retained while nothing was shown.
        if (preferred && bubble != null) queue.postDelayed(check, HOME_CHECK_MS);
    }
}
