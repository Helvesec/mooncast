package tv.mooncast.receiver.card;

import static org.junit.Assert.*;

import android.content.Context;
import java.lang.reflect.Method;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;

/** The home window's new words are measured before its returning entrance is allowed to run. */
public final class CardPreparedEntryTest {
    @Test public void aReturningCardHasItsNewBoundsBeforeItBecomesVisible() throws Exception {
        for (int height : new int[] {330, 780}) {
            Rig r = new Rig();
            r.onEntry(() -> {
                assertEquals(height, r.measured());
                assertEquals("the committed layout precedes opacity", height, r.laid());
                assertEquals(CardLayers.middleY(1080, height, 200) + 8, r.y());
                assertEquals(0, r.alpha(), 0);
            });
            r.enter(() -> {
                assertEquals("old pixels are hidden before they are replaced", 0, r.alpha(), 0);
                r.natural(height);
            });
            assertEquals(0, r.entries());
            r.draw();
            assertEquals(0, r.entries());
            r.commit();
            assertEquals(1, r.entries());
            assertEquals(height, r.measured());
            assertEquals("preparation leaves no size pinned through later changes", -1,
                    r.field("pinned"));
        }
    }

    @Test public void preparingAgainUsesTheNewScreenAndDoesNotRetainThePreviousHeight()
            throws Exception {
        Rig r = new Rig();
        r.enter(() -> r.natural(330));
        r.draw();
        r.commit();
        r.enter(() -> r.natural(900));
        assertEquals(1, r.entries());
        r.screen(720); // Insets/layout arrive after enter was requested.
        r.draw();
        assertEquals(1, r.entries());
        r.commit();
        assertEquals(466, r.measured()); // 720 minus the safe top and bottom.
        assertEquals(2, r.entries());
    }

    @Test public void anotherCoverCancelsThePendingEntryBeforeTheHostDraws() throws Exception {
        Rig r = new Rig();
        r.enter(() -> fail("a covered card cannot repaint or enter"));
        r.type.getMethod("stepAside").invoke(r.card);
        r.draw();
        assertEquals(0, r.entries());
        r.enter(() -> r.natural(330));
        r.draw();
        r.commit();
        assertEquals(1, r.entries());
    }

    @Test public void aHiddenDialogIsShownAfterPaintingAndBeforeRestoringItsFocusedButton()
            throws Exception {
        Rig r = new Rig();
        r.hideLife();
        boolean[] painted = {false};
        r.enter(() -> { r.natural(330); painted[0] = true; }, () -> {
            assertTrue(painted[0]);
            assertTrue(r.shown());
            assertEquals(0, r.entries());
        });
        r.draw();
        assertEquals(0, r.entries());
        r.commit();
        assertEquals(1, r.entries());
    }

    @Test public void anOldCommittedFrameCannotEnterWhileTheNextContentIsBeingPrepared()
            throws Exception {
        Rig r = new Rig();
        r.enter(() -> r.natural(330)); r.draw();
        Object observer = r.root.getClass().getField("observer").get(r.root);
        Runnable oldCommit = (Runnable) observer.getClass().getField("committed").get(observer);
        r.enter(() -> r.natural(780));
        oldCommit.run();
        assertEquals(0, r.entries());
        r.draw(); r.commit();
        assertEquals(1, r.entries());
        assertEquals(780, r.laid());
    }

    @Test public void aClosedCardDoesNotRegisterAnotherPreparedEntrance() throws Exception {
        Rig r = new Rig();
        Method close = r.lifetime.getClass().getDeclaredMethod("close");
        close.setAccessible(true); close.invoke(r.lifetime);
        r.enter(() -> fail("closed content cannot be prepared"));
        r.draw();
        assertEquals(0, r.entries());
        assertEquals(1, r.alpha(), 0);
    }

    @Test public void aDepartingCardKeepsItsGlassBoundsAcrossHostLayoutChanges() throws Exception {
        Rig r = new Rig();
        r.enter(() -> r.natural(780));
        r.draw(); r.commit();
        int y = r.y();
        r.type.getMethod("holdSize").invoke(r.card);
        r.type.getMethod("stepAside").invoke(r.card);
        r.screen(1120);
        r.natural(900);
        r.measure(1120);
        r.place();
        assertEquals(780, r.measured());
        assertEquals("the glass does not rise as the code changes the screen", y, r.y());
    }

    @Test public void returningReleasesDepartureBoundsBeforeTheNextLayout() throws Exception {
        Rig r = new Rig();
        r.enter(() -> r.natural(780));
        r.draw(); r.commit();
        r.type.getMethod("holdSize").invoke(r.card);
        r.type.getMethod("stepAside").invoke(r.card);
        r.screen(720);
        r.enter(() -> r.natural(900));
        r.draw(); r.commit();
        assertEquals(466, r.measured());
        assertEquals(-1, r.field("pinned"));
        // Ordinary later content changes and rotations are not frozen by a previous cover.
        r.screen(1080); r.natural(330); r.measure(1080); r.place();
        assertEquals(330, r.measured());
    }

    private static final class Rig {
        final AndroidBoundaries loader = new AndroidBoundaries(name ->
                name.startsWith(CardWindow.class.getName()) || name.equals(CardHolder.class.getName())
                || name.startsWith(CardLife.class.getName())
                || name.startsWith(CardSizeChange.class.getName())
                || name.equals(CardPreparedEntry.class.getName()))
                .replace("android.view.View", RecordedView.class)
                .replace("android.view.View$MeasureSpec", CardHolderTest.Specs.class)
                .replace("android.widget.FrameLayout", RecordedFrame.class)
                .replace("android.view.Window", Window.class)
                .replace("android.view.WindowManager$LayoutParams", Params.class)
                .replace("android.content.res.Resources", Resources.class)
                .replace("android.view.ViewTreeObserver", Observer.class)
                .replace(CardShade.class.getName(), Shade.class)
                .replace(CardDialog.class.getName(), Dialog.class)
                .replace(CardSizeChange.class.getName(), Resize.class)
                .replace(CardMotion.class.getName(), Motion.class);
        final Object card, holder, params, child, shade, motion, root, lifetime, dialog;
        final Class<?> type, view;
        int beforeLayout;
        Rig() throws Exception {
            type = loader.loadClass(CardWindow.class.getName());
            card = AndroidBoundaries.allocate(type);
            var make = loader.loadClass(CardHolder.class.getName())
                    .getDeclaredConstructor(Context.class, float.class);
            make.setAccessible(true);
            holder = make.newInstance(null, 1f);
            child = loader.loadClass("android.widget.FrameLayout").getField("child").get(holder);
            view = loader.loadClass("android.view.View");
            params = AndroidBoundaries.allocate(
                    loader.loadClass("android.view.WindowManager$LayoutParams"));
            params.getClass().getField("width").setInt(params, 810);
            params.getClass().getField("alpha").setFloat(params, 1);
            Object window = loader.loadClass("android.view.Window").getConstructor().newInstance();
            root = window.getClass().getField("root").get(window);
            window.getClass().getField("params").set(window, params);
            shade = loader.loadClass(CardShade.class.getName()).getConstructor().newInstance();
            motion = loader.loadClass(CardMotion.class.getName()).getConstructor().newInstance();
            var life = loader.loadClass(CardLife.class.getName()).getDeclaredConstructor();
            life.setAccessible(true);
            lifetime = life.newInstance();
            dialog = loader.loadClass(CardDialog.class.getName()).getConstructor().newInstance();
            AndroidBoundaries.field(card, "dialog", dialog);
            Method laid = lifetime.getClass().getDeclaredMethod("laid");
            laid.setAccessible(true);
            laid.invoke(lifetime);
            AndroidBoundaries.field(card, "life", lifetime);
            AndroidBoundaries.field(card, "host", CardLayers.Host.ACTIVITY);
            AndroidBoundaries.field(card, "holder", holder);
            AndroidBoundaries.field(card, "window", window);
            AndroidBoundaries.field(card, "shade", shade);
            var entry = loader.loadClass(CardPreparedEntry.class.getName())
                    .getDeclaredConstructor(view);
            entry.setAccessible(true);
            AndroidBoundaries.field(card, "preparedEntry", entry.newInstance(shade));
            AndroidBoundaries.field(card, "motion", motion);
            AndroidBoundaries.field(card, "resources", loader.loadClass(
                    "android.content.res.Resources").getConstructor().newInstance());
            Object resize = loader.loadClass(CardSizeChange.class.getName())
                    .getConstructor().newInstance();
            resize.getClass().getField("release").set(resize, (Runnable) () -> {
                try {
                    Method release = holder.getClass().getDeclaredMethod("release");
                    release.setAccessible(true); release.invoke(holder);
                } catch (ReflectiveOperationException bad) { throw new AssertionError(bad); }
            });
            AndroidBoundaries.field(card, "sizeChange", resize);
            AndroidBoundaries.field(card, "roomAbove", 200);
            AndroidBoundaries.field(card, "roomBelow", 54);
        }
        void enter(Runnable prepare) throws Exception { enter(prepare, () -> { }); }
        void enter(Runnable prepare, Runnable shown) throws Exception {
            beforeLayout = laid();
            type.getMethod("comeInPrepared", Runnable.class, Runnable.class)
                    .invoke(card, prepare, shown);
        }
        void hideLife() throws Exception {
            Method hide = lifetime.getClass().getDeclaredMethod("hide");
            hide.setAccessible(true);
            hide.invoke(lifetime);
        }
        boolean shown() {
            try { return dialog.getClass().getField("visible").getBoolean(dialog); }
            catch (ReflectiveOperationException bad) { throw new AssertionError(bad); }
        }
        void draw() throws Exception {
            Object observer = shade.getClass().getField("observer").get(shade);
            observer.getClass().getMethod("draw").invoke(observer);
        }
        void commit() throws Exception {
            assertEquals("measure does not lay out an Android view", beforeLayout, laid());
            view.getField("height").setInt(holder, measured());
            place();
            Object observer = root.getClass().getField("observer").get(root);
            observer.getClass().getMethod("commit").invoke(observer);
        }
        void place() throws Exception {
            Method placed = type.getDeclaredMethod("placed");
            placed.setAccessible(true); placed.invoke(card);
        }
        void measure(int screen) throws Exception {
            Method prepare = holder.getClass().getDeclaredMethod("prepare", int.class, int.class);
            prepare.setAccessible(true); prepare.invoke(holder, 810, screen - 254);
        }
        void natural(int height) {
            try { view.getField("wanted").setInt(child, height); }
            catch (ReflectiveOperationException bad) { throw new AssertionError(bad); }
        }
        void screen(int height) throws Exception {
            shade.getClass().getField("height").set(shade, height);
        }
        void onEntry(Runnable check) throws Exception {
            motion.getClass().getField("check").set(motion, check);
        }
        int measured() { return number(view, holder, "measuredHeight"); }
        int laid() { return number(view, holder, "height"); }
        int entries() { return number(motion.getClass(), motion, "entries"); }
        int y() { return number(params.getClass(), params, "y"); }
        float alpha() {
            try { return params.getClass().getField("alpha").getFloat(params); }
            catch (ReflectiveOperationException bad) { throw new AssertionError(bad); }
        }
        int field(String name) throws Exception {
            var field = holder.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.getInt(holder);
        }
        static int number(Class<?> type, Object value, String name) {
            try { return type.getField(name).getInt(value); }
            catch (ReflectiveOperationException bad) { throw new AssertionError(bad); }
        }
    }
    public static class Params extends android.view.ViewGroup.LayoutParams {
        public float alpha; public int y;
        public Params() { super(0, 0); }
    }
    public static class Window {
        public Params params;
        public final RecordedView root = new RecordedView();
        public RecordedView getDecorView() { return root; }
        public Params getAttributes() { return params; }
        public void setAttributes(Params value) { assertSame(params, value); }
    }
    public static class Dialog {
        public boolean visible;
        public void show() { visible = true; }
    }
    public static class Resources {
        public float getDimension(int ignored) { return 8; }
    }
    public static class Shade extends RecordedView {
        public Shade() { height = 1080; }
        public void setMove(float alpha, float below) { }
        public void setBox(int left, int top, int right, int bottom) { }
    }
    public static class RecordedView {
        public int wanted = 240, width = 600, height, measuredWidth, measuredHeight;
        public void measure(int w, int h) { onMeasure(w, h); }
        protected void onMeasure(int w, int h) {
            int limit = CardHolderTest.Specs.getMode(h) == 0
                    ? wanted : CardHolderTest.Specs.getSize(h);
            setMeasuredDimension(CardHolderTest.Specs.getSize(w), Math.min(wanted, limit));
        }
        protected void setMeasuredDimension(int w, int h) {
            measuredWidth = w; measuredHeight = h;
        }
        public int getMeasuredHeight() { return measuredHeight; }
        public int getMeasuredWidth() { return measuredWidth; }
        public int getHeight() { return height; }
        public int getWidth() { return width; }
        public void requestLayout() { }
        public void getLocationOnScreen(int[] at) { at[0] = 0; at[1] = 0; }
        public boolean post(Runnable action) { action.run(); return true; }
        public final Observer observer = new Observer();
        public Observer getViewTreeObserver() { return observer; }
        public Resources getResources() { return new Resources(); }
        public void invalidate() { observer.redraw = true; }
    }
    public static class RecordedFrame extends RecordedView {
        public final RecordedView child = new RecordedView();
        public RecordedFrame(Context ignored) { }
        public void setClipChildren(boolean ignored) { }
        public RecordedView getChildAt(int ignored) { return child; }
    }
    public static class Observer {
        public android.view.ViewTreeObserver.OnPreDrawListener pending;
        public Runnable committed;
        public boolean redraw;
        public void registerFrameCommitCallback(Runnable done) { committed = done; }
        public void commit() {
            assertTrue("a frame commit needs a requested draw even for unchanged words", redraw);
            redraw = false;
            Runnable done = committed; committed = null;
            if (done != null) done.run();
        }
        public void addOnPreDrawListener(android.view.ViewTreeObserver.OnPreDrawListener value) {
            pending = value;
        }
        public void removeOnPreDrawListener(android.view.ViewTreeObserver.OnPreDrawListener value) {
            if (pending == value) pending = null;
        }
        public void draw() { if (pending != null) pending.onPreDraw(); }
    }
    public static class Resize {
        public Runnable release;
        public void cancel(boolean letGo) { if (letGo && release != null) release.run(); }
    }
    public static class Motion {
        public int entries;
        public Runnable check;
        public android.animation.Animator leave(CardMotion.Moved moved, float alpha,
                Runnable done) { return null; }
        public android.animation.Animator enter(CardMotion.Moved moved, float alpha) {
            ++entries;
            if (check != null) check.run();
            return null;
        }
    }
}
