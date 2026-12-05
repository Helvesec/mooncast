package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static tv.mooncast.receiver.airplay.SelectionBodies.list;
import static tv.mooncast.receiver.airplay.SelectionBodies.read;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Test;

/**
 * The reading of {@code setProperty?selectedMediaArray}, on bodies built after the forms an
 * iPhone sent on 16 November 2026: see {@link SelectionBodies}.
 */
public final class MediaSelectionTest {
    private static MediaSelection.Option subtitlesOf(MediaSelection selection) {
        MediaSelection.Group group = selection.group(MediaSelection.SUBTITLES);
        assertNotNull(selection.toString(), group);
        return group.option;
    }

    @Test public void aTrackChosenIsReadWithItsLanguageAndItsName() throws Exception {
        MediaSelection selection = read(list(SelectionBodies.english()));
        assertEquals(1, selection.groups.size());
        MediaSelection.Group group = selection.group(MediaSelection.SUBTITLES);
        assertFalse(group.automatic);
        MediaSelection.Option option = group.option;
        assertEquals("en", option.language);
        assertEquals("English", option.name);
        assertFalse(option.inPicture);
        assertFalse(option.translated);
        assertFalse(option.forcedOnly);
        assertEquals(2, option.id);
        assertEquals("sbtl: \"English\" (en), option 2", selection.toString());
    }

    @Test public void closedCaptionsCarriedInThePicturesAreToldApart() throws Exception {
        MediaSelection.Option option = subtitlesOf(read(list(SelectionBodies.closedCaptions())));
        assertTrue(option.inPicture);
        assertEquals(1, option.id);
        assertEquals("closed captions \"English\" (en), option 1", option.toString());
        // Either of the two signs is enough.
        Map<String, Object> muxedOnly = SelectionBodies.closedCaptions();
        muxedOnly.put("MediaSelectionOptionsMediaType", "sbtl");
        assertTrue(subtitlesOf(read(list(muxedOnly))).inPicture);
        Map<String, Object> typeOnly = SelectionBodies.closedCaptions();
        typeOnly.remove("MediaSelectionOptionsIsMuxedClosedCaption");
        assertTrue(subtitlesOf(read(list(typeOnly))).inPicture);
    }

    @Test public void aGroupWithoutAnOptionSaysNoneOfIt() throws Exception {
        MediaSelection selection = read(list(SelectionBodies.off()));
        assertNull(subtitlesOf(selection));
        assertNotNull(selection.choice(MediaSelection.SUBTITLES));
        assertEquals("sbtl: none", selection.toString());
    }

    @Test public void subtitlesTheSenderTranslatesNameTheTrackTheyComeFrom() throws Exception {
        MediaSelection.Option option = subtitlesOf(read(list(SelectionBodies.translated())));
        assertEquals("fr-FR", option.language);
        assertNull(option.name);
        assertTrue(option.translated);
        assertEquals("en", option.sourceLanguage);
        assertEquals(2, option.sourceId);
        assertEquals(102, option.id);
        assertEquals("unnamed (fr-FR), translated by the sender from en, option 102",
                option.toString());
        // The characteristic alone says it too.
        Map<String, Object> tagged = SelectionBodies.translated();
        tagged.remove("MediaSelectionOptionsSourcingDependencies");
        MediaSelection.Option told = subtitlesOf(read(list(tagged)));
        assertTrue(told.translated);
        assertNull(told.sourceLanguage);
        assertEquals("unnamed (fr-FR), translated by the sender from a track it does not name,"
                + " option 102", told.toString());
        // The language of the source in its three letters, when no tag is given.
        Map<String, Object> coded = SelectionBodies.translated();
        @SuppressWarnings("unchecked")
        Map<String, Object> source = (Map<String, Object>) ((List<Object>)
                coded.get("MediaSelectionOptionsSourcingDependencies")).get(0);
        source.remove("SourcingDependenciesSourceExtendedLanguageTag");
        assertEquals("eng", subtitlesOf(read(list(coded))).sourceLanguage);
    }

    @Test public void whatTheSenderTookByItselfIsToldApart() throws Exception {
        MediaSelection selection = read(SelectionBodies.automatic());
        assertEquals(2, selection.groups.size());
        MediaSelection.Group sound = selection.group(MediaSelection.SOUND);
        assertTrue(sound.automatic);
        assertEquals("Default", sound.option.name);
        assertNull(sound.option.language);
        MediaSelection.Group subtitles = selection.group(MediaSelection.SUBTITLES);
        assertTrue(subtitles.automatic);
        assertNull(subtitles.option);
        assertNull(selection.choice(MediaSelection.SUBTITLES));
        assertNotNull(selection.choice(MediaSelection.SOUND));
        assertEquals("soun: \"Default\" (no language said), option 0, by the sender itself;"
                + " sbtl: none, by the sender itself", selection.toString());
    }

    @Test public void keysTheReceiverDoesNotKnowAreLeft() throws Exception {
        Map<String, Object> more = SelectionBodies.english();
        more.put("SomethingNew", 3L);
        more.put("MediaSelectionOptionsOfTomorrow", list("a", 1L));
        assertEquals(read(list(SelectionBodies.english())), read(list(more)));
    }

    @Test public void whatIsNoListOfGroupsSelectsNothing() throws Exception {
        assertNull(MediaSelectionReader.read("text"));
        assertNull(MediaSelectionReader.read(5L));
        assertNull(MediaSelectionReader.read(null));
        assertNull(MediaSelectionReader.read(Map.of("value", list())));
        assertEquals(MediaSelection.NONE, read(list("text", 3L, list())));
        Map<String, Object> noKind = SelectionBodies.english();
        noKind.remove("MediaSelectionGroupMediaType");
        Map<String, Object> emptyKind = SelectionBodies.english();
        emptyKind.put("MediaSelectionGroupMediaType", " ");
        Map<String, Object> numberKind = SelectionBodies.english();
        numberKind.put("MediaSelectionGroupMediaType", 7L);
        assertEquals(MediaSelection.NONE, read(list(noKind, emptyKind, numberKind)));
        // Each key read, of a type it does not have: absent.
        Map<String, Object> wrong = SelectionBodies.translated();
        wrong.put("MediaSelectionOptionsName", 12L);
        wrong.put("MediaSelectionOptionsExtendedLanguageTag", list("fr"));
        wrong.put("MediaSelectionOptionsUnicodeLanguageIdentifier", true);
        wrong.put("MediaSelectionOptionsPersistentID", "102");
        wrong.put("MediaSelectionOptionsSourcingDependencies", "text");
        wrong.put("MediaSelectionOptionsTaggedMediaCharacteristics", "public.translation");
        wrong.put("MediaSelectionOptionsIsMuxedClosedCaption", "true");
        wrong.put("MediaSelectionOptionsDisplaysForcedSubtitlesOnly", 1L);
        wrong.put("AutomaticallySelected", "true");
        MediaSelection.Group group = read(list(wrong)).group(MediaSelection.SUBTITLES);
        assertEquals(new MediaSelection.Group("sbtl", false, new MediaSelection.Option(
                null, null, false, false, false, null, -1, -1)), group);
    }

    @Test public void aLongListIsReadToItsBoundsAndNoFurther() throws Exception {
        List<Object> groups = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            Map<String, Object> group = SelectionBodies.off();
            group.put("MediaSelectionGroupMediaType", "kind" + i);
            groups.add(group);
        }
        MediaSelection many = read(groups);
        assertEquals(MediaSelectionReader.MAX_GROUPS, many.groups.size());
        assertEquals("kind0", many.groups.get(0).kind);
        Map<String, Object> wordy = SelectionBodies.english();
        wordy.put("MediaSelectionOptionsName", "n".repeat(10_000));
        assertEquals(MediaSelectionReader.MAX_TEXT, subtitlesOf(read(list(wordy))).name.length());
        // Only the first entries are looked at.
        List<Object> late = new ArrayList<>();
        for (int i = 0; i < MediaSelectionReader.MAX_ENTRIES; i++) late.add("not a group");
        late.add(SelectionBodies.english());
        assertEquals(MediaSelection.NONE, read(late));
    }

    @Test public void aLaterSelectionReplacesTheGroupsItNamesAndKeepsTheOthers()
            throws Exception {
        MediaSelection english = read(list(SelectionBodies.english()));
        MediaSelection both = english.then(read(list(SelectionBodies.sound("fr", "Français"))));
        assertEquals(List.of("sbtl", "soun"), kinds(both));
        assertEquals("English", subtitlesOf(both).name);
        MediaSelection off = both.then(read(list(SelectionBodies.off())));
        assertEquals(List.of("sbtl", "soun"), kinds(off));
        assertNull(subtitlesOf(off));
        assertEquals("Français", off.group(MediaSelection.SOUND).option.name);
        assertSame(off, off.then(read(list(SelectionBodies.off()))));
        assertSame(MediaSelection.NONE, MediaSelection.NONE.then(read(list())));
        assertEquals(MediaSelection.NONE, read(list()));
    }

    @Test public void theSameSelectionReadTwiceIsEqual() throws Exception {
        MediaSelection first = read(list(SelectionBodies.translated(),
                SelectionBodies.closedCaptions()));
        MediaSelection second = read(list(SelectionBodies.translated(),
                SelectionBodies.closedCaptions()));
        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        // A kind named twice keeps its last group.
        assertEquals(1, first.groups.size());
        assertTrue(subtitlesOf(first).inPicture);
    }

    private static List<String> kinds(MediaSelection selection) {
        List<String> kinds = new ArrayList<>();
        for (MediaSelection.Group group : selection.groups) kinds.add(group.kind);
        return kinds;
    }
}
