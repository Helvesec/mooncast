package tv.mooncast.receiver;

import static org.junit.Assert.*;
import android.app.Notification;
import android.app.Service;
import android.content.ContextWrapper;
import android.content.Intent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/** Executes the endpoint's real start callback, with recording framework calls. */
public class BubblePlacementStartTest {
    @Test public void everyStartAcknowledgesForegroundBeforeStoppingItsOwnStartedLifetime()
            throws Exception {
        Rig rig = new Rig();
        for (int id : new int[] {1, 2, 10}) {
            assertEquals(Service.START_NOT_STICKY, rig.start(id));
            assertEquals(List.of("notice", "foreground:3:16", "remove:1", "stop:" + id),
                    rig.events());
            rig.events().clear();
        }
    }

    @Test public void aRefusedBackgroundStartStillStopsWithoutThrowing() throws Exception {
        Rig rig = new Rig();
        rig.serviceType.getField("refuse").set(rig.service, true);
        assertEquals(Service.START_NOT_STICKY, rig.start(7));
        assertEquals(List.of("notice", "foreground:3:16", "remove:1", "stop:7"),
                rig.events());
    }

    @Test public void placementSharesOnlyTheChannelWithTheReceiver() throws Exception {
        String source = new String(Files.readAllBytes(Path.of(
                "src/main/java/tv/mooncast/receiver/ServiceNotice.java")),
                java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(source.contains("NOTIFICATION_ID = 1"));
        assertTrue(source.contains("manager.getNotificationChannel(NOTIFICATION_CHANNEL) == null"));
        assertTrue(source.contains("new Notification.Builder(service, channel(service))"));
        String notice = source.substring(source.indexOf("static Notification placementStart"),
                source.indexOf("/** The receiver is at"));
        assertFalse(notice.contains("notify("));
        assertFalse(notice.contains("cancel("));
    }

    private static final class Rig {
        final Class<?> serviceType;
        final Object service;
        Rig() throws Exception {
            AndroidBoundaries loader = new AndroidBoundaries(
                    name -> name.equals("tv.mooncast.receiver.BubblePlacementService"))
                    .replace("android.app.Service", RecordingService.class)
                    .replace("tv.mooncast.receiver.ServiceNotice", RecordingNotice.class);
            serviceType = loader.loadClass("android.app.Service");
            service = AndroidBoundaries.allocate(loader.loadClass(
                    "tv.mooncast.receiver.BubblePlacementService"));
            serviceType.getField("events").set(service, new ArrayList<String>());
        }
        int start(int id) throws Exception {
            return (int) service.getClass().getMethod("onStartCommand", Intent.class,
                    int.class, int.class).invoke(service, null, 0, id);
        }
        @SuppressWarnings("unchecked") List<String> events() throws Exception {
            return (List<String>) serviceType.getField("events").get(service);
        }
    }

    public static class RecordingService extends ContextWrapper {
        public List<String> events;
        public boolean refuse;
        public RecordingService() { super(null); }
        public void startForeground(int id, Notification notice, int type) {
            events.add("foreground:" + id + ":" + type);
            if (refuse) throw new IllegalStateException("Background start refused");
        }
        public void stopForeground(int flags) { events.add("remove:" + flags); }
        public void stopSelf(int id) { events.add("stop:" + id); }
    }

    public static class RecordingNotice {
        public static Notification placementStart(RecordingService service) {
            service.events.add("notice");
            return null;
        }
    }
}
