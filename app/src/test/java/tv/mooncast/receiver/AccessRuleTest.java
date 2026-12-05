package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverConfig;
import tv.mooncast.receiver.airplay.ReceiverIdentity;
import tv.mooncast.receiver.protocol.PairingCodeListener;

/** The rule of access the app starts its receiver core with. */
public class AccessRuleTest {
    private static final PairingCodeListener SCREEN = new PairingCodeListener() {
        @Override public void onCodeShown(String code) {}
        @Override public void onCodeHidden() {}
    };

    /** What the core announces when the app asks it for {@code codeRequired}. */
    static long statusFlags(boolean codeRequired) {
        return ReceiverConfig.builder("MoonCast", ReceiverIdentity.generate())
                .pairingCodes(SCREEN).requirePairingCode(codeRequired).build().statusFlags();
    }

    /**
     * The rule since an iPhone was seen to pair by the code, be served with it required,
     * and come back without one (16 November 2026). Whoever turns the constant back turns
     * this test with it, and says in the same commit why.
     */
    @Test public void theCodeIsRequiredOfEveryDeviceTheReceiverDoesNotKnow() {
        assertTrue(AccessRule.CODE_REQUIRED);
        assertEquals(0x204L, statusFlags(AccessRule.CODE_REQUIRED));
        assertEquals("Access: the code is required of every device not known"
                + " (the rule of the app)", AccessRule.told(null));
    }

    @Test public void aBenchImposesTheCodeOrNoneAndOtherwiseTheRuleStands() {
        assertEquals(AccessRule.CODE_REQUIRED, AccessRule.codeRequired(null));
        assertTrue(AccessRule.codeRequired(true));
        assertFalse(AccessRule.codeRequired(false));
        assertEquals(0x204L, statusFlags(AccessRule.codeRequired(
                BenchOptions.NONE.withRequiredCode(true).requireCode)));
        assertEquals(0x4L, statusFlags(AccessRule.codeRequired(
                BenchOptions.NONE.withRequiredCode(false).requireCode)));
        assertEquals(statusFlags(AccessRule.CODE_REQUIRED),
                statusFlags(AccessRule.codeRequired(BenchOptions.NONE.requireCode)));
    }

    /** The journal tells the rule a core runs under apart from the one a bench imposed. */
    @Test public void theJournalTellsWhatIsRequiredAndWhoDecidedIt() {
        assertEquals("Access: the code is required of every device not known"
                + " (imposed by a bench)", AccessRule.told(true));
        assertEquals("Access: no code is required of any device (imposed by a bench)",
                AccessRule.told(false));
        assertTrue(AccessRule.told(null), AccessRule.told(null)
                .endsWith(" (the rule of the app)"));
        assertEquals(AccessRule.CODE_REQUIRED,
                AccessRule.told(null).startsWith("Access: the code is required"));
    }

    @Test public void theCoreTakesTheRuleOnceItIsTurned() {
        assertEquals(0x204L, statusFlags(true));
    }
}
