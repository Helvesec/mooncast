package tv.mooncast.receiver;

import android.content.Context;
import android.content.Intent;
import android.view.View;

/**
 * Touching or clicking the card of the music that the service lays over other apps opens
 * MoonCast as its icon does, on every device. The screen of the
 * music comes in front again in place of the card ({@link MainActivity#onServiceConnected}),
 * and Home lays the card again. On a television a click comes from a mouse or a pointing
 * remote and reopens the full music screen. The arrows of the remote still go to the app
 * under the card: its window takes no key.
 *
 * <p>A music clip handed over directly uses the same touch to bring its picture back.
 * Other sounds handed over by address take no touch: leaving their screen ends them.
 */
final class CardTouch {
    private CardTouch() {}

    /** Has a touch or a click on {@code card} open the app. */
    static void wire(Context context, View card) {
        card.setOnClickListener(touched -> context.startActivity(launch(context)));
    }

    /** What the launcher asks for: the app, in its task as it was left. */
    static Intent launch(Context context) {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setClass(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
    }
}
