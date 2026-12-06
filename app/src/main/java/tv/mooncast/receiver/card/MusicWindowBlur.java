package tv.mooncast.receiver.card;

import java.util.function.Consumer;

/** One bubble keeps its window while the system enables or withdraws background blur. */
public final class MusicWindowBlur {
    public interface Platform {
        boolean enabled();
        void radius(int pixels);
        void follow(Consumer<Boolean> listener);
        void unfollow(Consumer<Boolean> listener);
    }

    private final Platform platform;
    private final Consumer<Boolean> surface;
    private final int radius;
    private boolean started;
    private boolean closed;
    private boolean listening;
    private boolean drawFrame = true;
    private boolean available;
    private final Consumer<Boolean> listener = enabled -> {
        if (listening) changed(enabled);
    };

    public MusicWindowBlur(Platform platform, Consumer<Boolean> surface, int radius) {
        this.platform = platform;
        this.surface = surface;
        this.radius = Math.max(0, radius);
    }

    /** A visual target scaled from a 1080p screen; the compositor chooses its blur kernel. */
    public static int radiusAt(int screenWidth) {
        return Math.max(0, Math.round(45 * screenWidth / 1920f));
    }

    /** Called before the window's first visible frame; a missing API keeps the smoked fill. */
    public void open() {
        if (started || closed) return;
        started = true;
        if (platform == null) { surface.accept(false); return; }
        try {
            changed(platform.enabled());
            listening = true;
            platform.follow(listener);
        } catch (RuntimeException unavailable) {
            unfollow();
            changed(false);
        }
    }

    private void changed(Boolean enabled) {
        if (closed) return;
        available = Boolean.TRUE.equals(enabled);
        apply();
    }

    /** A delegated frame keeps listening so its own blur can return when requested. */
    void drawFrame(boolean draw) {
        if (drawFrame == draw) return;
        drawFrame = draw;
        if (started && !closed && platform != null) apply();
    }

    private void apply() {
        boolean blurred = drawFrame && available && radius > 0;
        try {
            platform.radius(blurred ? radius : 0);
        } catch (RuntimeException unavailable) {
            blurred = false;
            try { platform.radius(0); } catch (RuntimeException ignored) { }
        }
        surface.accept(blurred);
    }

    /** The listener is removed exactly once; callbacks already queued are harmless. */
    public void close() {
        if (closed) return;
        closed = true;
        unfollow();
        if (platform != null) {
            try { platform.radius(0); } catch (RuntimeException ignored) { }
        }
    }

    private void unfollow() {
        if (!listening) return;
        listening = false;
        try { platform.unfollow(listener); } catch (RuntimeException ignored) { }
    }
}
