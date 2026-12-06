package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;

import android.view.View;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.card.BubbleContentChange;
import tv.mooncast.receiver.card.MusicCard;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.volume.VolumeFace;
import tv.mooncast.receiver.volume.VolumeShown;

/** Runs the actual end callback with recording window and media-session boundaries. */
public final class MusicCardDepartureTest {
    @Test public void theCardLeavesBeforeItsMediaSessionCloses() throws Exception {
        List<String> calls = new ArrayList<>();
        String name = MusicCardWindow.class.getName();
        AndroidBoundaries android = new AndroidBoundaries(
                type -> type.equals(name) || type.startsWith(name + "$"))
                .replace(MusicCardKeys.class.getName(), Keys.class)
                .replace(CornerPlace.class.getName(), Placement.class)
                .replace(MusicCard.class.getName(), Card.class)
                .replace(BubbleContentChange.class.getName(), Changes.class)
                .replace(CardRemoteLink.class.getName(), Link.class)
                .replace(CardRemoteLink.Card.class.getName(), RemoteCard.class)
                .replace(LaidCardRemote.class.getName(), Remote.class)
                .replace(VolumeBoard.class.getName(), Volumes.class);
        Class<?> layout = android.loadClass(name);
        Class<?> keys = android.loadClass(MusicCardKeys.class.getName());
        Class<?> corner = android.loadClass(CornerPlace.class.getName());
        Class<?> card = android.loadClass(MusicCard.class.getName());
        Class<?> changes = android.loadClass(BubbleContentChange.class.getName());
        Class<?> link = android.loadClass(CardRemoteLink.class.getName());
        Class<?> remote = android.loadClass(LaidCardRemote.class.getName());
        Class<?> volumes = android.loadClass(VolumeBoard.class.getName());

        Map<Class<?>, Object> dependencies = new HashMap<>();
        dependencies.put(ReceiverLog.class, ReceiverLog.NONE);
        dependencies.put(volumes, volumes.getConstructor().newInstance());
        dependencies.put(link, link.getConstructor().newInstance());
        dependencies.put(layout, construct(layout, dependencies));
        dependencies.put(keys, keys.getConstructor(List.class).newInstance(calls));
        dependencies.put(corner, corner.getConstructor(List.class).newInstance(calls));
        dependencies.put(card, AndroidBoundaries.allocate(card));
        dependencies.put(changes, changes.getConstructor().newInstance());
        dependencies.put(remote, remote.getConstructor().newInstance());

        // Supply the captured values directly, so setting up a window is not part of this JVM test.
        Class<?> screen = Arrays.stream(layout.getNestMembers())
                .filter(NowPlaying.Screen.class::isAssignableFrom)
                .findFirst().orElseThrow();
        ((NowPlaying.Screen) construct(screen, dependencies)).onMusicEnded();

        assertEquals(List.of("window leave", "media session close"), calls);
    }

    private static Object construct(Class<?> type, Map<Class<?>, Object> dependencies)
            throws Exception {
        Constructor<?> constructor = type.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        Object[] arguments = Arrays.stream(constructor.getParameterTypes())
                .map(dependencies::get).toArray();
        return constructor.newInstance(arguments);
    }

    public static final class Keys {
        private final List<String> calls;

        public Keys(List<String> calls) { this.calls = calls; }

        public void close() {
            assertEquals("the window must already be leaving when the session closes",
                    List.of("window leave"), calls);
            calls.add("media session close");
        }
    }

    public static final class Placement {
        private final List<String> calls;

        public Placement(List<String> calls) { this.calls = calls; }

        public void leave() { calls.add("window leave"); }
    }

    public static final class Card extends View implements VolumeFace {
        private Card() { super(null); }

        public void stopFollowing() {}

        @Override public void onVolume(VolumeShown shown) {}
    }

    public static final class Changes implements Consumer<Runnable> {
        public void close() {}

        @Override public void accept(Runnable paint) {}
    }

    public interface RemoteCard {}

    public static final class Remote implements RemoteCard {
        public void lifted() {}
    }

    public static final class Link {
        public void lifted(RemoteCard card) {}
    }

    public static final class Volumes {
        public void leave(VolumeFace face) {}
    }
}
