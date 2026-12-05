package tv.mooncast.receiver;

/**
 * What a card of MoonCast lies on, one rule for all of them (the full-screen card rule).
 * Where the app may display over other apps, a card lies over whatever is on screen and
 * MoonCast draws nothing else but it, and the veil of a code. Where it may not, MoonCast can
 * show a card only while it is itself in front, and draws its own scene under it.
 *
 * <p>The screen of the music always lies on the scene, and the card of the music and that of
 * a sound, laid by the service over the other apps, only where the app may: neither asks this
 * rule.
 */
enum CardGround {
    /** Whatever is on screen, the launcher or another app: MoonCast draws the card alone. */
    OVER_SCREEN,
    /** The scene of MoonCast: its landscape, its name and its clock (card/CardScene). */
    SCENE;

    /** The cards that lie on one or the other. */
    enum Card {
        /** The card of the home screen, which the viewer opens. */
        HOME,
        /** The card of a pairing code, which a sender brings up. */
        CODE,
        /** The card that says why a video failed, which a sender brings up. */
        FAILURE
    }

    /**
     * What {@code card} lies on with {@code access} on a device of {@code kind}. A code and a
     * failure come from a sender, over what is there: over the screen wherever the app may
     * display over other apps. The home card lies over the screen only on a television: on a
     * device held in hand the receiver lives only while the app is open, and the home card
     * always has its scene.
     */
    static CardGround of(Card card, MirrorScreenAccess access, DeviceKind kind) {
        if (access != MirrorScreenAccess.GRANTED) return SCENE;
        return card == Card.HOME && kind != DeviceKind.TELEVISION ? SCENE : OVER_SCREEN;
    }
}
