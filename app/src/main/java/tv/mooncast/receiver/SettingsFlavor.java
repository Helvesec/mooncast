package tv.mooncast.receiver;

/**
 * The flavor of the settings of Android TV ({@link RemoteScreens#TV_SETTINGS}), as the text of
 * their resource {@code config_tvSettingsFlavor} names it: Classic, TwoPanel, X or Vendor.
 * It says which of their
 * screens open to an app. Their links to Accessibility (oemlink) admit X and Vendor only: on
 * another flavor such a screen writes "Activity is not supported in current flavor" and
 * closes as it is made, drawing nothing (fact 3, seen on the Philips 55OLED807, Classic).
 * From Android 13 the list of Accessibility opens on every flavor; the page of a setting stays
 * for X and Vendor (facts 16 and 17).
 *
 * <p>A text unread, empty or of no flavor is {@link #UNKNOWN}, taken for Classic, as the
 * settings take it themselves. So is a flavor written in another case: the safe side, where
 * no link is tried before Android 13. Nothing of Android here: the text is read by
 * {@link SettingScreens}.
 */
enum SettingsFlavor {
    CLASSIC("Classic"),
    TWO_PANEL("TwoPanel"),
    X("X"),
    VENDOR("Vendor"),
    /** Unread, empty, or a text of no flavor: as Classic. */
    UNKNOWN(null);

    /** The text the settings write for this flavor; null for {@link #UNKNOWN}. */
    final String text;

    SettingsFlavor(String text) {
        this.text = text;
    }

    /** The flavor {@code text} names, as written; {@link #UNKNOWN} for null or any other. */
    static SettingsFlavor of(String text) {
        for (SettingsFlavor flavor : values()) {
            if (flavor.text != null && flavor.text.equals(text)) return flavor;
        }
        return UNKNOWN;
    }

    /** Whether the links of the settings to Accessibility open on this flavor: X and Vendor. */
    boolean opensTheLinks() {
        return this == X || this == VENDOR;
    }
}
