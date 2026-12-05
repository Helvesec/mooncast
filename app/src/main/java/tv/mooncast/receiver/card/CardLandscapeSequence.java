package tv.mooncast.receiver.card;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.ToLongFunction;

/**
 * One current photograph and, during a dissolve, the one it replaces. A decoder reserves
 * the second place until its reply arrives, even when the scene is hidden or resized.
 * Every method and completion runs on the UI thread; only the decoder does work elsewhere.
 */
final class CardLandscapeSequence<T> {
    static final long INTERVAL_MILLIS = 30_000;
    static final long FADE_MILLIS = 1_100;
    static final long ASLEEP = Long.MAX_VALUE;

    interface Loader<T> {
        void load(CardLandscape photo, int width, int height, Consumer<T> completed);
    }

    private final Loader<T> loader;
    private final Consumer<T> release;
    private final LongSupplier clock;
    private final BooleanSupplier motionEnabled;
    private final Runnable changed;
    private boolean active;
    private boolean loading;
    private boolean prepared;
    private boolean fading;
    private boolean paused;
    private long pausedAt;
    private int width;
    private int height;
    private int loadedWidth;
    private int loadedHeight;
    private int generation;
    private CardLandscape photo = CardLandscape.LAKE;
    private CardLandscape departingPhoto;
    private T current;
    private T departing;
    private long shownAt;
    private long nextAt;

    CardLandscapeSequence(Loader<T> loader, Consumer<T> release, LongSupplier clock,
            Runnable changed) {
        this(loader, release, clock, () -> true, changed);
    }

    CardLandscapeSequence(Loader<T> loader, Consumer<T> release, LongSupplier clock,
            BooleanSupplier motionEnabled, Runnable changed) {
        this.loader = loader;
        this.release = release;
        this.clock = clock;
        this.motionEnabled = motionEnabled;
        this.changed = changed;
    }

    void show(boolean visible, int width, int height) {
        if (active != visible || this.width != width || this.height != height) generation++;
        long now = clock.getAsLong();
        if (active && !visible) {
            paused = true;
            pausedAt = now;
        } else if (!active && visible && paused) {
            shownAt += now - pausedAt;
            nextAt += now - pausedAt;
            paused = false;
        }
        active = visible;
        this.width = width;
        this.height = height;
        if (active && (loadedWidth != width || loadedHeight != height)) {
            // A resize needs a new decode: the outgoing picture must leave its place first.
            settle();
        }
        advance();
    }

    /** The final attached scene has gone; an outstanding reply still owns its reservation. */
    void detach() {
        generation++;
        active = false;
        paused = false;
        settle();
        if (current != null) release.accept(current);
        current = null;
        prepared = false;
        nextAt = 0;
    }

    /** Hidden scenes can decode again; a visible photograph never vanishes on a trim. */
    long forgetUnseen(ToLongFunction<T> bytes) {
        if (active) return 0;
        long released = (current == null ? 0 : bytes.applyAsLong(current))
                + (departing == null ? 0 : bytes.applyAsLong(departing));
        detach();
        return released;
    }

    void advance() {
        if (!active) return;
        long now = clock.getAsLong();
        if (fading && (!motionEnabled.getAsBoolean()
                || now - shownAt >= FADE_MILLIS)) settle();
        if (!active || loading || width <= 0 || height <= 0 || fading) return;
        boolean resize = current != null && (loadedWidth != width || loadedHeight != height);
        if (!resize && now < nextAt) return;
        CardLandscape wanted = current == null || resize ? photo : photo.next();
        int asked = generation;
        int targetWidth = width;
        int targetHeight = height;
        loading = true;
        loader.load(wanted, targetWidth, targetHeight,
                image -> loaded(asked, wanted, targetWidth, targetHeight, image));
    }

    private void loaded(int asked, CardLandscape wanted, int targetWidth, int targetHeight,
            T image) {
        loading = false;
        if (!active || asked != generation) {
            if (image != null) release.accept(image);
            advance();
        } else if (image == null) {
            prepared = true;
            // A damaged asset does not spin the decoder or take away the last good picture.
            nextAt = clock.getAsLong() + INTERVAL_MILLIS;
        } else {
            prepared = true;
            fading = true;
            departing = current;
            departingPhoto = photo;
            current = image;
            photo = wanted;
            loadedWidth = targetWidth;
            loadedHeight = targetHeight;
            shownAt = clock.getAsLong();
            nextAt = shownAt + INTERVAL_MILLIS;
            if (!motionEnabled.getAsBoolean()) settle();
        }
        changed.run();
    }

    private void settle() {
        fading = false;
        if (departing != null) release.accept(departing);
        departing = null;
        departingPhoto = null;
    }

    /** A failed first decode is settled too; its next attempt follows the normal cadence. */
    boolean ready() { return prepared; }

    T current() { return current; }
    T departing() { return departing; }

    float reveal() {
        if (!fading || !motionEnabled.getAsBoolean()) return 1;
        float fraction = ((paused ? pausedAt : clock.getAsLong()) - shownAt) / (float) FADE_MILLIS;
        return CardCurve.FAST_OUT_SLOW_IN.at(fraction);
    }

    /** A first picture has no previous credit to keep visible while it arrives. */
    float creditReveal() { return current == null ? 0 : departing == null ? reveal() : 1; }

    /** The credit of the dominant picture; no credit precedes the decoded image. */
    String credit() {
        if (current == null) return "";
        return (departing != null && reveal() < .5f ? departingPhoto : photo).credit;
    }

    long delay() {
        if (!active || loading || width <= 0 || height <= 0) return ASLEEP;
        if (fading) return Math.max(1,
                Math.min(33, FADE_MILLIS - (clock.getAsLong() - shownAt)));
        return Math.max(1, nextAt - clock.getAsLong());
    }
}
