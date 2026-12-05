package tv.mooncast.receiver;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * Opens the card of a failure for the service, and keeps its time on the main thread: the
 * host of its {@link FailureBoard}. It relays to the service when the card starts or stops
 * saying why.
 */
final class FailureCards implements FailureBoard.Host {
    private final Context context;
    private final Handler main;
    private final ReceiverLog log;
    private final OneCardAtATime cards;

    FailureCards(Context context, Handler main, ReceiverLog log, OneCardAtATime cards) {
        this.context = context;
        this.main = main;
        this.log = log;
        this.cards = cards;
    }

    /**
     * Opens the card, or brings it in front again. The screen of the video was in front a
     * moment ago: the system lets the card through from there even when the app may not
     * display over others.
     */
    @Override public void openCard() {
        try {
            context.startActivity(new Intent(context, FailureCardActivity.class)
                    .addFlags(ScreenLaunch.flags(FailureCardActivity.class)));
        } catch (RuntimeException refused) {
            log.warn("The card of a failure could not be opened", refused);
        }
    }

    @Override public boolean mayReopen() { return MusicDisplay.lit(context); }

    @Override public void onSays(boolean says) {
        cards.onFailure(says);
    }

    @Override public void after(long delayMs, Runnable task) {
        main.postDelayed(task, delayMs);
    }

    @Override public void cancel(Runnable task) {
        main.removeCallbacks(task);
    }
}
