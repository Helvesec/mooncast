package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class DisplaySizeTest {
    @Test public void aFullHdPanelIsAnnouncedAsIs() {
        DisplaySize size = DisplaySize.announcedFor(1920, 1080);
        assertEquals(1920, size.width);
        assertEquals(1080, size.height);
    }

    @Test public void aSmallerPanelIsAnnouncedAsIs() {
        DisplaySize size = DisplaySize.announcedFor(1280, 720);
        assertEquals(1280, size.width);
        assertEquals(720, size.height);
    }

    @Test public void aUhdPanelIsAnnouncedAsFullHd() {
        DisplaySize size = DisplaySize.announcedFor(3840, 2160);
        assertEquals(1920, size.width);
        assertEquals(1080, size.height);
    }

    @Test public void aWiderPanelKeepsItsProportions() {
        DisplaySize size = DisplaySize.announcedFor(5120, 2160);
        assertEquals(1920, size.width);
        assertEquals(810, size.height);
    }

    @Test public void aTallerPanelKeepsItsProportions() {
        DisplaySize size = DisplaySize.announcedFor(1440, 2560);
        assertEquals(606, size.width);
        assertEquals(1080, size.height);
    }

    @Test public void anUnknownPanelIsAnnouncedAsFullHd() {
        DisplaySize size = DisplaySize.announcedFor(0, 0);
        assertEquals(1920, size.width);
        assertEquals(1080, size.height);
    }
}
