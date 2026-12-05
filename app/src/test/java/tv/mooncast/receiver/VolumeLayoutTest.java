package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * What the layouts owe the volume a sender sets and no test of its rules can hold: the
 * column of res/layout/volume_view.xml stands against the right edge in the middle of the
 * height, takes its sizes from res/values/volume.xml and never the focus, and comes and
 * goes at once. The files are read as they are in the sources: the test runs from the
 * directory of the app module. What the screen then looks like is the proof of a trial on
 * the bench.
 */
public class VolumeLayoutTest {
    private static String source(String file) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/" + file).toPath()),
                StandardCharsets.UTF_8);
    }

    /** The opening tag of the view with {@code id} in a layout. */
    private static String tag(String layout, String id) throws Exception {
        Matcher view = Pattern.compile("<[A-Za-z.]+\\s[^<>]*android:id=\"@\\+id/" + id
                + "\"[^<>]*>").matcher(source("res/layout/" + layout));
        assertTrue("no view " + id + " in " + layout, view.find());
        return view.group();
    }

    private static String given(String layout, String id, String name) throws Exception {
        Matcher value = Pattern.compile("android:" + name + "=\"([^\"]+)\"")
                .matcher(tag(layout, id));
        assertTrue(id + " has no " + name, value.find());
        return value.group(1);
    }

    /**
     * The column is in {@code layout} once, the last child of its root {@code root}, drawn
     * over every other: nothing but the closing of the root comes after it. The root is a
     * frame, where the column takes its own place against the right edge.
     */
    private static void lastOfTheRoot(String layout, String root) throws Exception {
        String file = source("res/layout/" + layout);
        assertTrue(tag(layout, root).startsWith("<FrameLayout"));
        assertEquals(layout, 1, count(file, "@layout/volume_view"));
        assertTrue(layout + " has the column elsewhere than last in its root", Pattern.compile(
                "<include\\s+layout=\"@layout/volume_view\"\\s*/>\\s*</FrameLayout>\\s*$")
                .matcher(file).find());
    }

    private static int count(String text, String part) {
        int count = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) count++;
        return count;
    }

    @Test public void volumeReadsTheSameMeasuredBottomBandAsHudMotion() throws Exception {
        String source = source("java/tv/mooncast/receiver/volume/VolumeView.java");
        assertTrue(source.contains("getRootView().findViewById(R.id.media_hud_band)"));
        assertTrue(source.contains("sizes.withBottomBand(band.getMeasuredHeight())"));
        String hud = source("java/tv/mooncast/receiver/MediaHud.java");
        assertTrue(hud.contains("band::getHeight"));
    }

    @Test public void theColumnStandsAgainstTheRightEdgeInTheMiddleOfTheHeight()
            throws Exception {
        String column = tag("volume_view.xml", "volume");
        assertTrue(column.startsWith("<tv.mooncast.receiver.volume.VolumeView"));
        assertEquals("end|center_vertical", given("volume_view.xml", "volume", "layout_gravity"));
        assertEquals("@dimen/hud_volume_margin_end",
                given("volume_view.xml", "volume", "layout_marginEnd"));
        assertEquals("vertical", given("volume_view.xml", "volume", "orientation"));
        assertEquals("center_horizontal", given("volume_view.xml", "volume", "gravity"));
    }

    @Test public void theLineStandsOverTheButtonWithItsSignInTheMiddle() throws Exception {
        String layout = source("res/layout/volume_view.xml");
        assertTrue(layout.indexOf("@+id/volume_track") < layout.indexOf("@+id/volume_button"));
        assertEquals("@dimen/hud_volume_track_width",
                given("volume_view.xml", "volume_track", "layout_width"));
        assertEquals("@dimen/hud_volume_track_height",
                given("volume_view.xml", "volume_track", "layout_height"));
        assertEquals("@drawable/hud_volume_track",
                given("volume_view.xml", "volume_track", "background"));
        assertEquals("@dimen/hud_volume_button_size",
                given("volume_view.xml", "volume_button", "layout_width"));
        assertEquals("@dimen/hud_volume_button_size",
                given("volume_view.xml", "volume_button", "layout_height"));
        assertEquals("@dimen/hud_volume_spacing",
                given("volume_view.xml", "volume_button", "layout_marginTop"));
        assertEquals("@drawable/hud_play_ground",
                given("volume_view.xml", "volume_button", "background"));
        assertEquals("@dimen/hud_volume_sign_size",
                given("volume_view.xml", "volume_sign", "layout_width"));
        assertEquals("@dimen/hud_volume_sign_size",
                given("volume_view.xml", "volume_sign", "layout_height"));
        assertEquals("center", given("volume_view.xml", "volume_sign", "layout_gravity"));
        assertEquals("@null", given("volume_view.xml", "volume_sign", "contentDescription"));
    }

    /** No size and no colour is written in the layout: each is a value beside the HUD's. */
    @Test public void theLayoutWritesNoSizeAndNoColourOfItsOwn() throws Exception {
        String layout = source("res/layout/volume_view.xml");
        assertTrue("a size is written in the layout",
                !Pattern.compile("=\"-?[0-9.]+(dp|sp|px)\"").matcher(layout).find());
        assertTrue("a colour is written in the layout", !layout.contains("\"#"));
    }

    /**
     * Seen only when told a level, never focused nor read out; it comes and goes at once,
     * as the controls of the HUD do, and does not touch the HUD.
     */
    @Test public void itIsSeenOnlyWhenToldAndComesAndGoesAtOnce() throws Exception {
        assertEquals("invisible", given("volume_view.xml", "volume", "visibility"));
        assertEquals("false", given("volume_view.xml", "volume", "focusable"));
        assertEquals("noHideDescendants",
                given("volume_view.xml", "volume", "importantForAccessibility"));
        String view = source("java/tv/mooncast/receiver/volume/VolumeView.java");
        assertTrue(view.contains("implements VolumeFace"));
        assertTrue("the volume fades", !view.contains("animate("));
        assertTrue(!view.contains("Animator"));
        assertTrue(!view.contains("requestFocus"));
        assertTrue("the volume reaches into the HUD", !view.contains("Overlay")
                && !view.contains("MediaHud"));
    }

    /** A source with its runs of spaces and lines as one space, to find a statement whole. */
    private static String flat(String file) throws Exception {
        return source(file).replaceAll("\\s+", " ");
    }

    /**
     * What the views do with what VolumeColumn says: the struck loudspeaker for no step, the
     * other for a level; with no step the line of the screens is hidden and keeps its room,
     * so that the button stays where it was, and that of the card goes with no level. The
     * signs swapped, or the line of the screens taken away rather than hidden, left every
     * test green.
     */
    @Test public void theViewsDrawWhatTheColumnSays() throws Exception {
        String view = flat("java/tv/mooncast/receiver/volume/VolumeView.java");
        assertTrue(view.contains("line.setVisibility(column.line ? VISIBLE : INVISIBLE);"));
        assertTrue(view.contains("sign.setImageResource(column.sign == VolumeColumn.Sign.SILENT"
                + " ? R.drawable.hud_volume_off : R.drawable.hud_volume);"));
        assertEquals(1, count(view, "setVisibility(") - count(view, "line.setVisibility("));
        String card = flat("java/tv/mooncast/receiver/card/MusicCard.java");
        assertTrue(card.contains("volumeLine.setVisibility(!volume.shown ? GONE"
                + " : volume.line ? VISIBLE : INVISIBLE);"));
        assertTrue(card.contains("volumeLine.getBackground().setLevel(volume.level);"));
        assertTrue(view.contains("line.getBackground().setLevel(column.level);"));
    }

    /** See VolumeColumnTest.whatComesGoesOrChangesItsShapeIsLaidOutAnew. */
    @Test public void aColumnThatChangesItsShapeIsLaidOutAnew() throws Exception {
        String view = source("java/tv/mooncast/receiver/volume/VolumeView.java");
        assertTrue(view.contains("if (column.reshapes(seen)) requestLayout();"));
    }

    /**
     * The column takes the room its screen leaves it (VolumeRoomTest) as it is measured, on
     * every screen: its line as long as there is room for, and moved from the middle as far
     * as asked. On a screen lower than a television the whole column, centred, came over the
     * bands of the HUD.
     */
    @Test public void theColumnTakesTheRoomOfItsScreenAsItIsMeasured() throws Exception {
        String view = source("java/tv/mooncast/receiver/volume/VolumeView.java");
        assertTrue(view.contains("VolumeRoom now = VolumeRoom.of(sizes, MeasureSpec.getSize(heightSpec));"));
        assertTrue(view.contains("line.getLayoutParams().height = room.line;"));
        assertTrue(view.contains("topMargin = room.line > 0 ? spacing : 0;"));
        assertTrue(view.contains(
                "setPadding(0, Math.max(0, 2 * room.shift), 0, Math.max(0, -2 * room.shift));"));
        // What is drawn is what VolumeRoom.drawn says, beside the card of a sound and beside
        // a panel of the HUD, told again as it is measured.
        assertTrue(view.matches("(?s).*private void showSeen\\(\\) \\{\\s*"
                + "boolean laidOut = getWidth\\(\\) != 0;\\s*"
                + "boolean drawn = VolumeRoom\\.drawn\\(seen\\.shown, room, sizes, laidOut, "
                + "getLeft\\(\\),\\s*getRight\\(\\), glassStart, glassEnd\\) "
                + "&& VolumeRoom\\.drawn\\(seen\\.shown, room, sizes,\\s*laidOut, getLeft\\(\\), "
                + "getRight\\(\\), panel\\.start, panel\\.end\\);\\s*"
                + "setVisibility\\(drawn \\? VISIBLE : INVISIBLE\\);\\s*\\}.*"));
        assertTrue(view.matches("(?s).*protected void onMeasure\\(int widthSpec, "
                + "int heightSpec\\) \\{.*?if \\(MeasureSpec\\.getMode\\(heightSpec\\) "
                + "!= MeasureSpec\\.UNSPECIFIED\\) \\{[^}]*if \\(!now\\.equals\\(room\\)\\) \\{"
                + "\\s*room = now;\\s*fit\\(now\\);\\s*\\}.*"));
        assertTrue(view.matches("(?s).*private void fit\\(VolumeRoom room\\) \\{[^}]*"
                + "showSeen\\(\\);\\s*\\}.*"));
        assertTrue(view.matches("(?s).*public void keepClearOf\\(float start, float end\\) \\{"
                + "\\s*glassStart = start;\\s*glassEnd = end;\\s*showSeen\\(\\);\\s*\\}.*"));
        // The room is made of the values of the HUD that VolumeValuesTest reads, in its order:
        // the row of indications as media_hud.xml lays it, one above the other under 600 dp
        //.
        StringBuilder made = new StringBuilder(
                "(?s).*private static VolumeRoom\\.Sizes sizesOf\\(Resources resources\\) \\{"
                        + "\\s*return VolumeRoom\\.Sizes\\.ofHud\\(");
        for (String value : new String[] {"hud_top_padding_vertical", "hud_icon_box",
                "hud_band_padding_vertical", "hud_play_size", "hud_band_spacing",
                "hud_fit_quick_row_height", "hud_volume_button_size", "hud_volume_spacing",
                "hud_volume_track_height", "hud_volume_track_least_height"}) {
            made.append("\\s*resources\\.getDimension\\(R\\.dimen\\.").append(value)
                    .append("\\)[,)]");
        }
        assertTrue(view.matches(made.append(";.*").toString()));
        assertTrue(view.contains("sizes = sizesOf(resources);"));
        assertTrue(source("res/layout/media_hud.xml").contains(
                "android:id=\"@+id/media_hud_quick\"\n"
                + "                android:layout_width=\"match_parent\"\n"
                + "                android:layout_height=\"wrap_content\""));
    }

    /**
     * A telephone that turns keeps its screen, and the column its view: the bands of the
     * HUD it keeps clear of are taken again, as MediaHud takes its own, and its room
     * measured again. Read once, a telephone turned from its side kept the band of a wide
     * screen, 35 dp short.
     */
    @Test public void aTurnedScreenGivesTheColumnTheBandsOfTheHudAgain() throws Exception {
        String view = flat("java/tv/mooncast/receiver/volume/VolumeView.java");
        assertTrue(view.contains("protected void onConfigurationChanged(Configuration changed) {"
                + " super.onConfigurationChanged(changed); sizes = sizesOf(getResources());"
                + " room = null; requestLayout(); }"));
    }

    /** The volume column stays clear of the music panel whenever the screen is laid out. */
    @Test public void theColumnIsNotDrawnOverTheCardOfTheMusic() throws Exception {
        String screen = flat("java/tv/mooncast/receiver/MusicActivity.java");
        assertTrue(screen.contains("volume = findViewById(R.id.volume);"));
        assertTrue(screen.indexOf("volume = findViewById(R.id.volume);")
                < screen.indexOf("card.addOnLayoutChangeListener("));
        assertTrue(screen.contains("volume.keepClearOf(card.getWidth() * .17f, "
                + "card.getWidth() * .83f)"));
        assertEquals(1, count(screen, "volume.keepClearOf("));
        assertEquals("match_parent", given("music_activity.xml", "music_content", "layout_width"));
        String geometry = source("java/tv/mooncast/receiver/card/MusicScreenDrawing.java");
        assertTrue(geometry.contains("new Box(width * .17f, height * .67f, width * .83f,"));
        // Both edges matter: right-to-left layouts put the column before the panel.
        String view = source("java/tv/mooncast/receiver/volume/VolumeView.java");
        assertTrue(view.contains("public void keepClearOf(float start, float end) {"));
        assertTrue(view.contains("getRight(), glassStart, glassEnd) && VolumeRoom.drawn("));
    }

    /**
     * On the screen of a video, the card of a sound in the middle of its scene, where no card
     * can be laid over the other apps: the column is not drawn over it, as it was on a
     * telephone, upright or on its side. The screen tells the
     * column where the glass is while the scene of the sound is seen, and that nothing is in
     * the way wherever that scene goes, else the column stayed hidden over the next video.
     */
    @Test public void theColumnIsNotDrawnOverTheCardOfASound() throws Exception {
        // The card in the middle of the scene of the sound tells where its glass is, each time
        // it fits it, as it did for the screen of the music before that card became a window.
        String centred = source("java/tv/mooncast/receiver/card/CentredCard.java");
        assertTrue(centred.contains("float middle = card.getLeft() + card.getWidth() / 2f;"));
        assertTrue(centred.contains("glass.at(VolumeRoom.startOf(middle, scale, glassWidth),"));
        assertTrue(centred.contains("VolumeRoom.endOf(middle, scale, glassWidth));"));
        assertTrue(centred.indexOf("glass.at(")
                < centred.indexOf("if (scale == card.getScaleX()) return;"));
        String screen = flat("java/tv/mooncast/receiver/MediaActivity.java");
        assertTrue(screen.contains("soundCard = new CentredCard(soundView, overlays.soundCard(),"
                + " this::soundGlassAt);"));
        assertTrue(screen.indexOf("volume = findViewById(R.id.volume);")
                < screen.indexOf("soundCard = new CentredCard("));
        assertTrue(screen.matches(".*private void soundGlassAt\\(float start, float end\\) \\{ "
                + "soundGlass = new VolumeRoom\\.Avoided\\(start, end\\); keepVolumeClear\\(\\); "
                + "\\}.*"));
        assertTrue(screen.matches(".*private void keepVolumeClear\\(\\) \\{ volume\\.keepClearOf"
                + "\\(soundGlass\\.whileSeen\\(soundView\\.getVisibility\\(\\) == View\\.VISIBLE"
                + "\\)\\); \\}.*"));
        // Each place the scene of the sound comes or goes tells the column at once.
        for (String place : new String[] {"public void onVideo() {",
                "public void onSoundOnly(boolean soundOnly) {", "public void onPhoto(Bitmap shown) {"}) {
            int at = screen.indexOf(place);
            assertTrue(place, at >= 0);
            String body = screen.substring(at, screen.indexOf(" } ", at));
            assertTrue(place, body.matches(".*soundView\\.setVisibility\\([^;]*\\); "
                    + "keepVolumeClear\\(\\);.*"));
        }
        assertEquals(4, count(screen, "keepVolumeClear();"));
        String view = flat("java/tv/mooncast/receiver/volume/VolumeView.java");
        assertTrue(view.contains("public void keepClearOf(VolumeRoom.Avoided avoided) { "
                + "keepClearOf(avoided.start, avoided.end); }"));
        assertTrue(view.contains("private float glassStart = VolumeRoom.Avoided.NOTHING.start;"));
        assertTrue(view.contains("private float glassEnd = VolumeRoom.Avoided.NOTHING.end;"));
    }

    /** Over a video, a photo and a sound, the HUD included. */
    @Test public void theMediaScreenHasTheColumnOverAllElse() throws Exception {
        lastOfTheRoot("media_activity.xml", "media_root");
        String screen = source("java/tv/mooncast/receiver/MediaActivity.java");
        assertTrue(screen.contains("service.volumes().read(volume);"));
        assertTrue(screen.contains("service.volumes().leave(volume);"));
    }

    /** Over the picture of a mirrored screen, also when it is seen again from under a video. */
    @Test public void theMirrorScreenHasTheColumnOverItsPicture() throws Exception {
        lastOfTheRoot("mirror_activity.xml", "mirror_root");
        String screen = source("java/tv/mooncast/receiver/MirrorActivity.java");
        assertEquals(2, count(screen, "service.volumes().read(volume);"));
        assertTrue(screen.contains("service.volumes().leave(volume);"));
    }

    /** On the screen of the music, beside its card, also when it is seen again. */
    @Test public void theMusicScreenHasTheColumnBesideItsCard() throws Exception {
        lastOfTheRoot("music_activity.xml", "music_root");
        String screen = source("java/tv/mooncast/receiver/MusicActivity.java");
        assertEquals(2, count(screen, "service.volumes().read(volume);"));
        assertTrue(screen.contains("service.volumes().leave(volume);"));
    }

    /**
     * In the card laid over the other apps, a line beside its round, last in the card and
     * gone until it is told a level: the card at rest is as it was. The window reads the
     * volume once the card is laid and leaves it when the card is taken away.
     */
    @Test public void theCardOverTheOtherAppsHasALineBesideItsRound() throws Exception {
        String card = source("res/layout/music_card.xml");
        assertTrue(card.indexOf("@+id/music_round") < card.indexOf("@+id/music_volume"));
        assertTrue(Pattern.compile("android:id=\"@\\+id/music_volume\"[^<>]*/>\\s*"
                + "</tv.mooncast.receiver.card.MusicCard>").matcher(card).find());
        assertEquals("gone", given("music_card.xml", "music_volume", "visibility"));
        assertEquals("@dimen/volume_card_track_width",
                given("music_card.xml", "music_volume", "layout_width"));
        assertEquals("@dimen/volume_card_track_height",
                given("music_card.xml", "music_volume", "layout_height"));
        assertEquals("@dimen/volume_card_spacing",
                given("music_card.xml", "music_volume", "layout_marginStart"));
        assertEquals("@drawable/volume_card_track",
                given("music_card.xml", "music_volume", "background"));
        String window = source("java/tv/mooncast/receiver/MusicCardWindow.java");
        assertTrue(window.indexOf("if (!window.show()) {")
                < window.indexOf("volumes.read(card);"));
        assertTrue(window.matches("(?s).*public void onMusicEnded\\(\\) \\{[^}]*"
                + "volumes\\.leave\\(card\\);[^}]*corner\\.leave\\(\\);.*"));
        assertTrue(source("java/tv/mooncast/receiver/SessionCards.java").contains(
                "musicCard = new MusicCardWindow(context, main, music, soundPlaying, volumes,"));
        assertTrue(source("java/tv/mooncast/receiver/card/MusicCard.java")
                .contains("implements VolumeFace"));
    }

    /**
     * A sound handed over by its address, in the card of the music laid over the other apps,
     * shows the volume as the music does: the window reads it once the card is laid and leaves
     * it as the card is taken away, and the round of a sound shows the loudspeaker through the
     * rule of the card ({@code CardVolume}), its ring of a wait first. The card of a sound showed
     * nothing of a volume set while it played.
     */
    @Test public void theCardOfASoundOverTheOtherAppsShowsTheVolume() throws Exception {
        String window = source("java/tv/mooncast/receiver/SoundCardWindow.java");
        int laid = window.indexOf("if (!window.show()) {");
        assertTrue(laid >= 0 && laid < window.indexOf("volumes.read(card);"));
        assertTrue(window.matches("(?s).*public void lift\\(\\) \\{[^}]*"
                + "volumes\\.leave\\(card\\);[^}]*corner\\.leave\\(\\);.*"));
        // The service makes the cards through SessionCards (ReceiverServiceSurfaceTest).
        assertTrue(source("java/tv/mooncast/receiver/SessionCards.java")
                .replaceAll("\\s+", " ").contains(
                "soundCard = new SoundCardWindow(context, main, sender, volumes, "
                        + "(order, heldMs) -> media.onSessionOrder(order, true, heldMs), log);"));
        String card = source("java/tv/mooncast/receiver/card/MusicCard.java");
        assertTrue(card.matches("(?s).*public void showSound\\(SoundFace face, String sender\\) \\{"
                + ".*waitFor\\(face\\.sign == SoundFace\\.Sign\\.WAIT\\);\\s*"
                + "if \\(face\\.sign != SoundFace\\.Sign\\.WAIT\\) \\{\\s*"
                + "musicSign = face\\.sign == SoundFace\\.Sign\\.PLAY \\? MusicFace\\.Sign\\.PLAY"
                + "\\s*: MusicFace\\.Sign\\.PAUSE;\\s*showSign\\(\\);\\s*\\}.*"));
    }

    /**
     * One board of the volume for the whole service: the one the screens read through
     * {@code volumes()} is the one the cards laid over the other apps are given, and the one
     * the session tells. SessionCards and SessionDesk take it as a parameter, so only the
     * service can hold that it is its own. With a second board the cards showed no volume,
     * and the column was no longer hidden under the card of a code or a failure.
     */
    @Test public void theServiceGivesItsOwnBoardOfTheVolumeToTheCards() throws Exception {
        String service = source("java/tv/mooncast/receiver/ReceiverService.java");
        assertEquals(1, count(service, "new VolumeBoard("));
        assertEquals(1, count(service, "volumes = new VolumeBoard("));
        assertTrue(service.matches("(?s).*VolumeBoard volumes\\(\\) \\{\\s*return volumes;\\s*\\}.*"));
        Matcher cards = Pattern.compile("new SessionCards\\(([^;]*)\\);").matcher(service);
        assertTrue(cards.find());
        assertTrue(cards.group(1), cards.group(1).matches("(?s).*,\\s*volumes$"));
        Matcher desk = Pattern.compile("new SessionDesk\\(([^;]*)\\);").matcher(service);
        assertTrue(desk.find());
        assertTrue(desk.group(1), desk.group(1).matches("(?s).*,\\s*volumes,.*"));
    }

    /**
     * The line of the card takes no room in its row: it stands in the padding after the
     * round, which the card does not cut, and its end margin gives back all it takes. Beside
     * the round it narrowed the words by 21.6 dp at each change and moved the round left by
     * as much.
     */
    @Test public void theLineOfTheCardTakesNoRoomInTheRow() throws Exception {
        assertEquals("false", given("music_card.xml", "music_card", "clipToPadding"));
        assertTrue(!tag("music_card.xml", "music_volume").contains("layout_marginEnd"));
        String card = source("java/tv/mooncast/receiver/card/MusicCard.java");
        assertTrue(card.contains("MarginLayoutParams line = (MarginLayoutParams) "
                + "volumeLine.getLayoutParams();"));
        assertTrue(card.contains("line.setMarginEnd(-(line.width + line.getMarginStart()));"));
    }
}
