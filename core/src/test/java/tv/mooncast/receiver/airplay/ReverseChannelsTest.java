package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/** Which channel of a sender is which, where no connection is needed to tell. */
public final class ReverseChannelsTest {
    private final ReverseChannels channels = new ReverseChannels();

    private static ReverseChannel channel(String session, String purpose) {
        return new ReverseChannel(session, ReverseChannels.purpose(purpose), ReceiverLog.NONE,
                () -> { });
    }

    @Test public void aPurposeIsReadWhateverItsCaseAndAnAbsentOneIsTheEvents() {
        assertEquals("event", ReverseChannels.purpose(null));
        assertEquals("event", ReverseChannels.purpose("  "));
        assertEquals("event", ReverseChannels.purpose("Event"));
        assertEquals("slideshow", ReverseChannels.purpose(" SlideShow "));
    }

    @Test public void aChannelIsFoundByItsPurposeAndNotByItsAge() {
        ReverseChannel events = channel("s", "event");
        ReverseChannel slides = channel("s", "slideshow");
        ReverseChannel other = channel("t", "slideshow");
        channels.add(slides, null, 0);
        channels.add(other, null, 0);
        channels.add(events, null, 0);

        assertSame(events, channels.find("s", ReverseChannels.EVENT));
        assertSame(slides, channels.find("s", ReverseChannels.SLIDESHOW, ReverseChannels.EVENT));
        // A sender with one channel gets everything on it.
        assertSame(other, channels.find("t", ReverseChannels.EVENT));
        assertNull(channels.find("u", ReverseChannels.EVENT));

        assertTrue(channels.remove(slides));
        assertFalse("removed once", channels.remove(slides));
        assertSame(events, channels.find("s", ReverseChannels.SLIDESHOW, ReverseChannels.EVENT));
        assertTrue(channels.has("s"));
        assertTrue(channels.remove(events));
        assertFalse(channels.has("s"));
        assertEquals(1, channels.size());
    }

    @Test public void aChannelOfTheSameSessionAndPurposeTakesThePlaceOfTheFirst() {
        ReverseChannel first = channel("s", "event");
        ReverseChannel slides = channel("s", "slideshow");
        ReverseChannel second = channel("s", "EVENT");
        assertEquals(List.of(), channels.add(first, null, 0));
        assertEquals(List.of(), channels.add(slides, null, 0));
        assertEquals(List.of(first), channels.add(second, null, 0));
        assertSame(second, channels.find("s", ReverseChannels.EVENT));
        assertEquals(2, channels.size());
        assertFalse("the one that left is not among them", channels.remove(first));
    }

    @Test public void pastTheBoundTheOldestGoesAndTheOneOnScreenLast() {
        List<ReverseChannel> opened = new ArrayList<>();
        for (int i = 0; i < ReverseChannels.MAX_CHANNELS; i++) {
            opened.add(channel("session-" + i, null));
            assertEquals(List.of(), channels.add(opened.get(i), "session-0", 0));
        }
        // The oldest is the one of what is on screen: the next oldest goes in its place.
        assertEquals(List.of(opened.get(1)), channels.add(channel("late", null), "session-0", 0));
        // Nothing on screen: the oldest goes.
        assertEquals(List.of(opened.get(0)), channels.add(channel("later", null), null, 0));
        assertEquals(ReverseChannels.MAX_CHANNELS, channels.size());

        // Every channel but the new one is of the session on screen: the oldest goes all
        // the same, the bound being what holds.
        ReverseChannels own = new ReverseChannels();
        List<ReverseChannel> purposes = new ArrayList<>();
        for (int i = 0; i < ReverseChannels.MAX_CHANNELS; i++) {
            purposes.add(channel("s", "purpose-" + i));
            own.add(purposes.get(i), "s", 0);
        }
        assertEquals(List.of(purposes.get(0)), own.add(channel("s", "one-more"), "s", 0));
    }

    @Test public void aChannelIsQuietOnceItsSessionAskedNothingForTheLimit() {
        ReverseChannel quiet = channel("quiet", null);
        ReverseChannel busy = channel("busy", null);
        channels.add(quiet, null, 1_000);
        channels.add(busy, null, 1_000);
        assertTrue(channels.askedWithin(quiet, 500, 1_400));
        channels.touch("busy", 1_400);
        assertFalse(channels.askedWithin(quiet, 500, 1_600));
        assertTrue(channels.askedWithin(busy, 500, 1_600));
        assertFalse("a channel that left is wanted by nobody",
                channels.askedWithin(channel("gone", null), 500, 0));
    }
}
