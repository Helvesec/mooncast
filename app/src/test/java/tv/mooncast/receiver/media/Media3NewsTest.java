package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.Format;
import androidx.media3.exoplayer.DecoderCounters;
import androidx.media3.exoplayer.ExoPlayer;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

/** Actual media3 counters and analytics callbacks, without an Android playback engine. */
public class Media3NewsTest {
    private final List<String> told = new ArrayList<>();
    private final List<PlayerNews> kinds = new ArrayList<>();
    private final AtomicBoolean released = new AtomicBoolean();
    private final PlatformPlayer.Reports reports = (PlatformPlayer.Reports) Proxy.newProxyInstance(
            PlatformPlayer.Reports.class.getClassLoader(),
            new Class<?>[] {PlatformPlayer.Reports.class}, (proxy, method, arguments) -> {
                if (method.getName().equals("onNews")) {
                    kinds.add((PlayerNews) arguments[0]);
                    told.add(arguments[1].toString());
                }
                return null;
            });
    private final Media3News news = new Media3News(new PlayerCourse(reports), reports, released::get);

    private static DecoderCounters dropped(int count) {
        DecoderCounters counters = new DecoderCounters();
        counters.droppedBufferCount = count;
        return counters;
    }

    @Test public void theFirstLossesHaveNotAlreadyBeenSaid() {
        DecoderCounters counters = dropped(17);
        news.onVideoEnabled(null, counters);
        assertEquals(17, news.droppedUnsaid(counters));
        assertTrue(told.isEmpty());
    }

    @Test public void onlyReportsFromTheSameActivationAreSubtracted() {
        DecoderCounters counters = dropped(67);
        news.onVideoEnabled(null, counters);
        news.onDroppedVideoFrames(null, 50, 812);
        assertEquals(17, news.droppedUnsaid(counters));
        assertEquals(List.of("50 pictures dropped in 812 ms, decoded too late to be shown"), told);
    }

    @Test public void lossesAfterAResumeDoNotSubtractThePreviousReports() {
        DecoderCounters first = dropped(50);
        news.onVideoEnabled(null, first);
        news.onDroppedVideoFrames(null, 50, 812);
        assertEquals(0, news.droppedUnsaid(first));

        DecoderCounters resumed = dropped(17);
        news.onVideoEnabled(null, resumed);
        assertEquals(17, news.droppedUnsaid(resumed));
    }

    @Test public void theResumedRendererSubtractsItsOwnReports() {
        news.onVideoEnabled(null, dropped(100));
        news.onDroppedVideoFrames(null, 100, 1_000);
        DecoderCounters resumed = dropped(67);
        news.onVideoEnabled(null, resumed);
        news.onDroppedVideoFrames(null, 50, 812);
        assertEquals(17, news.droppedUnsaid(resumed));
    }

    @Test public void countersExposedBeforeTheirEnabledCallbackOweNoOldReports() {
        news.onVideoEnabled(null, dropped(50));
        news.onDroppedVideoFrames(null, 50, 812);
        DecoderCounters resumed = dropped(17);
        assertEquals(17, news.droppedUnsaid(resumed));
        // A queued report still belongs to the old activation until onVideoEnabled arrives.
        news.onDroppedVideoFrames(null, 5, 100);
        assertEquals(17, news.droppedUnsaid(resumed));
        news.onVideoEnabled(null, resumed);
        assertEquals(17, news.droppedUnsaid(resumed));
    }

    @Test public void noCounterMeansNoLosses() {
        assertEquals(0, news.droppedUnsaid(null));
        assertEquals(0, news.droppedUnsaid(dropped(0)));
    }

    @Test public void reportsAfterReleaseAreNotSaidOrSubtracted() {
        DecoderCounters counters = dropped(17);
        news.onVideoEnabled(null, counters);
        released.set(true);
        news.onDroppedVideoFrames(null, 17, 812);
        news.onAudioUnderrun(null, 100, 200, 300);
        assertTrue(told.isEmpty());
        assertEquals(17, news.droppedUnsaid(counters));
    }

    @Test public void inputFormatChangesReportQualityUntilRelease() throws Exception {
        Format[] formats = withAndroidDevice((memoryType, memory) -> new Format[] {
                new Format.Builder().setWidth(640).setHeight(360)
                        .setAverageBitrate(500_000).build(),
                new Format.Builder().setWidth(1280).setHeight(720)
                        .setAverageBitrate(2_000_000).build(),
                new Format.Builder().setWidth(1920).setHeight(1080).build()
        });
        news.onVideoInputFormatChanged(null, formats[0], null);
        assertTrue(told.isEmpty());

        news.onVideoInputFormatChanged(null, formats[1], null);
        assertEquals(List.of(PlayerNews.QUALITY), kinds);
        assertEquals(List.of("1280x720 at 2000 kbit/s"), told);

        news.onVideoInputFormatChanged(null, formats[1], null);
        released.set(true);
        news.onVideoInputFormatChanged(null, formats[2], null);
        assertEquals(List.of(PlayerNews.QUALITY), kinds);
        assertEquals(List.of("1280x720 at 2000 kbit/s"), told);
    }

    @Test public void theRealPlayerReadsTheCurrentCountersThroughItsNews() throws Exception {
        DecoderCounters first = dropped(67);
        AtomicReference<DecoderCounters> current = new AtomicReference<>(first);
        Media3Player player = wrap(current);
        news.onVideoEnabled(null, first);
        news.onDroppedVideoFrames(null, 50, 812);
        assertEquals(17, player.droppedUnsaid());

        DecoderCounters resumed = dropped(17);
        current.set(resumed);
        assertEquals(17, player.droppedUnsaid());
        news.onVideoEnabled(null, resumed);
        assertEquals(17, player.droppedUnsaid());
        current.set(null);
        assertEquals(0, player.droppedUnsaid());
    }

    private Media3Player wrap(AtomicReference<DecoderCounters> current) throws Exception {
        return withAndroidDevice((memoryType, memory) -> {
            ExoPlayer underlying = (ExoPlayer) Proxy.newProxyInstance(ExoPlayer.class.getClassLoader(),
                    new Class<?>[] {ExoPlayer.class}, (proxy, method, arguments) -> {
                        if (method.getName().equals("getVideoDecoderCounters")) return current.get();
                        throw new AssertionError(method.getName());
                    });
            // Skip Android construction only. The news object above ran its real constructor
            // and initializers, and the production droppedUnsaid method is called below.
            Media3Player target = (Media3Player) memoryType.getMethod("allocateInstance", Class.class)
                    .invoke(memory, Media3Player.class);
            set(target, "player", underlying);
            set(target, "news", news);
            return target;
        });
    }

    private interface AndroidAction<T> {
        T run(Class<?> memoryType, Object memory) throws Exception;
    }

    private static <T> T withAndroidDevice(AndroidAction<T> action) throws Exception {
        Class<?> memoryType = Class.forName("sun.misc.Unsafe");
        Field singleton = memoryType.getDeclaredField("theUnsafe");
        singleton.setAccessible(true);
        Object memory = singleton.get(null);
        List<Field> changed = new ArrayList<>();
        // media3's static initialization reads these strings, null in Android JVM stubs.
        // Restore the stub fields once its types are initialized.
        try {
            for (Field field : android.os.Build.class.getFields()) {
                if (field.getType() == String.class && Modifier.isStatic(field.getModifiers())
                        && field.get(null) == null) {
                    writeStatic(memoryType, memory, field, "test-device");
                    changed.add(field);
                }
            }
            return action.run(memoryType, memory);
        } finally {
            for (Field field : changed) writeStatic(memoryType, memory, field, null);
        }
    }

    private static void writeStatic(Class<?> memoryType, Object memory, Field field, Object value)
            throws Exception {
        Object base = memoryType.getMethod("staticFieldBase", Field.class).invoke(memory, field);
        long offset = (Long) memoryType.getMethod("staticFieldOffset", Field.class).invoke(memory, field);
        memoryType.getMethod("putObject", Object.class, long.class, Object.class)
                .invoke(memory, base, offset, value);
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
