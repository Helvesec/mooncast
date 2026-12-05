package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import org.junit.Test;
import tv.mooncast.receiver.protocol.BplistCodec;

/**
 * The name of a device is typed by its user: whatever it holds, what is announced is a
 * name a sender can show, short enough for both records.
 */
public final class ReceiverNameTest {
    private static final String FAMILY = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67";
    private static final String FLAG = "\uD83C\uDDEB\uD83C\uDDF7";
    private static final String THUMB_WITH_SKIN_TONE = "\uD83D\uDC4D\uD83C\uDFFD";
    private static final String HEART_WITH_SELECTOR = "\u2764\uFE0F";

    @Test public void anOrdinaryNameIsAnnouncedAsItIs() {
        assertEquals("MoonCast", ReceiverName.announceable("MoonCast"));
        assertEquals("T\u00E9l\u00E9 du salon",
                ReceiverName.announceable("T\u00E9l\u00E9 du salon"));
        assertEquals("\u5BA2\u5385\u7684\u7535\u89C6",
                ReceiverName.announceable("\u5BA2\u5385\u7684\u7535\u89C6"));
        assertEquals("TV " + FAMILY + " " + FLAG,
                ReceiverName.announceable("TV " + FAMILY + " " + FLAG));
    }

    @Test public void controlCharactersAreDroppedAndLineBreaksAreSpaces() {
        assertEquals("Living Room TV", ReceiverName.announceable("Living\tRoom\u0001 TV\n"));
        assertEquals("Living Room", ReceiverName.announceable("Living\r\nRoom"));
        assertEquals("Living Room", ReceiverName.announceable("Living\u2028Room\u2029"));
        assertEquals("TV", ReceiverName.announceable("\u0000T\u007f\u0085V\u009f"));
    }

    @Test public void runsOfSpacesBecomeOneAndNoneIsLeftAtAnEnd() {
        assertEquals("Salon TV", ReceiverName.announceable("   Salon \u00A0\u3000  TV  "));
    }

    @Test public void halfOfASurrogatePairIsDropped() {
        assertEquals("TV", ReceiverName.announceable("T\uD83DV\uDC68"));
    }

    @Test public void theNameOfTheAuditIsAnnounceable() {
        // 103 bytes, a tab and the byte 0x01: what the core announced as it was.
        StringBuilder given = new StringBuilder("Salon\t\u0001");
        while (given.length() < 103) given.append('x');
        String name = ReceiverName.announceable(given.toString());
        assertEquals(50, name.length());
        assertTrue(name, name.startsWith("Salon xxx"));
    }

    @Test public void aLongNameIsCutToFiftyBytesBetweenTwoCharacters() {
        // Two bytes a letter, three a sign, four an emoji: the cut never opens one.
        assertEquals(repeat("\u00E9", 25), ReceiverName.announceable(repeat("\u00E9", 30)));
        assertEquals(repeat("\u7535", 16), ReceiverName.announceable(repeat("\u7535", 20)));
        assertEquals(repeat("\uD83D\uDCFA", 12),
                ReceiverName.announceable(repeat("\uD83D\uDCFA", 14)));
        assertEquals(repeat("a", 49), ReceiverName.announceable(repeat("a", 49) + "\u00E9t\u00E9"));
        assertEquals(repeat("a", 50), ReceiverName.announceable(repeat("a", 51)));
    }

    @Test public void theCutLeavesALetterItsAccents() {
        // "e" then a combining acute accent: three bytes that stay together, or go.
        assertEquals(repeat("a", 48), ReceiverName.announceable(repeat("a", 48) + "e\u0301"));
        assertEquals(repeat("a", 47) + "e\u0301",
                ReceiverName.announceable(repeat("a", 47) + "e\u0301" + "z"));
        // A Korean syllable written as its three parts.
        assertEquals(repeat("a", 45),
                ReceiverName.announceable(repeat("a", 45) + "\u1112\u1161\u11AB"));
    }

    @Test public void theCutNeverOpensAnEmojiMadeOfSeveral() {
        assertEquals(repeat("a", 40), ReceiverName.announceable(repeat("a", 40) + FAMILY));
        assertEquals(repeat("a", 32) + FAMILY,
                ReceiverName.announceable(repeat("a", 32) + FAMILY + "z"));
        assertEquals(repeat("a", 45), ReceiverName.announceable(repeat("a", 45) + FLAG));
        assertEquals(repeat("a", 45),
                ReceiverName.announceable(repeat("a", 45) + THUMB_WITH_SKIN_TONE));
        assertEquals(repeat("a", 46),
                ReceiverName.announceable(repeat("a", 46) + HEART_WITH_SELECTOR));
        // Three flags are three flags: the cut falls between two of them.
        assertEquals(repeat("a", 30) + FLAG + FLAG,
                ReceiverName.announceable(repeat("a", 30) + FLAG + FLAG + FLAG));
    }

    @Test public void noJoinerNorSpaceIsLeftAtTheEnd() {
        assertEquals("TV", ReceiverName.announceable("TV\u200D"));
        assertEquals("TV", ReceiverName.announceable("TV \u200D\u200C"));
        assertEquals(repeat("a", 49), ReceiverName.announceable(repeat("a", 49) + " bcd"));
        // The joiner that fits takes the emoji it joins with it when that one does not.
        assertEquals(repeat("a", 43),
                ReceiverName.announceable(repeat("a", 43) + "\uD83D\uDC68\u200D\uD83D\uDC69"));
    }

    @Test public void whatHangsOnNothingAtTheHeadIsDropped() {
        assertEquals("TV", ReceiverName.announceable("\uFE0F\u200D\u0301TV"));
    }

    @Test public void whatHangsOnASpaceIsDropped() {
        // A selector, an accent or a skin tone after a space has no character to hang on.
        assertEquals("TV", ReceiverName.announceable("TV \uFE0F"));
        assertEquals("TV", ReceiverName.announceable("TV \u0301\uFE0F "));
        assertEquals("TV", ReceiverName.announceable("TV\n\uD83C\uDFFD"));
        assertEquals("TV suite", ReceiverName.announceable("TV \uFE0Fsuite"));
        assertEquals("TV suite", ReceiverName.announceable("TV \uFE0F suite"));
        assertEquals("TV " + FAMILY, ReceiverName.announceable("TV \u200D" + FAMILY));
        // Fifty bytes ended on that space and its selector: the cut leaves neither last.
        assertEquals(repeat("W", 46), ReceiverName.announceable(repeat("W", 46) + " \uFE0F"));
        assertEquals(repeat("W", 46) + " sui",
                ReceiverName.announceable(repeat("W", 46) + " \uFE0Fsuite"));
        // What hangs on a character stays on it, before a space as anywhere.
        assertEquals(HEART_WITH_SELECTOR + " TV",
                ReceiverName.announceable(HEART_WITH_SELECTOR + " TV"));
        assertEquals("e\u0301 " + THUMB_WITH_SKIN_TONE,
                ReceiverName.announceable("e\u0301 " + THUMB_WITH_SKIN_TONE));
    }

    @Test public void aSelectorAfterAJoinerSelectsNothing() {
        assertEquals("a", ReceiverName.announceable("a\u200D\uFE0F"));
        assertEquals("a", ReceiverName.announceable("a\u200C\uFE0F\uFE0E"));
        assertEquals("a\u200Db", ReceiverName.announceable("a\u200D\uFE0Fb"));
        // A sign of a script may follow a non-joiner: that one is its reader's business.
        assertEquals("\u09B0\u200C\u09CD\u09AF",
                ReceiverName.announceable("\u09B0\u200C\u09CD\u09AF"));
    }

    @Test public void aLetterUnderMoreAccentsThanFitKeepsThoseThatDo() {
        String name = ReceiverName.announceable("a" + repeat("\u0301", 40));
        assertEquals("a" + repeat("\u0301", 24), name);
    }

    @Test public void aNameThatShowsNothingIsEmpty() {
        assertEquals("", ReceiverName.announceable(""));
        assertEquals("", ReceiverName.announceable("  \t \n"));
        assertEquals("", ReceiverName.announceable("\u0001\u0002\u007f"));
        assertEquals("", ReceiverName.announceable("\u200D\uFE0F"));
        assertEquals("", ReceiverName.announceable("\u200B\u200E \u2060"));
        // Fifty bytes of nothing to see are not saved by a letter after them.
        assertEquals("", ReceiverName.announceable(repeat("\u200B", 17) + "TV"));
    }

    @Test public void everyNameFitsBothInstanceNames() {
        ReceiverIdentity identity = ReceiverIdentity.generate();
        String[] given = {repeat("W", 200), repeat("\u00E9", 80), repeat("\u7535", 80),
                repeat(FAMILY, 9), repeat(FLAG + " ", 20), repeat("a" + FAMILY, 9)};
        for (String name : given) {
            ReceiverInfo info = new ReceiverInfo(ReceiverConfig.builder(name, identity).build());
            assertTrue(name, utf8(info.airPlayInstanceName()) <= ReceiverName.MAX_BYTES);
            assertTrue(name, utf8(info.raopInstanceName()) <= 63);
            assertTrue(name, utf8(info.airPlayInstanceName()) > ReceiverName.MAX_BYTES - 18);
            // What is cut is what was given, from its start.
            assertTrue(name, name.startsWith(info.airPlayInstanceName()));
        }
    }

    @Test public void theCoreAnnouncesTheNameCleanedInBothRecordsAndInItsDocument()
            throws Exception {
        ReceiverIdentity identity = ReceiverIdentity.generate();
        ReceiverConfig config = ReceiverConfig.builder(" Salon\t\u0001 TV\n", identity).build();
        ReceiverInfo info = new ReceiverInfo(config);
        assertEquals("Salon TV", config.name);
        assertEquals("Salon TV", info.airPlayInstanceName());
        assertEquals(identity.deviceId().replace(":", "") + "@Salon TV", info.raopInstanceName());
        assertEquals("Salon TV", BplistCodec.readDictionary(info.infoDocument(false)).get("name"));
    }

    @Test public void theCoreRefusesANameThatShowsNothing() {
        ReceiverIdentity identity = ReceiverIdentity.generate();
        assertThrows(IllegalArgumentException.class,
                () -> ReceiverConfig.builder("", identity).build());
        assertThrows(IllegalArgumentException.class,
                () -> ReceiverConfig.builder(" \t\u0001\n", identity).build());
        assertThrows(NullPointerException.class,
                () -> ReceiverConfig.builder(null, identity).build());
    }

    private static int utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8).length;
    }

    private static String repeat(String part, int times) {
        StringBuilder all = new StringBuilder();
        for (int i = 0; i < times; i++) all.append(part);
        return all.toString();
    }
}
