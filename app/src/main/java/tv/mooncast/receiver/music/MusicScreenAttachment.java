package tv.mooncast.receiver.music;

/** The identity of a requested music screen survives Android rebuilding its resources. */
final class MusicScreenAttachment {
    NowPlaying.Screen attached;
    /** The screen was asked for and has not attached yet. */
    boolean opening;
    /** Its device or another presentation covers the screen without leaving it. */
    boolean hidden;

    /** A departure reported to the old instance still belongs to its replacement. */
    private boolean leaveHint;
    /** Only the first opening of a new sender session may dismiss the screensaver. */
    private boolean firstRequest;
    /** An explicit app opening may wait for a sound already on its way. */
    private boolean homeRequested;
    /** Read synchronously by the Android host while a request is being delivered. */
    private boolean wakeRequested;
    private boolean rebuilding;
    private long serial;
    private long requestId;
    private boolean departureReported;

    long requestId() { return requestId; }
    boolean matches(long request) { return request != 0 && request == requestId; }
    void forgetRequest() { requestId = 0; }
    boolean leaveRequest(long request) {
        if (!matches(request) || departureReported) return false;
        departureReported = true;
        return true;
    }

    void newSession() { firstRequest = true; }
    void homeOpened(boolean requested) { homeRequested = requested; }
    void homeLeft() { homeRequested = false; }
    void automatic() { firstRequest = false; homeRequested = false; }
    boolean requested() { return firstRequest || homeRequested; }
    boolean wakeRequested() { return wakeRequested; }
    boolean freshOpening() { return opening && !rebuilding; }

    /** The wake permission belongs to this call, never to a later automatic return. */
    void request(MusicHost host, boolean requested) {
        requestId = ++serial;
        departureReported = false;
        opening = attached == null;
        rebuilding = false;
        automatic();
        wakeRequested = requested;
        try { host.openMusicScreen(); }
        finally { wakeRequested = false; }
    }

    /** Only an already requested or visible screen is protected from an older window's stop. */
    boolean returningInFront() { return opening || attached != null && !hidden; }

    boolean hide(NowPlaying.Screen screen, boolean leaving) {
        if (attached != screen) return true;
        if (leaving) return true;
        hidden = true;
        return false;
    }

    void seen(NowPlaying.Screen screen) { if (attached == screen) hidden = false; }

    void recreate(NowPlaying.Screen gone, boolean viewerLeft) {
        if (attached != gone) return;
        attached = null;
        opening = true;
        rebuilding = true;
        hidden = false;
        leaveHint = viewerLeft;
    }

    void attach(NowPlaying.Screen up) {
        opening = false;
        rebuilding = false;
        attached = up;
        hidden = false;
        boolean pending = leaveHint;
        leaveHint = false;
        if (pending) up.onPendingLeaveHint();
    }

    void cancelOpening() {
        opening = false;
        rebuilding = false;
        automatic();
        leaveHint = false;
    }
}
