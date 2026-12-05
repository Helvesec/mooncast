package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** The receiver bears the name of its device, and always has one. */
public class NameSourcesTest {
    private static final String SPARE = "MoonCast";

    @Test public void theNameOfTheDeviceComesFirst() {
        assertEquals("Salon", NameSources.pick(null, "Salon", "TV-55X 4K", SPARE));
    }

    @Test public void aDeviceWithoutANameIsAnnouncedAsItsModel() {
        assertEquals("TV-55X 4K", NameSources.pick(null, null, "TV-55X 4K", SPARE));
        assertEquals("TV-55X 4K", NameSources.pick(null, "", "TV-55X 4K", SPARE));
    }

    @Test public void aDeviceWithoutANameNorAModelHasTheSpareName() {
        assertEquals(SPARE, NameSources.pick(null, null, null, SPARE));
        assertEquals(SPARE, NameSources.pick(null, "", "", SPARE));
        assertEquals(SPARE, NameSources.pick(null, null, "unknown", SPARE));
    }

    @Test public void aNameOfWhichNothingCanBeAnnouncedCountsAsNone() {
        assertEquals("TV-55X 4K",
                NameSources.pick(null, " \t\u0001\n", "TV-55X 4K", SPARE));
        assertEquals(SPARE, NameSources.pick(null, "\u0001", "\u200D ", SPARE));
    }

    @Test public void theNameIsTheOneTheCoreAnnounces() {
        assertEquals("Salon TV", NameSources.pick(null, " Salon\t\u0001 TV\n", "TV-55X", SPARE));
        assertEquals("TV-55X 4K", NameSources.pick(null, null, "TV-55X\n4K ", SPARE));
        StringBuilder sixty = new StringBuilder();
        for (int i = 0; i < 60; i++) sixty.append('W');
        assertEquals(sixty.substring(0, 50),
                NameSources.pick(null, sixty.toString(), "TV-55X", SPARE));
    }

    @Test public void aBenchImposesItsNameOverTheDevice() {
        assertEquals("MoonCast Bench", NameSources.pick("MoonCast Bench", "Salon", "TV-55X", SPARE));
        assertEquals("Salon", NameSources.pick("", "Salon", "TV-55X", SPARE));
    }
}
