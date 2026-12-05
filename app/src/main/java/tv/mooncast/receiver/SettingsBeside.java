package tv.mooncast.receiver;

/**
 * Where the home card waits while the settings "Ouvrir les réglages" opened lie over the home
 * screen, without Android. Android TV opens its settings in a panel at the right of the
 * screen, and the home screen stays drawn at its left: 720 of 1920 pixels on the emulator of
 * the bench, which left the end of the title and of every step of the card, centred, under
 * the panel; the viewer had to follow the steps from memory. While the viewer is there, the card stands in the
 * middle of the part of the screen a panel {@link #PANEL_DP} wide leaves free, whole, with its
 * words; back from there, in the middle again.
 *
 * <p>Where it would not stand whole in that part with its gutters (a telephone), it stays in
 * the middle: nothing changes. Settings that cover the whole screen cover it wherever it is.
 */
final class SettingsBeside {
    /**
     * How wide a panel of the settings may be, in dp: the settings of Android TV
     * (com.android.tv.settings) give theirs 360 dp ({@code lb_settings_pane_width}, read in
     * the resources of the emulator of the bench, Android 16), 720 pixels at 2 pixels a dp;
     * taken larger to be sure.
     */
    static final float PANEL_DP = 400;

    private SettingsBeside() {}

    /**
     * How far right of the middle of a screen {@code screen} pixels wide the window of a
     * card {@code card} pixels wide stands while a panel {@code panel} pixels wide lies at the
     * right of the screen, keeping {@code gutter} free on each side of the card: below 0, left
     * of the middle; 0 where it would not stand whole beside the panel.
     */
    static int offset(int screen, int card, int gutter, int panel) {
        int free = screen - panel;
        if (card <= 0 || card + 2 * gutter > free) return 0;
        // The middle of the free part, less the middle of the screen.
        return Math.round((free - screen) / 2f);
    }
}
