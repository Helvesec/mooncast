package tv.mooncast.receiver;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.view.View;
import android.view.ViewTreeObserver;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** The playback windows of the process, observed before the receiver service may exist. */
final class PlaybackWindows implements Application.ActivityLifecycleCallbacks {
    /** The window operations the arrival needs, separate from Android for ordering tests. */
    interface Window {
        boolean focused();

        void watch(Consumer<Boolean> changed);

        /** Reattaches an observer transferred when the window joined its view tree. */
        void refresh();

        void stopWatching();
    }

    /** Identity, rather than the order windows lose focus, decides whether one is in front. */
    static final class Front {
        private final java.util.List<Consumer<Boolean>> listeners = new ArrayList<>();
        private final Map<Object, Watched> watched = new IdentityHashMap<>();
        private final Set<Object> focused = Collections.newSetFromMap(new IdentityHashMap<>());
        private boolean closed;

        /** A new service reads the current focus, even if no window changes afterwards. */
        void follow(Consumer<Boolean> listener) {
            if (closed) return;
            listeners.add(listener);
            listener.accept(!focused.isEmpty());
        }

        void unfollow(Consumer<Boolean> listener) { listeners.remove(listener); }

        private void tell() {
            for (Consumer<Boolean> listener : new ArrayList<>(listeners)) {
                listener.accept(!focused.isEmpty());
            }
        }

        void watch(Object screen, Window window) {
            if (closed || watched.containsKey(screen)) return;
            Watched added = new Watched(screen, window);
            watched.put(screen, added);
            window.watch(added::changed);
            added.changed(window.focused());
        }

        void refresh(Object screen) {
            Watched current = watched.get(screen);
            if (current == null) return;
            current.window.refresh();
            current.changed(current.window.focused());
        }

        void forget(Object screen) {
            Watched removed = watched.remove(screen);
            if (removed == null) return;
            removed.window.stopWatching();
            focused.remove(screen);
            tell();
        }

        void close() {
            closed = true;
            for (Object screen : new ArrayList<>(watched.keySet())) forget(screen);
        }

        private final class Watched {
            final Object screen;
            final Window window;

            Watched(Object screen, Window window) {
                this.screen = screen;
                this.window = window;
            }

            void changed(boolean inFront) {
                if (watched.get(screen) != this) return;
                if (inFront) focused.add(screen); else focused.remove(screen);
                tell();
            }
        }
    }

    private final Front front = new Front();

    Front front() { return front; }

    static boolean playbackWindow(Class<?> screen) {
        return screen == MainActivity.class || screen == MediaActivity.class
                || screen == MusicActivity.class || screen == MirrorActivity.class;
    }

    private void observe(Activity screen) {
        if (!playbackWindow(screen.getClass())) return;
        front.watch(screen, new DecorWindow(screen.getWindow().getDecorView()));
        front.refresh(screen);
    }

    @Override public void onActivityCreated(Activity screen, Bundle savedState) { observe(screen); }

    @Override public void onActivityStarted(Activity screen) { observe(screen); }

    @Override public void onActivityResumed(Activity screen) { observe(screen); }

    @Override public void onActivityDestroyed(Activity screen) { front.forget(screen); }

    @Override public void onActivityPaused(Activity screen) {}

    @Override public void onActivityStopped(Activity screen) {}

    @Override public void onActivitySaveInstanceState(Activity screen, Bundle state) {}

    /** A decor can move from a floating observer into the observer of its attached tree. */
    private static final class DecorWindow implements Window {
        private final View decor;
        private ViewTreeObserver observing;
        private ViewTreeObserver.OnWindowFocusChangeListener changed;

        DecorWindow(View decor) { this.decor = decor; }

        @Override public boolean focused() { return decor.hasWindowFocus(); }

        @Override public void watch(Consumer<Boolean> heard) {
            changed = heard::accept;
            refresh();
        }

        @Override public void refresh() {
            if (changed == null) return;
            ViewTreeObserver current = decor.getViewTreeObserver();
            if (observing == current && current.isAlive()) return;
            if (observing != null && observing.isAlive()) {
                observing.removeOnWindowFocusChangeListener(changed);
            }
            if (!current.isAlive()) return;
            // The old observer may already have transferred this listener into the new one.
            current.removeOnWindowFocusChangeListener(changed);
            current.addOnWindowFocusChangeListener(changed);
            observing = current;
        }

        @Override public void stopWatching() {
            if (changed == null) return;
            if (observing != null && observing.isAlive()) {
                observing.removeOnWindowFocusChangeListener(changed);
            }
            ViewTreeObserver current = decor.getViewTreeObserver();
            if (current != observing && current.isAlive()) {
                current.removeOnWindowFocusChangeListener(changed);
            }
            changed = null;
            observing = null;
        }
    }
}
