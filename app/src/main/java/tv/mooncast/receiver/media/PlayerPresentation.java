package tv.mooncast.receiver.media;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Reports readiness and consumes the first presentation once, even through focus callbacks. */
final class PlayerPresentation {
    private final PlayerProgress progress;
    private final BooleanSupplier released;
    private final BooleanSupplier soundPresented;
    private Consumer<Boolean> readyToPlay;
    private Runnable presented;

    PlayerPresentation(PlayerProgress progress, BooleanSupplier released,
            BooleanSupplier soundPresented) {
        this.progress = progress;
        this.released = released;
        this.soundPresented = soundPresented;
    }

    void whenReadyToPlay(Consumer<Boolean> ready) { readyToPlay = ready; }

    void whenPresented(Runnable shown) { presented = shown; }

    void presented() {
        if (released.getAsBoolean() || presented == null) return;
        Runnable shown = presented;
        presented = null;
        shown.run();
    }

    void afterApply() {
        if (!released.getAsBoolean() && readyToPlay != null) {
            readyToPlay.accept(soundPresented.getAsBoolean() && progress.readyToPresentSound());
        }
        // Read again: readiness can restore the focus and reenter the player.
        if (!released.getAsBoolean() && soundPresented.getAsBoolean()
                && progress.readyToPresentSound() && !progress.pausedForFocus()) presented();
    }
}
