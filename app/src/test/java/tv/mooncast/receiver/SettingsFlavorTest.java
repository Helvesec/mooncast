package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The flavor of the settings of Android TV, from the text of their resource: "Classic" was read on the Philips
 * 55OLED807 and on the emulator of Android TV, "Vendor" on the image Google TV of the SDK.
 */
public class SettingsFlavorTest {
    /** The four texts the settings write, each its flavor. */
    @Test public void theFourTextsAreTheirFlavors() {
        assertEquals(SettingsFlavor.CLASSIC, SettingsFlavor.of("Classic"));
        assertEquals(SettingsFlavor.TWO_PANEL, SettingsFlavor.of("TwoPanel"));
        assertEquals(SettingsFlavor.X, SettingsFlavor.of("X"));
        assertEquals(SettingsFlavor.VENDOR, SettingsFlavor.of("Vendor"));
    }

    /**
     * Empty, absent, of another case, or of no flavor: unknown, taken for Classic, the safe
     * side, where no link of the settings is tried before Android 13.
     */
    @Test public void anyOtherTextIsUnknownAndTakenForClassic() {
        for (String text : new String[] {"", null, "vendor", "VENDOR", "x", "classic",
            "twopanel", " Vendor", "Vendor ", "Two Panel", "Google"}) {
            assertEquals(String.valueOf(text), SettingsFlavor.UNKNOWN, SettingsFlavor.of(text));
        }
        assertFalse(SettingsFlavor.UNKNOWN.opensTheLinks());
        assertFalse(SettingsFlavor.CLASSIC.opensTheLinks());
    }

    /** The links of the settings to Accessibility open on X and Vendor alone. */
    @Test public void onlyXAndVendorOpenTheLinks() {
        for (SettingsFlavor flavor : SettingsFlavor.values()) {
            assertEquals(flavor.toString(),
                    flavor == SettingsFlavor.X || flavor == SettingsFlavor.VENDOR,
                    flavor.opensTheLinks());
        }
        assertTrue(SettingsFlavor.of("Vendor").opensTheLinks());
    }
}
