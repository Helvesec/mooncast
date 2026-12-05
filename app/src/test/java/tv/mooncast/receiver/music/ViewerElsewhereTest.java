package tv.mooncast.receiver.music;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class ViewerElsewhereTest {
    private final ViewerElsewhere viewer = new ViewerElsewhere();

    /** A television that goes to sleep says nothing of its viewer. */
    @Test public void aViewerTheSystemSaidNothingOfWentNowhere() {
        assertFalse(viewer.wentElsewhere());
        viewer.onBeforeViewer();
        assertFalse(viewer.wentElsewhere());
    }

    /** As Home does: the screen is hidden next. */
    @Test public void aViewerWhoBringsSomethingElseToTheFrontWentElsewhere() {
        viewer.onBeforeViewer();
        viewer.onLeaveHint();
        assertTrue(viewer.wentElsewhere());
    }

    /** What came only covered the screen and went again: the viewer is before it. */
    @Test public void whatTheSystemSaidCountsNoLongerOnceTheScreenIsInFrontAgain() {
        viewer.onLeaveHint();
        viewer.onBeforeViewer();
        assertFalse(viewer.wentElsewhere());
    }

    @Test public void itCountsAgainTheNextTimeItIsSaid() {
        viewer.onLeaveHint();
        viewer.onBeforeViewer();
        viewer.onLeaveHint();
        assertTrue(viewer.wentElsewhere());
    }
}
