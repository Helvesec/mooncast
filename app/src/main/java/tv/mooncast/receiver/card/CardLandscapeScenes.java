package tv.mooncast.receiver.card;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Attached scenes share one pair of photographs, paused while none shows or prepares them.
 * Memory relief may release the hidden pair; returning scenes decode and fade it in again.
 */
final class CardLandscapeScenes<T> {
    interface Scheduler {
        void cancel(Runnable turn);
        void after(Runnable turn, long millis);
    }

    private record Scene(boolean shown, int width, int height, Runnable redraw) {}

    final CardLandscapeSequence<T> sequence;
    private final Map<Object, Scene> attached = new IdentityHashMap<>();
    private final Scheduler scheduler;
    private final Runnable turn = this::advance;

    CardLandscapeScenes(CardLandscapeSequence.Loader<T> loader, Consumer<T> release,
            LongSupplier clock, Scheduler scheduler) {
        this(loader, release, clock, () -> true, scheduler);
    }

    CardLandscapeScenes(CardLandscapeSequence.Loader<T> loader, Consumer<T> release,
            LongSupplier clock, BooleanSupplier motionEnabled, Scheduler scheduler) {
        this.scheduler = scheduler;
        sequence = new CardLandscapeSequence<>(loader, release, clock, motionEnabled, this::changed);
    }

    void show(Object owner, boolean shown, int width, int height, Runnable redraw) {
        Scene previous = attached.get(owner);
        if (previous != null && previous.shown == shown && previous.width == width
                && previous.height == height && previous.redraw == redraw) return;
        attached.put(owner, new Scene(shown, width, height, redraw));
        update();
    }

    void detach(Object owner) {
        attached.remove(owner);
        if (attached.isEmpty()) sequence.detach();
        update();
    }

    private void update() {
        // Decode for the largest visible screen. Views over that screen share its pixels.
        int targetWidth = 0;
        int targetHeight = 0;
        boolean shown = false;
        for (Scene scene : attached.values()) {
            if (!scene.shown) continue;
            shown = true;
            if ((long) scene.width * scene.height > (long) targetWidth * targetHeight) {
                targetWidth = scene.width;
                targetHeight = scene.height;
            }
        }
        sequence.show(shown, targetWidth, targetHeight);
        changed();
    }

    private void advance() {
        sequence.advance();
        changed();
    }

    private void changed() {
        scheduler.cancel(turn);
        long delay = sequence.delay();
        if (delay != CardLandscapeSequence.ASLEEP) scheduler.after(turn, delay);
        for (Scene scene : attached.values()) if (scene.shown) scene.redraw.run();
    }
}
