package tv.mooncast.receiver;

import java.util.function.Consumer;
import java.util.function.BiConsumer;
import tv.mooncast.receiver.media.ViewerCommand;

/** The existing card controls, bound to a music clip played from its address. */
final class ClipCardOrders implements LaidCardRemote.Orders {
    private final Runnable open;
    private final BiConsumer<ViewerCommand, Long> player;
    private final Runnable hide;

    ClipCardOrders(Runnable open, Consumer<ViewerCommand> player, Runnable hide) {
        this(open, (order, heldMs) -> player.accept(order), hide);
    }

    ClipCardOrders(Runnable open, BiConsumer<ViewerCommand, Long> player, Runnable hide) {
        this.open = open;
        this.player = player;
        this.hide = hide;
    }

    @Override public void open() { open.run(); }

    @Override public void musicPlayPause() { player.accept(ViewerCommand.PLAY_PAUSE, 0L); }

    @Override public void musicMove(boolean forward, boolean held) {
        player.accept(forward ? ViewerCommand.FORWARD : ViewerCommand.BACK, 0L);
    }

    @Override public void clipOrder(ViewerCommand order) { player.accept(order, 0L); }

    @Override public void clipOrder(ViewerCommand order, long heldMs) {
        player.accept(order, heldMs);
    }

    @Override public void hide() { hide.run(); }
}
