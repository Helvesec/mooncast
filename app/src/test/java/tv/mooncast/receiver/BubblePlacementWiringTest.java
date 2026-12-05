package tv.mooncast.receiver;

import static org.junit.Assert.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/** Android joints of the pure placement scope, including both card hosts and session end. */
public class BubblePlacementWiringTest {
    @Test public void endpointUsesTheRealAppOpsAndTheApplicationScope() throws Exception {
        String source = source("BubblePlacementService");
        assertTrue(source.contains("new BubblePlacementBinder(getSystemService(AppOpsManager.class),"));
        assertTrue(source.contains("((ReceiverApp) getApplication()).bubblePlacement().requests()"));
        assertTrue(source.contains("onDestroy() { ((ReceiverApp) getApplication())"
                + ".bubblePlacement().revoke();"));
        assertTrue(source.contains("stopSelf(startId)"));
        assertTrue(source.contains("return START_NOT_STICKY"));
        String manifest = read("src/main/AndroidManifest.xml");
        assertTrue(manifest.contains("<service android:name=\".BubblePlacementService\" "
                + "android:exported=\"true\" android:foregroundServiceType=\"connectedDevice\" />"));
        assertFalse(manifest.contains("PACKAGE_USAGE_STATS"));
        assertFalse(manifest.contains("QUERY_ALL_PACKAGES"));
        assertFalse(read("src/github/res/xml/card_remote_service.xml")
                .contains("canRetrieveWindowContent"));
    }

    @Test public void selectedHomeRejectsTheChooserAndQueriesUnderItsOwnIdentity() throws Exception {
        String source = source("CurrentHome");
        assertTrue(source.contains("packages.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)"));
        assertTrue(source.contains("packages.queryIntentActivities(intent, "
                + "PackageManager.MATCH_DEFAULT_ONLY)"));
        assertTrue(source.contains("chosen.packageName.equals(candidate.packageName) "
                + "&& chosen.name.equals(candidate.name)"));
        assertTrue(source.contains("return new Home(chosen.packageName, chosen.applicationInfo.uid)"));
        assertEquals(2, occurrences(source, "Binder.clearCallingIdentity()"));
        assertEquals(2, occurrences(source, "finally { Binder.restoreCallingIdentity(identity); }"));
    }

    @Test public void bothCardHostsFollowAndRemoveTheSamePreferenceScope() throws Exception {
        for (String host : new String[] {"MusicCardWindow", "SoundCardWindow"}) {
            String source = source(host);
            assertTrue(host, source.contains("new CornerPlace(resources, window, card, changes)"));
            assertTrue(host, source.contains("corner.follow(context)"));
            assertTrue(host, source.contains("corner.stop();"));
            assertTrue(host, source.contains("corner.shown();"));
            assertTrue(host, source.contains("corner.leave();"));
        }
        String corner = source("CornerPlace");
        assertTrue(corner.contains("preferred = this::prefer"));
        assertTrue(corner.contains("placement.attach(preferred)"));
        assertTrue(corner.contains("placement.detach(preferred)"));
        assertTrue(corner.contains("if (placement != null) placement.reapply()"));
        assertTrue(corner.contains("placement.shown(preferred, this::removeNow);"));
        assertTrue(corner.contains("private void removeNow() { stop(); window.removeNow(); }"));
        assertTrue(corner.contains("window.leave(() -> hub.gone(preferred));"));
    }

    @Test public void thePlacementScopeFinishesAnOverlappingDepartureBeforePlacingAnotherCard()
            throws Exception {
        String hub = source("BubblePlacementHub");
        int attach = hub.indexOf("void attach(");
        int finish = hub.indexOf("finishDeparture();", attach);
        int place = hub.indexOf("requests.reapply();", attach);
        assertTrue("The preceding overlay must already be gone at the next placement",
                attach >= 0 && finish > attach && place > finish);
    }

    @Test public void onlyExternalWindowEventsEndTheLauncherPreference() throws Exception {
        String service = source("ReceiverService");
        assertFalse(service.contains(".bubblePlacement().revoke()"));
        String events = read("src/github/java/tv/mooncast/receiver/CardRemoteService.java");
        assertTrue(events.contains("if (event.getEventType() == "
                + "AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) { ((ReceiverApp) getApplication())"
                + ".bubblePlacement() .windowSeen(of == null ? null : of.toString()); }"));
    }
    private static int occurrences(String text, String item) {
        return text.split(java.util.regex.Pattern.quote(item), -1).length - 1;
    }
    private static String source(String name) throws Exception {
        return read("src/main/java/tv/mooncast/receiver/" + name + ".java");
    }
    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8)
                .replaceAll("\\s+", " ");
    }
}
