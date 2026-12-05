package tv.mooncast.receiver.music;

import java.util.function.Consumer;

/** Keeps the two progress candidates and the extra predecessor a BUSY can restore. */
final class BarAimHistory {
    private BarAimHistory() { }

    static void prune(BarAimOrder last, BarAimOrder inFlight, Consumer<BarAimOrder> superseded) {
        int reachable = last == inFlight ? 3 : 2;
        BarAimOrder parent = null;
        int depth = 0;
        for (BarAimOrder order = last; order != null; ) {
            BarAimOrder next = order.previous;
            if (depth >= reachable && order.paused && !order.confirmed && !order.expired)
                superseded.accept(order);
            if (depth >= reachable && (order.confirmed || order.expired)) parent.previous = next;
            else parent = order;
            depth++;
            order = next;
        }
    }
}
