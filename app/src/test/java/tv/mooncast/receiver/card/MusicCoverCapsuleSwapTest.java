package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;

/** Execute the renderer's real queue and swaps; only pixels and their native release are fake. */
public final class MusicCoverCapsuleSwapTest {
    @Test public void aJoinedCoverKeepsTheLensUntilItsReplacementIsReady() throws Exception {
        Fixture f = new Fixture();
        Object one = f.cover(), two = f.cover();
        f.prepare(one);
        f.finish();
        Object first = f.shown();
        f.prepare(two);
        assertSame("no flat frame while the worker waits", first, f.shown());
        f.worker.next();
        assertSame("no flat frame while the UI callback waits", first, f.shown());
        f.ui.next();
        assertNotSame(first, f.shown());
        assertEquals(1, f.releases(first));
        assertEquals(0, f.releases(f.shown()));
    }

    @Test public void aNewTurnDiscardsThePreviousLensEvenDuringItsShadowReturn() throws Exception {
        Fixture f = new Fixture();
        MusicCoverTurn<Object> turn = new MusicCoverTurn<>();
        Object opening = f.cover(), first = f.cover(), second = f.cover();
        turn.shown(opening, 0, true);
        assertTrue(turn.shown(first, 2000, true));
        f.prepare(first);
        f.finish();
        Object old = f.shown();
        assertTrue("shadow return still animates", turn.moving(3200, true));
        assertTrue("this is a fresh turn, not an in-flight join", turn.shown(second, 3200, true));
        f.close();
        f.prepare(second);
        assertNull("a new turn cannot show the previous track's pixels", f.shown());
        assertEquals(1, f.releases(old));
        f.finish();
        assertNotNull(f.shown());
    }

    @Test public void closingAPendingJoinCannotRestoreAnObsoleteLens() throws Exception {
        Fixture f = new Fixture();
        f.prepare(f.cover());
        f.finish();
        Object first = f.shown();
        f.prepare(f.cover());
        f.worker.next();
        f.close();
        f.ui.next();
        assertNull(f.shown());
        assertEquals(1, f.releases(first));
        f.prepare(f.cover());
        f.finish();
        assertNotNull(f.shown());
    }

    private static final class Fixture {
        final AndroidBoundaries runtime = new AndroidBoundaries(name ->
                name.startsWith("tv.mooncast.receiver.card.MusicCoverCapsule")
                || name.startsWith("tv.mooncast.receiver.card.MusicCoverPreparation"))
                .replace("android.graphics.Bitmap", Image.class)
                .replace("tv.mooncast.receiver.card.MusicCoverCapsule$Snapshot", Snapshot.class);
        final Manual worker = new Manual(), ui = new Manual();
        final Class<?> type, image, snapshot;
        final Object capsule;
        final Method prepare, completed, close;

        Fixture() throws Exception {
            type = runtime.loadClass("tv.mooncast.receiver.card.MusicCoverCapsule");
            image = runtime.loadClass("android.graphics.Bitmap");
            snapshot = runtime.loadClass("tv.mooncast.receiver.card.MusicCoverCapsule$Snapshot");
            capsule = allocate(type);
            prepare = method(type, "prepare", image, int.class, int.class, float.class,
                    Runnable.class);
            completed = method(type, "prepared", snapshot);
            close = method(type, "close");
            Class<?> factory = runtime.loadClass(
                    "tv.mooncast.receiver.card.MusicCoverPreparation$Factory");
            Object make = Proxy.newProxyInstance(runtime, new Class<?>[] {factory},
                    (proxy, method, args) -> snapshot.getConstructor().newInstance());
            Class<?> queue = runtime.loadClass("tv.mooncast.receiver.card.MusicCoverPreparation");
            Constructor<?> constructor = queue.getDeclaredConstructor(Executor.class,
                    Executor.class, factory, Consumer.class, Consumer.class);
            constructor.setAccessible(true);
            Consumer<Object> release = value -> invoke(value, "release");
            Consumer<Object> publish = value -> {
                try { completed.invoke(capsule, value); }
                catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
            };
            field(capsule, "preparation",
                    constructor.newInstance(worker, ui, make, release, publish));
        }

        Object cover() throws Exception { return image.getConstructor().newInstance(); }
        void prepare(Object cover) throws Exception { prepare.invoke(capsule, cover, 350, 350, 20f,
                (Runnable) () -> { }); }
        void finish() { worker.next(); ui.next(); }
        void close() throws Exception { close.invoke(capsule); }
        Object shown() throws Exception { return MusicSceneRig.value(capsule, "shown"); }
        int releases(Object result) throws Exception {
            return snapshot.getField("releases").getInt(result);
        }
    }

    private static Method method(Class<?> type, String name, Class<?>... args) throws Exception {
        Method method = type.getDeclaredMethod(name, args);
        method.setAccessible(true);
        return method;
    }
    private static void invoke(Object object, String name) {
        try { object.getClass().getMethod(name).invoke(object); }
        catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }
    public static final class Image {
        public boolean isRecycled() { return false; }
        public int getGenerationId() { return 1; }
    }
    public static final class Snapshot {
        public int releases;
        public void release() { releases++; }
    }
    private static final class Manual implements Executor {
        final ArrayDeque<Runnable> tasks = new ArrayDeque<>();
        @Override public void execute(Runnable task) { tasks.addLast(task); }
        void next() { tasks.removeFirst().run(); }
    }
}
