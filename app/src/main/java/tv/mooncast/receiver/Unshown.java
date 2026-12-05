package tv.mooncast.receiver;

/**
 * What a sender brought up that could not be shown, as the viewer is told of it: by a
 * notification when it happens, and on the home screen until a screen of a session comes in
 * front, the viewer answers its card, or the app may display over other apps
 * ({@link ScreenWatch#unshown}).
 */
final class Unshown {
    /** What could not be shown. */
    enum What {
        /** The screen, the video, the photo or the music of a sender that gave its name. */
        SESSION_FROM,
        /** The same, of a sender that gave none. */
        SESSION,
        /** The code a sender asked for, which nobody could read. */
        CODE
    }

    /** What makes the next one show. */
    enum Remedy {
        /** Allowing the app to display over other apps, which its home screen leads to. */
        ALLOW,
        /** Opening the app before starting: this device cannot give that permission. */
        OPEN_FIRST
    }

    final What what;
    /** The name the sender gave; empty unless {@link What#SESSION_FROM}. */
    final String sender;
    final Remedy remedy;

    private Unshown(What what, String sender, Remedy remedy) {
        this.what = what;
        this.sender = sender;
        this.remedy = remedy;
    }

    /**
     * @param code whether it was the card of a pairing code; a sender that asks for a code
     *        has opened no session yet, and its name is not known
     * @param sender the name the sender of the session gave; null or empty when it gave
     *        none, or when what it handed over came outside a session
     * @param access how a screen can come in front on this device; not {@code GRANTED},
     *        with which nothing keeps a screen from coming
     */
    static Unshown of(boolean code, String sender, MirrorScreenAccess access) {
        Remedy remedy = access == MirrorScreenAccess.UNAVAILABLE ? Remedy.OPEN_FIRST
                : Remedy.ALLOW;
        if (code) return new Unshown(What.CODE, "", remedy);
        String name = sender == null ? "" : sender.trim();
        return new Unshown(name.isEmpty() ? What.SESSION : What.SESSION_FROM, name, remedy);
    }

    /** The screen state for the journal. The viewer-facing text reads {@link #sender}. */
    @Override public String toString() {
        return what + ", " + remedy;
    }
}
