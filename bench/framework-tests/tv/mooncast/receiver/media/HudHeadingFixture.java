package tv.mooncast.receiver.media;

/** Snapshots for the compiled video HUD. */
public final class HudHeadingFixture {
    private HudHeadingFixture() {}

    public static Overlay of(String title, String channel, boolean waiting) {
        return new Overlay(waiting, true, false, Overlay.Hud.FULL, false, false,
                "0:01", "1:00", 16, title, true, HudTracks.UNKNOWN)
                .withHeading(new Overlay.Heading(title, channel));
    }
}
