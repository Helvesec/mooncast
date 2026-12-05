package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;
import tv.mooncast.receiver.media.PlayerEngine;

public class BenchOptionsTest {
    @Test public void benchOptionsDoNotJournalTheImposedReceiverName() throws Exception {
        String marker = "fixture receiver label";
        BenchOptions options = BenchOptions.NONE.withName(marker);
        assertEquals(marker, options.name);
        assertFalse("Bench options exposed the receiver name", options.toString().contains(marker));
    }

    @Test public void nothingAskedIsTheOrdinaryReceiver() throws Exception {
        BenchOptions options = BenchOptions.parse(null, null, false, true, null, false);
        assertTrue(options.isDefault());
        assertEquals(7000, options.controlPort);
        assertFalse(options.hasSessionPorts());
        assertFalse(options.trustProxyHeader);
        assertTrue(options.mediaPlayback);
        assertEquals(BenchOptions.NONE, options);
    }

    @Test public void theFivePortsAreReadInOrder() throws Exception {
        BenchOptions options = BenchOptions.parse(7100, "7101, 7102,7103,7104,7105", true, true, null, false);
        assertFalse(options.isDefault());
        assertEquals(7100, options.controlPort);
        assertTrue(options.hasSessionPorts());
        assertEquals(7101, options.eventPort());
        assertEquals(7102, options.videoPort());
        assertEquals(7103, options.audioDataPort());
        assertEquals(7104, options.audioControlPort());
        assertEquals(7105, options.timingPort());
        assertTrue(options.trustProxyHeader);
    }

    @Test public void optionsThatDifferAreNotEqual() throws Exception {
        assertNotEquals(BenchOptions.parse(null, "7101,7102,7103,7104,7105", false, true, null, false),
                BenchOptions.parse(null, "7101,7102,7103,7104,7106", false, true, null, false));
        assertNotEquals(BenchOptions.NONE, BenchOptions.parse(null, null, true, true, null, false));
    }

    @Test public void mediaPlaybackCanBeCutForATrial() throws Exception {
        BenchOptions mirrorOnly = BenchOptions.parse(null, null, false, false, null, false);
        assertFalse(mirrorOnly.mediaPlayback);
        assertFalse(mirrorOnly.isDefault());
        assertNotEquals(BenchOptions.NONE, mirrorOnly);
        assertTrue(mirrorOnly.toString(), mirrorOnly.toString().contains("media playback off"));
    }

    @Test public void videosCanBeHeldOnLoadingForATrial() throws Exception {
        BenchOptions held = BenchOptions.parse(null, null, false, true, 1000, false);
        assertEquals(1000, held.startHoldMs);
        assertFalse(held.isDefault());
        assertNotEquals(BenchOptions.NONE, held);
        assertNotEquals(held, BenchOptions.parse(null, null, false, true, 500, false));
        assertTrue(held.toString(), held.toString().endsWith("held on loading for 1000 ms"));
    }

    /**
     * The receiver holds every video as a rule. A bench that asks for no hold leaves that
     * rule in place, and its line in the log says so; it is 0 that holds nothing, the
     * witness of a trial, and that is not the ordinary receiver.
     */
    @Test public void noHoldAskedIsTheRuleAndAHoldOfZeroIsNone() throws Exception {
        BenchOptions unasked = BenchOptions.parse(7100, null, true, true, null, false);
        assertEquals(BenchOptions.START_HOLD_BY_RULE, unasked.startHoldMs);
        assertEquals(BenchOptions.START_HOLD_BY_RULE, BenchOptions.NONE.startHoldMs);
        assertTrue(unasked.startHoldMs < 0);
        assertTrue(unasked.toString(),
                unasked.toString().endsWith(
                        "videos of web pages held on loading for 1500 ms as a rule"));

        BenchOptions none = BenchOptions.parse(null, null, false, true, 0, false);
        assertEquals(0, none.startHoldMs);
        assertFalse(none.isDefault());
        assertNotEquals(BenchOptions.NONE, none);
        assertNotEquals(unasked, BenchOptions.parse(7100, null, true, true, 0, false));
        assertTrue(none.toString(), none.toString().endsWith("videos not held on loading"));
    }

    @Test public void videosCanBeReadAsLoadedWholeForATrial() throws Exception {
        BenchOptions whole = BenchOptions.parse(null, null, false, true, 0, true);
        assertTrue(whole.readAsLoaded);
        // The arm that reads the range without the hold asks for a hold of 0 with it.
        assertEquals(0, whole.startHoldMs);
        assertTrue(whole.toString(), whole.toString().contains("videos not held on loading"));
        assertFalse(whole.isDefault());
        assertNotEquals(BenchOptions.NONE, whole);
        assertTrue(whole.toString(), whole.toString().contains("read as loaded whole"));
        // The two arms of the trial are two options, and go together as well.
        BenchOptions both = BenchOptions.parse(null, null, false, true, 1500, true);
        assertNotEquals(whole, both);
        assertNotEquals(BenchOptions.parse(null, null, false, true, 1500, false), both);
        assertTrue(both.toString(), both.toString().contains("held on loading for 1500 ms"));
        assertTrue(both.toString(), both.toString().contains("read as loaded whole"));
        // The ordinary receiver reads what its player says, and does not speak of it.
        assertFalse(BenchOptions.NONE.readAsLoaded);
        assertFalse(BenchOptions.NONE.toString(), BenchOptions.NONE.toString().contains("whole"));
    }

    /**
     * The receiver announces only what a real sender was seen to use: an iPhone sent its
     * track under the three feature bits that ask for it (16 November 2026), and they are
     * the rule since. A trial takes them away to compare.
     */
    @Test public void theTrackOfTheMusicIsAskedForUnlessATrialTakesItAway() throws Exception {
        assertTrue(BenchOptions.NONE.trackInfo);
        BenchOptions bench = BenchOptions.parse(7200, "7201,7202,7203,7204,7205", true, true,
                null, false);
        assertTrue(bench.trackInfo);
        assertFalse(bench.toString(), bench.toString().contains("track"));

        BenchOptions cut = bench.withTrackInfo(false);

        assertFalse(cut.trackInfo);
        assertNotEquals(bench, cut);
        assertEquals(bench, cut.withTrackInfo(true));
        assertEquals(7200, cut.controlPort);
        assertEquals(7205, cut.timingPort());
        assertTrue(cut.trustProxyHeader);
        assertTrue(cut.toString(), cut.toString()
                .endsWith(", senders of music not asked for their track"));
        assertFalse(BenchOptions.NONE.withTrackInfo(false).isDefault());
        assertTrue(BenchOptions.NONE.withTrackInfo(true).isDefault());
        assertNotEquals(BenchOptions.NONE, BenchOptions.NONE.withTrackInfo(false));
    }

    /**
     * A bench finds its receiver by a name it knows: the option imposes one, held as it
     * is announced, and leaves the other options of the trial in place.
     */
    @Test public void aBenchImposesTheNameItKnows() throws Exception {
        assertEquals(null, BenchOptions.NONE.name);
        BenchOptions bench = BenchOptions.parse(7200, "7201,7202,7203,7204,7205", true, true,
                null, false).withTrackInfo(false);
        assertEquals(null, bench.name);
        assertFalse(bench.toString(), bench.toString().contains("announcement name set"));

        BenchOptions named = bench.withName(" MoonCast\tBench\n");

        assertEquals("MoonCast Bench", named.name);
        assertNotEquals(bench, named);
        assertNotEquals(named, bench.withName("MoonCast"));
        assertEquals(named, bench.withName("MoonCast Bench"));
        assertEquals(named.hashCode(), bench.withName("MoonCast Bench").hashCode());
        assertEquals(bench, named.withName(null));
        assertEquals(7200, named.controlPort);
        assertEquals(7205, named.timingPort());
        assertFalse(named.trackInfo);
        assertEquals("MoonCast Bench", named.withTrackInfo(true).name);
        assertTrue(named.toString(),
                named.toString().endsWith(", announcement name set by the bench"));
        assertFalse(BenchOptions.NONE.withName("MoonCast").isDefault());
        assertTrue(BenchOptions.NONE.withName(null).isDefault());
    }

    @Test public void aNameOfWhichNothingCanBeAnnouncedIsRefused() {
        for (String name : new String[] {"", "  ", "\t\n"}) {
            try {
                BenchOptions.NONE.withName(name);
                fail("\"" + name + "\" was taken for a name");
            } catch (InvalidBenchOptionException refused) {
                assertTrue(refused.getMessage(), refused.getMessage().contains("name"));
            }
        }
    }

    /**
     * The two options of a trial that came each from its own piece go together: not asking
     * senders of music for their track leaves the player that was asked for in place.
     */
    @Test public void theTrackTakenAwayLeavesThePlayerOfTheTrialInPlace() throws Exception {
        BenchOptions platform =
                BenchOptions.parse(null, null, false, true, null, false, "platform");

        BenchOptions both = platform.withTrackInfo(false);

        assertEquals(PlayerEngine.PLATFORM, both.player);
        assertFalse(both.trackInfo);
        assertNotEquals(platform, both);
        assertNotEquals(BenchOptions.NONE.withTrackInfo(false), both);
        assertNotEquals(BenchOptions.NONE.withTrackInfo(false).hashCode(), both.hashCode());
        assertTrue(both.toString(),
                both.toString().contains("videos played by the player of the platform,"));
        assertTrue(both.toString(), both.toString()
                .endsWith(", senders of music not asked for their track"));
        assertEquals(PlayerEngine.MEDIA3, BenchOptions.NONE.withTrackInfo(false).player);
    }

    /**
     * media3 plays the videos handed over by their address; the player of the platform is
     * what a trial asks for to compare the two. The line of the log says which plays,
     * asked for or not.
     */
    @Test public void videosArePlayedByMedia3UnlessATrialAsksForThePlatform() throws Exception {
        assertEquals(PlayerEngine.MEDIA3, BenchOptions.NONE.player);
        BenchOptions unasked = BenchOptions.parse(7100, null, true, true, null, false);
        assertEquals(PlayerEngine.MEDIA3, unasked.player);
        assertTrue(unasked.toString(), unasked.toString().contains("videos played by media3,"));

        BenchOptions named = BenchOptions.parse(null, null, false, true, null, false, "media3");
        assertTrue(named.isDefault());
        assertEquals(BenchOptions.NONE, named);

        BenchOptions platform =
                BenchOptions.parse(null, null, false, true, null, false, "platform");
        assertEquals(PlayerEngine.PLATFORM, platform.player);
        assertFalse(platform.isDefault());
        assertNotEquals(BenchOptions.NONE, platform);
        assertNotEquals(BenchOptions.NONE.hashCode(), platform.hashCode());
        assertTrue(platform.toString(),
                platform.toString().contains("videos played by the player of the platform,"));
        assertFalse(platform.toString(), platform.toString().contains("media3"));
    }

    @Test public void aPlayerThatIsNoneIsRefused() {
        for (String player : new String[] {"vlc", "", "MEDIA3"}) {
            try {
                BenchOptions.parse(null, null, false, true, null, false, player);
                fail("Expected the player \"" + player + "\" to be refused");
            } catch (InvalidBenchOptionException expected) {
                assertTrue(expected.getMessage(),
                        expected.getMessage().contains("\"" + player + "\""));
            }
        }
    }

    @Test public void aHoldThatMeansNothingIsRefused() {
        for (int hold : new int[] {-1, 10_001}) {
            try {
                BenchOptions.parse(null, null, false, true, hold, false);
                fail("Expected the hold of " + hold + " ms to be refused");
            } catch (InvalidBenchOptionException expected) {
                assertTrue(expected.getMessage(), expected.getMessage().contains("" + hold));
            }
        }
    }

    /**
     * A bench requires the code of every device not known, or of none, whatever the rule
     * of the app is; one that says neither leaves that rule in place, and its line in the
     * log says nothing of the code.
     */
    @Test public void aBenchRequiresTheCodeOrNoneOrLeavesTheRule() throws Exception {
        BenchOptions bench = BenchOptions.parse(7100, null, true, true, null, false);
        assertNull(bench.requireCode);
        assertNull(BenchOptions.NONE.requireCode);
        assertFalse(bench.toString(), bench.toString().contains("code"));

        BenchOptions required = bench.withRequiredCode(true);
        BenchOptions none = bench.withRequiredCode(false);
        assertEquals(Boolean.TRUE, required.requireCode);
        assertEquals(Boolean.FALSE, none.requireCode);
        assertEquals(7100, required.controlPort);
        assertTrue(required.trustProxyHeader);
        assertNotEquals(bench, required);
        assertNotEquals(bench, none);
        assertNotEquals(required, none);
        assertEquals(required, bench.withRequiredCode(true));
        assertEquals(required.hashCode(), bench.withRequiredCode(true).hashCode());
        assertEquals(bench, required.withRequiredCode(null));
        assertTrue(required.toString(), required.toString()
                .endsWith(", the code required of every device not known"));
        assertTrue(none.toString(), none.toString()
                .endsWith(", no code required of any device"));
        // The other options a request carries keep what it says of the code.
        assertEquals(Boolean.TRUE, required.withTrackInfo(false).requireCode);
        assertEquals(Boolean.FALSE, none.withName("MoonCast").requireCode);
        // Imposing what the rule already says is still a bench option.
        assertFalse(BenchOptions.NONE.withRequiredCode(false).isDefault());
        assertFalse(BenchOptions.NONE.withRequiredCode(true).isDefault());
        assertTrue(BenchOptions.NONE.withRequiredCode(null).isDefault());
    }

    @Test public void fourPortsAreRefused() {
        assertRefused(null, "7101,7102,7103,7104", "five");
    }

    @Test public void aWordIsRefused() {
        assertRefused(null, "7101,7102,video,7104,7105", "video");
    }

    @Test public void aPrivilegedPortIsRefused() {
        assertRefused(80, null, "80");
        assertRefused(null, "7101,7102,7103,7104,70000", "70000");
    }

    private static void assertRefused(Integer controlPort, String sessionPorts, String mention) {
        try {
            BenchOptions.parse(controlPort, sessionPorts, false, true, null, false);
            fail("Expected the options to be refused");
        } catch (InvalidBenchOptionException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains(mention));
        }
    }

    /** Five minutes are too long for a trial that looks once at the window of the screen. */
    @Test public void aPausedVideoCanKeepTheDeviceAwakeForLessInATrial() throws Exception {
        BenchOptions unasked = BenchOptions.parse(null, null, false, true, null, false);
        assertEquals(BenchOptions.PAUSED_AWAKE_BY_RULE, unasked.pausedAwakeMs);
        assertTrue(unasked.pausedAwakeMs < 0);
        assertEquals(unasked, unasked.withPausedAwake(null));
        assertTrue(unasked.withPausedAwake(null).isDefault());

        BenchOptions shorter = unasked.withPausedAwake(20_000);
        assertEquals(20_000, shorter.pausedAwakeMs);
        assertFalse(shorter.isDefault());
        assertNotEquals(unasked, shorter);
        assertNotEquals(shorter, unasked.withPausedAwake(30_000));
        assertTrue(shorter.toString(), shorter.toString().endsWith(
                "paused videos keep the device awake for 20000 ms"));
        // The other options are kept, and it is kept by them.
        assertEquals(20_000, shorter.withTrackInfo(false).pausedAwakeMs);
        assertEquals(7100, BenchOptions.parse(7100, null, false, true, null, false)
                .withPausedAwake(20_000).controlPort);
        for (int outside : new int[] {0, 999, 300_001, -1}) {
            try {
                unasked.withPausedAwake(outside);
                fail(outside + " ms was taken");
            } catch (InvalidBenchOptionException expected) {
                assertTrue(expected.getMessage().contains("outside 1000-300000"));
            }
        }
    }

    /** The bench's emulator has memory to spare: a trial has it taken for one that has not. */
    @Test public void theDeviceCanBeTakenForOneOfLittleMemoryInATrial() throws Exception {
        BenchOptions unasked = BenchOptions.parse(null, null, false, true, null, false);
        assertFalse(unasked.littleMemory);
        assertTrue(unasked.withLittleMemory(false).isDefault());

        BenchOptions little = unasked.withLittleMemory(true);
        assertTrue(little.littleMemory);
        assertFalse(little.isDefault());
        assertNotEquals(unasked, little);
        assertTrue(little.toString(), little.toString().endsWith(
                "the device taken for one of little memory"));
        // Kept by the options asked for after it, and keeping those asked for before.
        assertTrue(little.withTrackInfo(false).withPausedAwake(20_000).littleMemory);
        assertEquals(20_000, unasked.withPausedAwake(20_000).withLittleMemory(true)
                .pausedAwakeMs);
    }

    /**
     * The options that came each from its own piece keep one another: what a trial asks
     * of the videos leaves in place the name, the code and the kind of device a bench
     * imposes, and these leave it in place.
     */
    @Test public void whatATrialAsksOfTheVideosAndWhatABenchImposesGoTogether() throws Exception {
        BenchOptions imposed = BenchOptions.NONE.withName("MoonCast Bench")
                .withRequiredCode(true).withDeviceKind("handheld");
        BenchOptions asked = BenchOptions.NONE.withPausedAwake(20_000).withLittleMemory(true);

        BenchOptions both = imposed.withPausedAwake(20_000).withLittleMemory(true);

        assertEquals("MoonCast Bench", both.name);
        assertEquals(Boolean.TRUE, both.requireCode);
        assertEquals(DeviceKind.HANDHELD, both.deviceKind);
        assertEquals(20_000, both.pausedAwakeMs);
        assertTrue(both.littleMemory);
        assertFalse(both.isDefault());
        assertNotEquals(imposed, both);
        assertNotEquals(asked, both);
        assertNotEquals(imposed.hashCode(), both.hashCode());
        // Whichever was asked for first.
        BenchOptions round = asked.withName("MoonCast Bench").withRequiredCode(true)
                .withDeviceKind("handheld");
        assertEquals(both, round);
        assertEquals(both.hashCode(), round.hashCode());
        assertEquals(both.toString(), round.toString());
        assertTrue(both.toString(), both.toString().endsWith(", announcement name set by the bench"
                + ", the code required of every device not known"
                + ", the device taken for a handheld"
                + ", paused videos keep the device awake for 20000 ms"
                + ", the device taken for one of little memory"));
        // Taking away what one piece brought leaves what the other did.
        assertEquals(asked, both.withName(null).withRequiredCode(null).withDeviceKind(null));
        assertEquals(imposed.withPausedAwake(20_000), both.withLittleMemory(false));
        assertEquals(20_000, both.withTrackInfo(false).pausedAwakeMs);
        assertEquals(DeviceKind.HANDHELD, both.withTrackInfo(false).deviceKind);
    }
}
