package tv.mooncast.receiver;

import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import tv.mooncast.receiver.protocol.PairingCodeListener;

/**
 * What hears that a sender asked for a pairing code, or that its code has served, on a thread
 * of the receiver core; the board hears it on the main thread, while the service has not
 * ended. A code the board did not show already opens its screen, over whatever is in front.
 * The code is never written in the log.
 */
final class CodesAsked implements PairingCodeListener {
    private final Executor main;
    private final BooleanSupplier ended;
    private final PairingCodeBoard codes;
    private final ScreensUnderCard.Door door;

    /**
     * @param main runs what it is given on the main thread, later
     * @param ended whether the service has ended, read on the main thread
     * @param door what opens the screen of the code
     */
    CodesAsked(Executor main, BooleanSupplier ended, PairingCodeBoard codes,
            ScreensUnderCard.Door door) {
        this.main = main;
        this.ended = ended;
        this.codes = codes;
        this.door = door;
    }

    @Override public void onCodeShown(String code) {
        main.execute(() -> {
            if (ended.getAsBoolean()) return;
            if (codes.show(code)) door.open(PairingCodeActivity.class, "pairing code");
        });
    }

    @Override public void onCodeHidden() {
        main.execute(codes::hide);
    }
}
