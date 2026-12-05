package tv.mooncast.receiver.media;

import static org.junit.Assert.*;
import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackStatus;

/** The remote in the side panel of the subtitles and its pages, without a screen. */
public final class CaptionPanelTest {
    private static final TelevisionTracks.Kind S = TelevisionTracks.Kind.SUBTITLES;
    private final SenderTracks sender = new SenderTracks();
    private final TelevisionTracks tracks = sender.television();
    private final CaptionPanel panel = new CaptionPanel();
    private int applied;
    private final TelevisionTracks.Backend backend = () -> applied++;
    private final List<SubtitleStyle> saved = new ArrayList<>();
    private final CaptionPanel.Styles styles = saved::add;

    private void catalog(String shown) {
        tracks.attach(backend);
        tracks.catalog(backend, S, List.of(
                new TelevisionTracks.Choice(S, "s:fr", 0, "fr", null, false, false,
                        tracks.video()),
                new TelevisionTracks.Choice(S, "s:en", 0, "en", null, false, false,
                        tracks.video())), shown);
    }

    @Test public void itOpensOnTheSubtitlesShownAndArrowsStayWithinItsRows() {
        catalog("s:en");
        panel.open(tracks.menu(S), SubtitleStyle.DEFAULT);
        assertTrue(panel.available());
        assertEquals(CaptionPanel.Page.SUBTITLES, panel.page());
        assertEquals("Off, two subtitles, Size and Appearance", 5, panel.rows());
        assertEquals(3, panel.sizeRow());
        assertEquals(4, panel.appearanceRow());
        assertEquals(2, panel.cursor());
        assertTrue(panel.chosen(2));
        panel.key(KeyEvent.KEYCODE_DPAD_DOWN, tracks, styles);
        panel.key(KeyEvent.KEYCODE_DPAD_DOWN, tracks, styles);
        panel.key(KeyEvent.KEYCODE_DPAD_DOWN, tracks, styles);
        assertEquals(4, panel.cursor());
        for (int i = 0; i < 6; i++) panel.key(KeyEvent.KEYCODE_DPAD_UP, tracks, styles);
        assertEquals(0, panel.cursor());
        assertEquals(0, applied);
        assertTrue(saved.isEmpty());
    }

    @Test public void okAppliesTheHighlightedRowAndThePanelStaysOpen() {
        catalog(null);
        panel.open(tracks.menu(S), SubtitleStyle.DEFAULT);
        assertEquals("Off is first and shown", 0, panel.cursor());
        panel.key(KeyEvent.KEYCODE_DPAD_DOWN, tracks, styles);
        assertTrue(panel.key(KeyEvent.KEYCODE_DPAD_CENTER, tracks, styles));
        assertTrue(panel.open());
        assertEquals(1, applied);
        assertEquals("fr", tracks.resolved(S).language);
        panel.key(KeyEvent.KEYCODE_DPAD_DOWN, tracks, styles);
        assertTrue(panel.key(KeyEvent.KEYCODE_ENTER, tracks, styles));
        assertEquals("en", tracks.resolved(S).language);
    }

    @Test public void backClosesWithoutCommittingTheHighlightedRow() {
        catalog(null);
        panel.open(tracks.menu(S), SubtitleStyle.DEFAULT);
        panel.key(KeyEvent.KEYCODE_DPAD_DOWN, tracks, styles);
        assertTrue(panel.back());
        assertFalse(panel.open());
        assertFalse(panel.back());
        assertEquals(0, applied);
        assertNull(tracks.resolved(S));
    }

    @Test public void withoutSubtitlesTheirRowCannotBeChosenAndSizeHasTheHighlight() {
        tracks.attach(backend);
        tracks.catalog(backend, S, List.of(), null);
        panel.open(tracks.menu(S), SubtitleStyle.DEFAULT);
        assertTrue(panel.open());
        assertFalse(panel.available());
        assertEquals(3, panel.rows());
        assertFalse(panel.enabled(0));
        assertTrue(panel.enabled(1));
        assertFalse(panel.chosen(0));
        assertEquals(panel.sizeRow(), panel.cursor());
        panel.key(KeyEvent.KEYCODE_DPAD_UP, tracks, styles);
        assertEquals("the row that says so is passed over", 1, panel.cursor());
        panel.touched(0, tracks, styles);
        assertEquals(1, panel.cursor());
        panel.key(KeyEvent.KEYCODE_DPAD_DOWN, tracks, styles);
        assertEquals(2, panel.cursor());
        assertTrue(panel.key(KeyEvent.KEYCODE_DPAD_CENTER, tracks, styles));
        assertEquals(CaptionPanel.Page.APPEARANCE, panel.page());
        assertEquals(0, applied);
    }

    @Test public void aNewCatalogKeepsTheHighlightOnTheSameSubtitles() {
        catalog(null);
        panel.open(tracks.menu(S), SubtitleStyle.DEFAULT);
        panel.key(KeyEvent.KEYCODE_DPAD_DOWN, tracks, styles);
        panel.key(KeyEvent.KEYCODE_DPAD_DOWN, tracks, styles);
        // The sender shows French meanwhile: the mark moves, the highlight stays on English.
        catalog("s:fr");
        panel.refresh(tracks.menu(S));
        assertEquals(2, panel.cursor());
        assertEquals(1, panel.entries().selected);
        tracks.catalog(backend, S, List.of(), null);
        panel.refresh(tracks.menu(S));
        assertEquals(panel.sizeRow(), panel.cursor());
        catalog("s:en");
        panel.refresh(tracks.menu(S));
        assertEquals("on the same row after the subtitles", 3, panel.sizeRow());
        assertEquals(3, panel.cursor());
    }

    @Test public void noOtherPlaybackKeyEscapesAndTheHudStaysUp() {
        catalog(null);
        panel.open(tracks.menu(S), SubtitleStyle.DEFAULT);
        for (int key : new int[] {KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND,
                KeyEvent.KEYCODE_MEDIA_STOP}) {
            assertTrue(panel.key(key, tracks, styles));
        }
        assertFalse(panel.key(KeyEvent.KEYCODE_BUTTON_A, tracks, styles));
        assertEquals(0, panel.cursor());
        OverlayRules rules = new OverlayRules();
        rules.at(0, PlaybackStatus.PAUSED, 0, 60_000, "Movie", false);
        Overlay later = rules.at(60_000, PlaybackStatus.PAUSED, 1_000, 60_000, "Movie", false);
        assertEquals(Overlay.Hud.FULL, panel.hold(later).hud);
        assertTrue(panel.hold(later).paused);
        panel.close();
        assertSame(later, panel.hold(later));
        assertEquals(0, applied);
    }

    @Test public void thePlayKeysPlayAndPauseOnEveryPageWhichStaysAsItIs() {
        catalog(null);
        panel.open(tracks.menu(S), SubtitleStyle.DEFAULT);
        down(1);
        ok();
        assertEquals("fr", tracks.resolved(S).language);
        int[] play = {KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY,
                KeyEvent.KEYCODE_MEDIA_PAUSE};
        for (int key : play) {
            assertFalse("left to the video", panel.key(key, tracks, styles));
            assertTrue(panel.open());
            assertEquals(CaptionPanel.Page.SUBTITLES, panel.page());
            assertEquals(1, panel.cursor());
        }
        down(2);
        ok();
        assertEquals(CaptionPanel.Page.SIZE, panel.page());
        down(1);
        for (int key : play) {
            assertFalse(panel.key(key, tracks, styles));
            assertEquals(CaptionPanel.Page.SIZE, panel.page());
            assertEquals(2, panel.cursor());
        }
        assertEquals(SubtitleStyle.DEFAULT, panel.style());
        assertTrue("nothing saved", saved.isEmpty());
        assertEquals(1, applied);
    }

    private void ok() { assertTrue(panel.key(KeyEvent.KEYCODE_DPAD_CENTER, tracks, styles)); }

    private void down(int times) {
        for (int i = 0; i < times; i++) panel.key(KeyEvent.KEYCODE_DPAD_DOWN, tracks, styles);
    }

    private void up(int times) {
        for (int i = 0; i < times; i++) panel.key(KeyEvent.KEYCODE_DPAD_UP, tracks, styles);
    }

    @Test public void sizeOpensItsPageOnTheSizeChosenAndOkAppliesEachAtOnce() {
        catalog(null);
        panel.open(tracks.menu(S), SubtitleStyle.DEFAULT);
        down(3);
        assertEquals(panel.sizeRow(), panel.cursor());
        ok();
        assertEquals(CaptionPanel.Page.SIZE, panel.page());
        assertEquals(4, panel.rows());
        assertEquals("on Medium", 1, panel.cursor());
        assertTrue(panel.chosen(1));
        assertTrue("moving saves nothing", saved.isEmpty());
        down(5);
        assertEquals(3, panel.cursor());
        ok();
        assertEquals(SubtitleStyle.DEFAULT.with(SubtitleStyle.Size.EXTRA_LARGE),
                saved.get(0));
        assertEquals(CaptionPanel.Page.SIZE, panel.page());
        assertTrue(panel.chosen(3));
        assertFalse(panel.chosen(1));
        up(3);
        ok();
        assertEquals(SubtitleStyle.Size.SMALL, panel.style().size);
        assertEquals(2, saved.size());
        ok();
        assertEquals("the same size again saves nothing", 2, saved.size());
        assertTrue(panel.back());
        assertEquals(CaptionPanel.Page.SUBTITLES, panel.page());
        assertEquals("back on Size", panel.sizeRow(), panel.cursor());
        assertEquals(0, applied);
    }

    @Test public void theCustomLookOpensItsPagesAndBackClimbsThemOneByOne() {
        catalog(null);
        panel.open(tracks.menu(S), SubtitleStyle.DEFAULT);
        down(4);
        ok();
        assertEquals(CaptionPanel.Page.APPEARANCE, panel.page());
        assertEquals("on White on dark background", 1, panel.cursor());
        down(1);
        ok();
        assertEquals(SubtitleStyle.Appearance.YELLOW, panel.style().appearance);
        assertEquals(CaptionPanel.Page.APPEARANCE, panel.page());
        down(1);
        ok();
        assertEquals("chosen and opened", SubtitleStyle.Appearance.CUSTOM,
                panel.style().appearance);
        assertEquals(CaptionPanel.Page.CUSTOM, panel.page());
        assertEquals(0, panel.cursor());
        assertTrue("its shadow on, marked", panel.chosen(CaptionPanel.SHADOW_ROW));
        // Text colour: its page on White; Pink applied.
        ok();
        assertEquals(CaptionPanel.Page.TEXT_COLOUR, panel.page());
        assertEquals(8, panel.rows());
        assertEquals(0, panel.cursor());
        down(4);
        ok();
        assertEquals(SubtitleStyle.Colour.PINK, panel.style().text);
        assertTrue(panel.back());
        assertEquals(CaptionPanel.Page.CUSTOM, panel.page());
        assertEquals(CaptionPanel.TEXT_ROW, panel.cursor());
        // Background colour: its page on Black; Blue applied.
        down(1);
        ok();
        assertEquals(CaptionPanel.Page.BACKGROUND_COLOUR, panel.page());
        assertEquals(6, panel.cursor());
        up(1);
        ok();
        assertEquals(SubtitleStyle.Colour.BLUE, panel.style().background);
        panel.back();
        assertEquals(CaptionPanel.BACKGROUND_ROW, panel.cursor());
        // Opacity: its page on 75 %; 25 % applied.
        down(1);
        ok();
        assertEquals(CaptionPanel.Page.OPACITY, panel.page());
        assertEquals(5, panel.rows());
        assertEquals(3, panel.cursor());
        up(2);
        ok();
        assertEquals(25, panel.style().opacity);
        panel.back();
        assertEquals(CaptionPanel.OPACITY_ROW, panel.cursor());
        // Shadow: turned off and on where it stands.
        down(1);
        ok();
        assertFalse(panel.style().shadow);
        assertFalse(panel.chosen(CaptionPanel.SHADOW_ROW));
        assertEquals(CaptionPanel.Page.CUSTOM, panel.page());
        ok();
        assertTrue(panel.style().shadow);
        ok();
        assertFalse(panel.style().shadow);
        SubtitleStyle custom = new SubtitleStyle(SubtitleStyle.Size.MEDIUM,
                SubtitleStyle.Appearance.CUSTOM, SubtitleStyle.Colour.PINK,
                SubtitleStyle.Colour.BLUE, 25, false);
        assertEquals(custom, panel.style());
        assertEquals("each choice saved at once", custom, saved.get(saved.size() - 1));
        // Back: custom, then the looks on the custom one, then the first page on Appearance.
        panel.key(KeyEvent.KEYCODE_BACK, tracks, styles);
        assertEquals(CaptionPanel.Page.APPEARANCE, panel.page());
        assertEquals(3, panel.cursor());
        assertTrue(panel.chosen(3));
        panel.back();
        assertEquals(CaptionPanel.Page.SUBTITLES, panel.page());
        assertEquals(panel.appearanceRow(), panel.cursor());
        panel.back();
        assertFalse(panel.open());
        assertEquals(0, applied);
    }

    @Test public void aTouchAppliesItsRowAsOkDoes() {
        catalog(null);
        panel.open(tracks.menu(S), SubtitleStyle.DEFAULT);
        panel.touched(panel.sizeRow(), tracks, styles);
        assertEquals(CaptionPanel.Page.SIZE, panel.page());
        panel.touched(2, tracks, styles);
        assertEquals(SubtitleStyle.Size.LARGE, panel.style().size);
        assertEquals(2, panel.cursor());
        panel.touched(9, tracks, styles);
        assertEquals(2, panel.cursor());
        assertEquals(1, saved.size());
    }

    @Test public void reopenedItIsOnItsFirstPageWithTheStyleGiven() {
        catalog(null);
        SubtitleStyle large = SubtitleStyle.DEFAULT.with(SubtitleStyle.Size.LARGE);
        panel.open(tracks.menu(S), large);
        down(3);
        ok();
        assertEquals(2, panel.cursor());
        panel.close();
        assertFalse(panel.open());
        panel.open(tracks.menu(S), large.with(SubtitleStyle.Appearance.SHADOW));
        assertEquals(CaptionPanel.Page.SUBTITLES, panel.page());
        assertEquals(0, panel.cursor());
        assertEquals(SubtitleStyle.Appearance.SHADOW, panel.style().appearance);
    }

    @Test public void onAnotherPageANewCatalogLeavesThePageAsItIs() {
        catalog(null);
        panel.open(tracks.menu(S), SubtitleStyle.DEFAULT);
        down(4);
        ok();
        down(1);
        catalog("s:en");
        panel.refresh(tracks.menu(S));
        assertEquals(CaptionPanel.Page.APPEARANCE, panel.page());
        assertEquals(2, panel.cursor());
        panel.back();
        assertEquals(panel.appearanceRow(), panel.cursor());
        assertTrue(panel.chosen(2));
    }
}
