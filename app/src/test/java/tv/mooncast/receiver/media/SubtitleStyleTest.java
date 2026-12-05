package tv.mooncast.receiver.media;

import static org.junit.Assert.*;

import org.junit.Test;
import tv.mooncast.receiver.media.SubtitleStyle.Appearance;
import tv.mooncast.receiver.media.SubtitleStyle.Colour;
import tv.mooncast.receiver.media.SubtitleStyle.Size;

/** The look of subtitles the viewer sets: the settings of the reference player. */
public final class SubtitleStyleTest {
    private static final float NEAR = 0.0001f;

    @Test public void theDefaultIsMediumWhiteOnADarkPlateAtTodaysSize() {
        SubtitleStyle style = SubtitleStyle.DEFAULT;
        assertEquals(Size.MEDIUM, style.size);
        assertEquals(Appearance.DARK, style.appearance);
        assertEquals(1f, style.scale(), NEAR);
        assertEquals(0xFFFFFFFF, style.words());
        assertEquals("black at 72 %", 0xB8000000, style.plate());
        assertFalse(style.hasShadow());
        // What the custom look starts from.
        assertEquals(Colour.WHITE, style.text);
        assertEquals(Colour.BLACK, style.background);
        assertEquals(75, style.opacity);
        assertTrue(style.shadow);
    }

    @Test public void theSizesAreThePointsOfTheReferencePlayerToItsMedium() {
        assertEquals(17, Size.SMALL.points);
        assertEquals(21, Size.MEDIUM.points);
        assertEquals(26, Size.LARGE.points);
        assertEquals(32, Size.EXTRA_LARGE.points);
        assertEquals(17f / 21, SubtitleStyle.DEFAULT.with(Size.SMALL).scale(), NEAR);
        assertEquals(32f / 21, SubtitleStyle.DEFAULT.with(Size.EXTRA_LARGE).scale(), NEAR);
    }

    @Test public void eachLookGivesItsColoursPlateAndShadow() {
        SubtitleStyle shadow = SubtitleStyle.DEFAULT.with(Appearance.SHADOW);
        assertEquals(0xFFFFFFFF, shadow.words());
        assertEquals("no plate", 0, shadow.plate() >>> 24);
        assertTrue(shadow.hasShadow());
        SubtitleStyle yellow = SubtitleStyle.DEFAULT.with(Appearance.YELLOW);
        assertEquals(0xFFFFFF00, yellow.words());
        assertEquals(0xB8000000, yellow.plate());
        assertFalse(yellow.hasShadow());
        SubtitleStyle custom = SubtitleStyle.DEFAULT.with(Appearance.CUSTOM)
                .withText(Colour.CYAN).withBackground(Colour.BLUE).withOpacity(50)
                .withShadow(false);
        assertEquals(0xFF80DEEA, custom.words());
        assertEquals(0x8090CAF9, custom.plate());
        assertFalse(custom.hasShadow());
        assertTrue(custom.withShadow(true).hasShadow());
        assertEquals(0xFF505050, custom.withBackground(Colour.GREY).withOpacity(100).plate());
    }

    @Test public void aLookChosenAfterTheCustomOneKeepsWhatTheCustomOneWasSetTo() {
        SubtitleStyle custom = new SubtitleStyle(Size.LARGE, Appearance.CUSTOM, Colour.PINK,
                Colour.GREEN, 25, false);
        SubtitleStyle dark = custom.with(Appearance.DARK);
        assertEquals(0xFFFFFFFF, dark.words());
        assertEquals(0xB8000000, dark.plate());
        assertEquals(custom, dark.with(Appearance.CUSTOM));
    }

    @Test public void aStyleIsReadBackAsItWasSaved() {
        for (Size size : Size.values()) {
            for (Appearance appearance : Appearance.values()) {
                for (Colour colour : Colour.values()) {
                    for (int opacity : SubtitleStyle.OPACITIES) {
                        SubtitleStyle style = new SubtitleStyle(size, appearance, colour,
                                Colour.values()[(colour.ordinal() + 3) % 8], opacity,
                                opacity % 50 == 0);
                        assertEquals(style, SubtitleStyle.decode(style.encode()));
                    }
                }
            }
        }
        assertEquals("size=MEDIUM;appearance=DARK;text=WHITE;background=BLACK;opacity=75;"
                + "shadow=true", SubtitleStyle.DEFAULT.encode());
    }

    @Test public void nothingSavedOrABrokenLineIsTheDefaultSettingBySetting() {
        assertEquals(SubtitleStyle.DEFAULT, SubtitleStyle.decode(null));
        assertEquals(SubtitleStyle.DEFAULT, SubtitleStyle.decode(""));
        assertEquals(SubtitleStyle.DEFAULT, SubtitleStyle.decode("not a style"));
        assertEquals(SubtitleStyle.DEFAULT, SubtitleStyle.decode(
                "size=HUGE;appearance=bad;text=#123;background=;opacity=lots;shadow=maybe"));
        SubtitleStyle partly = SubtitleStyle.decode("appearance=YELLOW;size=SMALL;colour=RED");
        assertEquals(SubtitleStyle.DEFAULT.with(Appearance.YELLOW).with(Size.SMALL), partly);
        assertFalse(SubtitleStyle.decode("shadow=false").shadow);
    }

    @Test public void anOpacityIsHeldWithinZeroAndAHundred() {
        assertEquals(100, SubtitleStyle.decode("opacity=900").opacity);
        assertEquals(0, SubtitleStyle.decode("opacity=-50").opacity);
        assertEquals(100, SubtitleStyle.DEFAULT.withOpacity(101).opacity);
        assertEquals(0, SubtitleStyle.DEFAULT.withOpacity(-1).opacity);
        SubtitleStyle seen = SubtitleStyle.DEFAULT.with(Appearance.CUSTOM).withOpacity(400);
        assertEquals(0xFF000000, seen.plate());
    }
}
