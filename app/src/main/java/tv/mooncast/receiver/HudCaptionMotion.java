package tv.mooncast.receiver;

/** Captions share the controls' actual animated boundary, with no independent clock. */
final class HudCaptionMotion {
    interface Screen {
        float hudRoom();
        void showHud();
        void captionsMoved();
    }

    private final Screen screen;
    private float room;

    HudCaptionMotion(Screen screen) { this.screen = screen; }

    float room() { return room; }

    void show() {
        screen.showHud();
        hudMoved();
    }

    /** Invoked for every HUD frame, also on an interrupted move or disabled animations. */
    void hudMoved() {
        room = screen.hudRoom();
        screen.captionsMoved();
    }

    void clear() {
        room = 0;
        screen.captionsMoved();
    }
}
