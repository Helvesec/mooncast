package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Dialog;
import android.content.Context;
import android.os.Looper;
import android.view.ContextThemeWrapper;
import android.view.WindowManagerGlobal;
import android.widget.TextView;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import tv.mooncast.receiver.R;

/** Executes the public departure against Android's dialog and window manager. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, application = Application.class, qualifiers = "w960dp-h540dp-land-xhdpi")
public final class CardWindowDepartureTest {
    @Test public void aLauncherFrameHasNoOverlayWindowsWhenLeaveReturns() {
        leave(true);
    }

    @Test public void aMoonCastFrameKeepsItsWindowsUntilTheDepartureEnds() {
        leave(false);
    }

    private void leave(boolean launcherFrame) {
        Context context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(),
                R.style.ReceiverTheme);
        TextView content = new TextView(context);
        content.setText("Audio");
        content.setMinimumHeight(160);
        CardWindow card = CardWindow.overApps(context, content,
                new CardWindow.Look(20, 1, false, "Test card"));
        card.placeOverlay(new BubbleRegion(.1f, .1f, .5f, .5f,
                BubbleRegion.Shape.CARD, launcherFrame), 400);
        try {
            assertTrue(card.show());
            card.comeInAnew();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
            Dialog dialog = ShadowDialog.getLatestDialog();
            assertTrue(dialog.isShowing());
            assertTrue(dialog.getWindow().getAttributes().alpha > 0);
            assertEquals(2, WindowManagerGlobal.getInstance().getWindowViews().size());
            AtomicInteger completed = new AtomicInteger();
            card.leave(() -> {
                assertFalse(dialog.isShowing());
                assertTrue(WindowManagerGlobal.getInstance().getWindowViews().isEmpty());
                completed.incrementAndGet();
            });
            assertEquals(launcherFrame ? 1 : 0, completed.get());
            assertEquals(!launcherFrame, dialog.isShowing());
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
            assertEquals(1, completed.get());
            assertTrue(WindowManagerGlobal.getInstance().getWindowViews().isEmpty());
        } finally {
            card.close();
        }
    }
}
