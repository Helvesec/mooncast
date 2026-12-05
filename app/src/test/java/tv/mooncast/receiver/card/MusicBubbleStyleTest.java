package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static tv.mooncast.receiver.AndroidBoundaries.allocate;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;
import tv.mooncast.receiver.AndroidBoundaries;
import tv.mooncast.receiver.music.MusicGlassRecipe;
import tv.mooncast.receiver.music.MusicBubbleGlassRecipe;

/** The music bubble palette is applied only by the overlay opt-in. */
public final class MusicBubbleStyleTest {
    @Test public void theOverlayAddsTheExistingAirPlayIconWithoutChangingTextOrLayout()
            throws Exception {
        String bubble = CardSource.body("MusicCard", "public MusicCardGlassDrawable dressForBubble(");
        assertTrue(bubble.contains("getDrawable(R.drawable.music_airplay, null).mutate()"));
        assertTrue(bubble.contains("airplay.setTint(MusicScreenDrawing.TEXT)"));
        assertTrue(bubble.contains("int icon = Math.round(originView.getTextSize());"));
        assertTrue(bubble.contains("airplay.setBounds(0, 0, icon, Math.round(icon * 37.7f / 48));"));
        assertTrue(bubble.contains("originView.setCompoundDrawablesRelative(airplay, null, "
                + "null, null);"));
        assertFalse(bubble.contains("setText("));
        assertFalse(bubble.contains("setTextSize("));
        assertFalse(bubble.contains("setLayoutParams("));
        String ordinary = CardSource.body("MusicCard", "public void dressForWindow(");
        assertFalse(ordinary.contains("setCompoundDrawables"));
        assertFalse(ordinary.contains("setShadowLayer"));
    }

    @Test public void theBubbleHasABoldTitleWhiteSignsTimesAndASoftTextShadow() throws Exception {
        String bubble = CardSource.body("MusicCard", "public MusicCardGlassDrawable dressForBubble(");
        assertTrue(bubble.contains("titleView.setTypeface(CardFont.LOGO.typeface(getResources()));"));
        assertTrue(bubble.contains("new TextView[] {titleView, positionView, durationView}"));
        assertTrue(bubble.contains("text.setTextColor(MusicScreenDrawing.TEXT);"));
        assertTrue(bubble.contains("new TextView[] {originView, titleView, artistView, albumView, "
                + "positionView, durationView, stateView}"));
        assertTrue(bubble.contains("text.setShadowLayer(size * .04f, 0, size * .02f, 0x26000000)"));
        assertTrue(bubble.contains("button.setColor(0x3AFFFFFF); round.setBackground(button);"));
        assertTrue(bubble.contains("signView.setImageTintList(ColorStateList.valueOf("
                + "MusicScreenDrawing.TEXT))"));
        assertTrue(bubble.contains("progressView.colours(MusicBubbleGlassRecipe.PROGRESS, "
                + "MusicBubbleGlassRecipe.TRACK, MusicBubbleGlassRecipe.THUMB);"));
        assertEquals(0xFF63D4F4, MusicBubbleGlassRecipe.PROGRESS);
        assertEquals(0xFF80DFFC, MusicBubbleGlassRecipe.THUMB);
        assertEquals(0xFFFFFFFF, MusicScreenDrawing.TEXT);
    }

    @Test public void theBubbleEnlargesSupportingWordsAndUsesItsOwnPauseSign() throws Exception {
        String bubble = CardSource.body("MusicCard", "public MusicCardGlassDrawable dressForBubble(");
        for (String line : new String[] {"bubbleTextSize(originView, R.dimen.card_origin_size)",
                "bubbleTextSize(artistView, R.dimen.card_artist_size)",
                "bubbleTextSize(positionView, R.dimen.card_times_size)",
                "bubbleTextSize(durationView, R.dimen.card_times_size)"}) {
            assertTrue(line, bubble.contains(line));
        }
        assertTrue(bubble.contains("positionView.setTypeface(CardFont.TITLE.typeface(getResources()))"));
        assertTrue(bubble.contains("durationView.setTypeface(CardFont.TITLE.typeface(getResources()))"));
        String size = CardSource.body("MusicCard", "private void bubbleTextSize(");
        assertTrue(size.contains("text.setTextSize(TypedValue.COMPLEX_UNIT_PX, "
                + "getResources().getDimension(dimension) * MusicBubbleLayout.TEXT_SCALE)"));
        assertFalse(CardSource.body("MusicCard", "public void dressForWindow(")
                .contains("bubbleTextSize"));
        assertTrue(CardSource.body("MusicCard", "private int signOf(").contains(
                "bubbleGlass == null ? R.drawable.card_pause : R.drawable.music_pause"));
    }

    @Test public void onlyTheBubbleUsesANeutralUnknownCoverAndAWhiteNote() throws Exception {
        String bubble = CardSource.body("MusicCard", "public MusicCardGlassDrawable dressForBubble(");
        assertTrue(bubble.contains("unknown.setColors(new int[] {0x33202020, 0x55202020});"));
        assertTrue(bubble.contains("unknown.setCornerRadius(getResources().getDimension("
                + "R.dimen.card_artwork_corner)); cover.setBackground(unknown);"));
        assertTrue(bubble.contains("noteView.setImageTintList(ColorStateList.valueOf("
                + "MusicScreenDrawing.TEXT));"));
        String ordinary = CardSource.body("MusicCard", "@Override protected void onFinishInflate(");
        assertTrue(ordinary.contains("cover.setBackground(emptyCover(resources, coverCorner));"));
        assertFalse(ordinary.contains("noteView.setImageTintList"));
        assertFalse(CardSource.body("MusicCard", "public void dressForWindow(")
                .contains("cover.setBackground"));
    }

    @Test public void onlyTheBubbleTintsTheWaitingRingWithoutChangingItsMotion() throws Exception {
        String waiting = CardSource.body("MusicCard", "private void waitFor(");
        int made = waiting.indexOf("ring = ThinRingDrawable.small(getResources());");
        int white = waiting.indexOf("if (bubbleGlass != null) ring.setColorFilter("
                + "new PorterDuffColorFilter( MusicScreenDrawing.TEXT, PorterDuff.Mode.SRC_IN));");
        int shown = waiting.indexOf("waitView.setImageDrawable(ring);");
        assertTrue(waiting, made >= 0 && white > made && shown > white);
        assertTrue(waiting.contains("if (waiting) ring.start(); else ring.stop();"));
        String tint = CardSource.body("ThinRingDrawable", "@Override public void setColorFilter(");
        assertTrue(tint.contains("track.setColorFilter(filter); arc.setColorFilter(filter);"));
    }

    @Test public void aBubbleChangesAllThreeProgressPaintsWithoutChangingItsPosition()
            throws Exception {
        AndroidBoundaries runtime = new AndroidBoundaries(name ->
                name.equals("tv.mooncast.receiver.card.CardProgress"))
                .replace("android.view.View", MusicScreenClockTest.RecordingView.class)
                .replace("android.graphics.Paint", Paint.class);
        Class<?> type = runtime.loadClass("tv.mooncast.receiver.card.CardProgress");
        Class<?> paint = runtime.loadClass("android.graphics.Paint");
        Object progress = allocate(type);
        field(progress, "share", .375f);
        String[] names = {"played", "unplayed", "thumb"};
        Object[] brushes = new Object[3];
        for (int i = 0; i < names.length; i++) {
            brushes[i] = allocate(paint);
            field(progress, names[i], brushes[i]);
        }
        type.getMethod("colours", int.class, int.class, int.class).invoke(progress,
                MusicBubbleGlassRecipe.PROGRESS, MusicBubbleGlassRecipe.TRACK,
                MusicBubbleGlassRecipe.THUMB);
        int[] expected = {MusicBubbleGlassRecipe.PROGRESS, MusicBubbleGlassRecipe.TRACK,
                MusicBubbleGlassRecipe.THUMB};
        for (int i = 0; i < names.length; i++) {
            assertEquals(names[i], expected[i], paint.getField("colour").getInt(brushes[i]));
        }
        java.lang.reflect.Field share = type.getDeclaredField("share");
        share.setAccessible(true);
        assertEquals(.375f, share.getFloat(progress), .00001f);
    }

    @Test public void theBubbleKeepsTheOriginalBlueHaloAndTheHudKeepsItsOwnColours() throws Exception {
        assertEquals(0xFF3A8DFF, MusicGlassRecipe.HALO);
        assertEquals(0xFFC4E2FF, MusicGlassRecipe.HALO_RIM);
        String mark = CardSource.body("MusicCard", "public void mark(");
        assertTrue(mark.contains("halo = bubbleGlass == null ? new FocusHalo(resources) "
                + ": new FocusHalo(resources, MusicGlassRecipe.HALO, MusicGlassRecipe.HALO_RIM)"));
        String halo = new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/hud/FocusHalo.java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
        assertTrue(halo.contains("this(resources, resources.getColor(R.color.focus_halo, null), "
                + "resources.getColor(R.color.focus_halo_rim, null));"));
        assertTrue(halo.contains("this.haloColour = haloColour; this.rimColour = rimColour;"));
    }

    public static final class Paint {
        public int colour;
        public void setColor(int colour) { this.colour = colour; }
    }
}
