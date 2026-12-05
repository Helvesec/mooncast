package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import tv.mooncast.receiver.media.PlayerEngine;

public class BenchRequestTest {
    private static final String PREFIX = "tv.mooncast.receiver.bench.";

    /** A start request with the extras "am start" was given. */
    private static final class Request implements BenchRequest.Extras {
        private final Map<String, Object> extras = new HashMap<>();

        Request with(String name, Object value) {
            extras.put(name, value);
            return this;
        }

        @Override public boolean has(String name) {
            return extras.containsKey(name);
        }

        @Override public int number(String name) {
            return (Integer) extras.get(name);
        }

        @Override public String text(String name) {
            return (String) extras.get(name);
        }

        @Override public boolean flag(String name, boolean absent) {
            Object value = extras.get(name);
            return value == null ? absent : (Boolean) value;
        }
    }

    /** What bench/emulator/install.sh sends when it is given no option. */
    private static Request install() {
        return new Request().with(PREFIX + "CONTROL_PORT", 7100)
                .with(PREFIX + "SESSION_PORTS", "7101,7102,7103,7104,7105")
                .with(PREFIX + "TRUST_PROXY_HEADER", true)
                .with(PREFIX + "MEDIA_PLAYBACK", true)
                .with(PREFIX + "READ_AS_LOADED", false)
                .with(PREFIX + "LITTLE_MEMORY", false)
                .with(PREFIX + "NAME", "MoonCast");
    }

    /** The launcher, the boot, a screen the system builds again: the receiver keeps its options. */
    @Test public void aRequestThatCarriesNoOptionAsksForNothing() throws Exception {
        assertNull(BenchRequest.read(new Request()));
        assertNull(BenchRequest.read(new Request().with("android.intent.extra.TITLE", "x")));
    }

    /** "install.sh --require-code" and "--no-require-code": the extra is there, true or false. */
    @Test public void theCodeABenchImposesIsReadAsRequiredOrRequiredOfNone() throws Exception {
        BenchOptions required = BenchRequest.read(install().with(PREFIX + "REQUIRE_CODE", true));
        assertEquals(Boolean.TRUE, required.requireCode);
        assertTrue(required.toString(), required.toString()
                .endsWith(", the code required of every device not known"));

        BenchOptions none = BenchRequest.read(install().with(PREFIX + "REQUIRE_CODE", false));
        assertEquals(Boolean.FALSE, none.requireCode);
        assertTrue(none.toString(), none.toString()
                .endsWith(", no code required of any device"));
    }

    /** Without either option the extra is not sent, and the rule of the app is left in place. */
    @Test public void aRequestThatSaysNothingOfTheCodeLeavesTheRuleOfTheApp() throws Exception {
        BenchOptions options = BenchRequest.read(install());
        assertNull(options.requireCode);
        assertEquals(AccessRule.CODE_REQUIRED, AccessRule.codeRequired(options.requireCode));
    }

    /**
     * What is given for a television, where install.sh does not go: the one extra, by hand.
     * Everything else is then the ordinary receiver.
     */
    @Test public void theCodeAloneIsEnoughToMakeARequest() throws Exception {
        BenchOptions required = BenchRequest.read(
                new Request().with(BenchOptions.EXTRA_REQUIRE_CODE, true));
        assertEquals(BenchOptions.NONE.withRequiredCode(true), required);
        assertEquals(BenchOptions.NONE.withRequiredCode(false), BenchRequest.read(
                new Request().with(BenchOptions.EXTRA_REQUIRE_CODE, false)));
    }

    @Test public void theOtherOptionsAreReadAsTheyWereSent() throws Exception {
        BenchOptions options = BenchRequest.read(install()
                .with(PREFIX + "MEDIA_PLAYBACK", false)
                .with(PREFIX + "START_HOLD_MS", 250)
                .with(PREFIX + "READ_AS_LOADED", true)
                .with(PREFIX + "TRACK_INFO", false)
                .with(PREFIX + "PLAYER", "platform")
                .with(PREFIX + "NAME", "Bench"));
        assertEquals(7100, options.controlPort);
        assertEquals(7101, options.eventPort());
        assertEquals(7105, options.timingPort());
        assertTrue(options.trustProxyHeader);
        assertFalse(options.mediaPlayback);
        assertEquals(250, options.startHoldMs);
        assertTrue(options.readAsLoaded);
        assertFalse(options.trackInfo);
        assertEquals(PlayerEngine.named("platform"), options.player);
        assertEquals("Bench", options.name);
        assertNull(options.requireCode);

        BenchOptions plain = BenchRequest.read(install());
        assertTrue(plain.mediaPlayback);
        assertEquals(BenchOptions.START_HOLD_BY_RULE, plain.startHoldMs);
        assertFalse(plain.readAsLoaded);
        assertTrue(plain.trackInfo);
        assertEquals(PlayerEngine.BY_RULE, plain.player);
        assertEquals("MoonCast", plain.name);
    }

    /** An option given alone is not taken for no request at all, whichever it is. */
    @Test public void everyOptionOfABenchMakesARequestByItself() throws Exception {
        int options = 0;
        for (Field field : BenchOptions.class.getFields()) {
            if (!field.getName().startsWith("EXTRA_")) continue;
            String name = (String) field.get(null);
            Object value = name.endsWith("PORT") || name.endsWith("_MS") ? (Object) 7100
                    : name.endsWith("SESSION_PORTS") ? "7101,7102,7103,7104,7105"
                    : name.endsWith("PLAYER") ? "media3"
                    : name.endsWith("NAME") ? "Bench"
                    : name.endsWith("DEVICE_KIND") ? "handheld"
                    : name.endsWith("REMOTE_SCREEN") ? "settings"
                    : name.endsWith("SETTINGS_PACKAGE") ? "org.droidtv.settings" : (Object) true;
            assertNotNull(name, BenchRequest.read(new Request().with(name, value)));
            options++;
        }
        assertEquals(15, options);
    }

    /**
     * "install.sh --remote-screen=android-settings --settings-package=org.droidtv.settings":
     * the card of the remote of the card on the emulator says what it says on a Philips
     * television, and "Ouvrir les réglages" opens "Paramètres" of Android there.
     */
    @Test public void theScreenOfTheRemoteOfTheCardABenchImposesIsRead() throws Exception {
        BenchOptions philips = BenchRequest.read(install()
                .with(PREFIX + "REMOTE_SCREEN", "android-settings")
                .with(PREFIX + "SETTINGS_PACKAGE", "org.droidtv.settings"));
        assertEquals(new RemoteScreens.Imposed(RemoteScreens.Kind.ANDROID_SETTINGS,
                "org.droidtv.settings"), philips.remoteScreen);
        assertFalse(philips.isDefault());
        assertTrue(philips.toString(), philips.toString().endsWith(", the remote of the card"
                + " opens ANDROID_SETTINGS, the settings of org.droidtv.settings as imposed"));
        assertEquals(new RemoteScreens.Imposed(RemoteScreens.Kind.NONE, null), BenchRequest.read(
                install().with(PREFIX + "REMOTE_SCREEN", "none")).remoteScreen);
        // The page of the setting itself, on an emulator of any flavor.
        BenchOptions page = BenchRequest.read(install().with(PREFIX + "REMOTE_SCREEN",
                "service-page"));
        assertEquals(new RemoteScreens.Imposed(RemoteScreens.Kind.SERVICE_PAGE, null),
                page.remoteScreen);
        assertTrue(page.toString(), page.toString().endsWith(", the remote of the card"
                + " opens SERVICE_PAGE as imposed"));
        assertEquals(new RemoteScreens.Imposed(null, "org.droidtv.settings"), BenchRequest.read(
                install().with(PREFIX + "SETTINGS_PACKAGE", "org.droidtv.settings"))
                .remoteScreen);
        BenchOptions plain = BenchRequest.read(install());
        assertNull(plain.remoteScreen);
        assertFalse(plain.toString(), plain.toString().contains("remote of the card"));
        assertFalse(plain.equals(philips));
        assertNull(BenchOptions.NONE.remoteScreen);
        assertTrue(BenchOptions.NONE.isDefault());
        try {
            BenchRequest.read(install().with(PREFIX + "REMOTE_SCREEN", "menu"));
            fail("\"menu\" is not a screen");
        } catch (InvalidBenchOptionException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("menu"));
            assertTrue(expected.getMessage(), expected.getMessage().contains("android-settings"));
            assertTrue(expected.getMessage(), expected.getMessage().contains("service-page"));
        }
    }

    /**
     * "install.sh --paused-awake=20000 --little-memory": what a trial asks of the videos
     * is read out of the same request as the name, the code and the kind of device.
     */
    @Test public void whatATrialAsksOfTheVideosIsReadWithTheOtherOptions() throws Exception {
        BenchOptions options = BenchRequest.read(install()
                .with(PREFIX + "PAUSED_AWAKE_MS", 20_000)
                .with(PREFIX + "LITTLE_MEMORY", true)
                .with(PREFIX + "REQUIRE_CODE", true)
                .with(PREFIX + "DEVICE_KIND", "handheld"));
        assertEquals(20_000, options.pausedAwakeMs);
        assertTrue(options.littleMemory);
        assertEquals("MoonCast", options.name);
        assertEquals(Boolean.TRUE, options.requireCode);
        assertEquals(DeviceKind.HANDHELD, options.deviceKind);
        assertTrue(options.toString(), options.toString().endsWith(", announcement name set by the bench"
                + ", the code required of every device not known"
                + ", the device taken for a handheld"
                + ", paused videos keep the device awake for 20000 ms"
                + ", the device taken for one of little memory"));

        BenchOptions plain = BenchRequest.read(install());
        assertEquals(BenchOptions.PAUSED_AWAKE_BY_RULE, plain.pausedAwakeMs);
        assertFalse(plain.littleMemory);
        // Either alone makes a request, and a time that cannot be is refused as it was.
        assertTrue(BenchRequest.read(
                new Request().with(BenchOptions.EXTRA_LITTLE_MEMORY, true)).littleMemory);
        assertEquals(BenchOptions.NONE.withPausedAwake(20_000), BenchRequest.read(
                new Request().with(BenchOptions.EXTRA_PAUSED_AWAKE_MS, 20_000)));
        try {
            BenchRequest.read(install().with(PREFIX + "PAUSED_AWAKE_MS", 999));
            fail("999 ms was taken");
        } catch (InvalidBenchOptionException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("999"));
        }
    }

    /** "install.sh --handheld": the emulator, a television, is taken for a telephone. */
    @Test public void theKindOfDeviceABenchImposesIsReadByItsWord() throws Exception {
        BenchOptions handheld = BenchRequest.read(
                install().with(PREFIX + "DEVICE_KIND", "handheld"));
        assertEquals(DeviceKind.HANDHELD, handheld.deviceKind);
        assertTrue(handheld.toString(), handheld.toString()
                .endsWith(", the device taken for a handheld"));
        assertFalse(handheld.isDefault());
        assertEquals(DeviceKind.TELEVISION, BenchRequest.read(
                install().with(PREFIX + "DEVICE_KIND", "television")).deviceKind);
    }

    /** Without the option the extra is not sent, and the device says what it is. */
    @Test public void aRequestThatSaysNothingOfTheKindLeavesItToTheDevice() throws Exception {
        BenchOptions plain = BenchRequest.read(install());
        assertNull(plain.deviceKind);
        assertFalse(plain.toString(), plain.toString().contains("taken for"));
        assertFalse(plain.equals(BenchRequest.read(
                install().with(PREFIX + "DEVICE_KIND", "handheld"))));
    }

    @Test public void aKindOfDeviceThatIsNoneIsRefused() {
        try {
            BenchRequest.read(install().with(PREFIX + "DEVICE_KIND", "phone"));
            fail("\"phone\" is not a kind of device");
        } catch (InvalidBenchOptionException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("phone"));
            assertTrue(expected.getMessage(), expected.getMessage().contains("handheld"));
        }
    }

    @Test public void aRequestThatAsksForWhatCannotBeIsRefused() {
        try {
            BenchRequest.read(install().with(PREFIX + "PLAYER", "vlc"));
            fail("\"vlc\" is not a player");
        } catch (InvalidBenchOptionException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("vlc"));
        }
    }
}
