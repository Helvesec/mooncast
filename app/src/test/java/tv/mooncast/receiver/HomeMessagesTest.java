package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import tv.mooncast.receiver.ForegroundPlace.Note;
import tv.mooncast.receiver.HomeCard.Action;
import tv.mooncast.receiver.HomeCard.Icon;
import tv.mooncast.receiver.HomeMessages.Message;
import tv.mooncast.receiver.MirrorScreenAccess.Offer;

/**
 * The cards of the home screen while something is missing, read from the French texts of the
 * app, and the order they come in.
 */
public class HomeMessagesTest {
    private static final String COMMAND = MirrorScreenAccess.adbCommand("tv.mooncast.receiver");
    private static final Unshown FROM_ANNA =
            Unshown.of(false, "iPhone d’Anna", MirrorScreenAccess.CAN_BE_GRANTED);
    private static final Unshown NAMELESS =
            Unshown.of(false, null, MirrorScreenAccess.CAN_BE_GRANTED);
    private static final Unshown CODE =
            Unshown.of(true, "iPhone d’Anna", MirrorScreenAccess.CAN_BE_GRANTED);
    private final HomeCard.Texts french = texts("values-fr");

    // ---- The order ----

    /** Nothing missing, the card shows the receiver at once. */
    @Test public void nothingMissingSaysNothing() {
        assertNull(first(Note.NONE, null, Offer.NOTHING, false));
    }

    /** All missing at once: one message after the other, each as it is answered. */
    @Test public void theMessagesComeOneAfterTheOtherAsTheyAreAnswered() {
        Set<Message> answered = EnumSet.noneOf(Message.class);
        Message[] order = {Message.FOREGROUND, Message.UNSHOWN, Message.ALLOW,
            Message.KEEP_OPEN, Message.NOTIFICATIONS};
        for (Message expected : order) {
            Message now = HomeMessages.first(Note.REFUSED, FROM_ANNA, Offer.SETTING, true,
                    answered);
            assertEquals(expected, now);
            answered.add(now);
        }
        assertNull(HomeMessages.first(Note.REFUSED, FROM_ANNA, Offer.SETTING, true, answered));
    }

    /**
     * "Autoriser" opens the setting and answers nothing: back from it without the
     * permission, the viewer finds the same card. "Plus tard" leads to the next.
     */
    @Test public void onlyLaterLeadsFromTheCardOfThePermission() {
        assertEquals(Message.ALLOW, first(Note.NONE, null, Offer.SETTING, false));
        assertEquals(Message.KEEP_OPEN, HomeMessages.first(Note.NONE, null, Offer.SETTING,
                false, EnumSet.of(Message.ALLOW)));
    }

    /** The permission given, its cards leave by themselves, answered or not. */
    @Test public void aPermissionGivenTakesItsCardsAway() {
        assertNull(first(Note.NONE, null, Offer.NOTHING, false));
        assertEquals(Message.NOTIFICATIONS, first(Note.NONE, null, Offer.NOTHING, true));
    }

    /** Without a screen for the setting, straight to the card that carries the command. */
    @Test public void withoutASettingTheCommandComesAtOnce() {
        assertEquals(Message.KEEP_OPEN, first(Note.NONE, null, Offer.COMMAND, false));
    }

    @Test public void whereThePermissionDoesNotExistTheAppIsToBeOpenedFirst() {
        assertEquals(Message.OPEN_FIRST, first(Note.NONE, null, Offer.OPEN_FIRST, false));
        assertNull(HomeMessages.first(Note.NONE, null, Offer.OPEN_FIRST, false,
                EnumSet.of(Message.OPEN_FIRST)));
    }

    @Test public void aRefusalOfTheForegroundComesFirstEvenAlone() {
        assertEquals(Message.FOREGROUND, first(Note.WAS_REFUSED, null, Offer.NOTHING, false));
        assertNull(HomeMessages.first(Note.WAS_REFUSED, null, Offer.NOTHING, false,
                EnumSet.of(Message.FOREGROUND)));
    }

    // ---- The cards ----

    /** 09: the wide card, "Plus tard" and "Autoriser", which the focus is put on. */
    @Test public void allow() {
        HomeCard card = card(Message.ALLOW, Note.NONE, null, Offer.SETTING);
        assertMessage(card, Icon.AIRPLAY, "Recevoir depuis vos applications",
                "Autorisez MoonCast à afficher les codes et les contenus reçus au-dessus de vos"
                        + " applications.");
        assertTrue(card.wide);
        assertEquals(Arrays.asList(Action.LATER, Action.ALLOW), card.actions);
        assertNull(card.command);
    }

    /**
     * 10: "Gardez MoonCast ouvert", after "Plus tard" or where no setting answers; the
     * command, which the design leaves out, stays in a small line. The card is
     * the narrow one of the design (its template "foreground", 768 px): the command holds
     * on two lines in either width.
     */
    @Test public void keepOpen() {
        HomeCard afterLater = card(Message.KEEP_OPEN, Note.NONE, null, Offer.SETTING);
        assertMessage(afterLater, Icon.AIRPLAY, "Recevoir dans MoonCast",
                "Gardez MoonCast ouvert pendant la diffusion.");
        assertEquals(Collections.singletonList(Action.CONTINUE), afterLater.actions);
        assertEquals("Ou autorisez MoonCast depuis un ordinateur relié par adb :",
                afterLater.commandHint);
        assertEquals(COMMAND, afterLater.command);
        assertFalse(afterLater.wide);

        HomeCard noSetting = card(Message.KEEP_OPEN, Note.NONE, null, Offer.COMMAND);
        assertEquals("Gardez MoonCast ouvert pendant la diffusion.", noSetting.sentence);
        assertEquals("Cet appareil n’a pas de réglage pour cela. Autorisez MoonCast depuis un"
                + " ordinateur relié par adb :", noSetting.commandHint);
        assertEquals(COMMAND, noSetting.command);
        assertFalse(noSetting.wide);
    }

    /** 11: a device that cannot give the permission; no command, it would lead nowhere. */
    @Test public void openFirst() {
        HomeCard card = card(Message.OPEN_FIRST, Note.NONE, null, Offer.OPEN_FIRST);
        assertMessage(card, Icon.AIRPLAY, "Recevoir dans MoonCast",
                "Ouvrez MoonCast, puis lancez AirPlay sur votre appareil.");
        assertEquals(Collections.singletonList(Action.CONTINUE), card.actions);
        assertNull(card.commandHint);
        assertNull(card.command);
        assertFalse(card.wide);
    }

    /**
     * 12: what could not be shown is gone, and the card says so: no "vous
     * attend", and to start it again, from the sender when it gave its name.
     */
    @Test public void unshown() {
        HomeCard fromAnna = card(Message.UNSHOWN, Note.NONE, FROM_ANNA, Offer.SETTING);
        assertMessage(fromAnna, Icon.AIRPLAY, "Diffusion non affichée",
                "Relancez-la depuis « iPhone d’Anna ».");
        assertEquals(Collections.singletonList(Action.CONTINUE), fromAnna.actions);
        assertEquals("Relancez-la depuis votre appareil.",
                card(Message.UNSHOWN, Note.NONE, NAMELESS, Offer.SETTING).sentence);
        HomeCard code = card(Message.UNSHOWN, Note.NONE, CODE, Offer.SETTING);
        assertMessage(code, Icon.AIRPLAY, "Code non affiché",
                "Redemandez-le depuis votre appareil.");
        for (HomeCard card : new HomeCard[] {fromAnna, code}) {
            assertFalse(card.title, card.title.contains("attend"));
        }
    }

    /** 13: the title of the design where the refusal did happen. */
    @Test public void foreground() {
        HomeCard was = card(Message.FOREGROUND, Note.WAS_REFUSED, null, Offer.NOTHING);
        assertMessage(was, Icon.AIRPLAY, "Réception interrompue",
                "Android a pu arrêter MoonCast pendant qu’il était fermé. Il reçoit de"
                        + " nouveau.");
        assertEquals(Collections.singletonList(Action.CONTINUE), was.actions);
        HomeCard is = card(Message.FOREGROUND, Note.REFUSED, null, Offer.NOTHING);
        assertEquals("Réception non garantie", is.title);
    }

    /** 40: the bell, "Plus tard" and "Continuer", which opens the dialog of Android. */
    @Test public void notifications() {
        HomeCard card = card(Message.NOTIFICATIONS, Note.NONE, null, Offer.NOTHING);
        assertMessage(card, Icon.BELL, "Recevoir les rappels",
                "Soyez prévenu quand une diffusion n’a pas pu s’afficher.");
        assertEquals(Arrays.asList(Action.LATER, Action.CONTINUE), card.actions);
        assertTrue(card.wide);
    }

    /** The button the focus is put on, the last, does what the card is for. */
    @Test public void everyMessageHasAButtonForTheFocus() {
        for (Message message : Message.values()) {
            HomeCard card = card(message, Note.REFUSED, FROM_ANNA, Offer.SETTING);
            assertFalse(message.toString(), card.actions.isEmpty());
            assertFalse(message.toString(),
                    card.actions.get(card.actions.size() - 1) == Action.LATER);
        }
    }

    /** Every text of the messages is in both languages, the same in neither. */
    @Test public void everyTextOfTheMessagesIsInBothLanguages() {
        HomeCard.Texts english = texts("values");
        List<Integer> ids = new ArrayList<>();
        for (int id : HomeMessages.TEXTS) ids.add(id);
        for (int id : RemoteWords.TEXTS) ids.add(id);
        for (int id : ids) {
            assertNotNull(english.of(id));
            assertNotNull(french.of(id));
            if (id != R.string.home_unshown_again_from) {
                assertFalse(english.of(id), english.of(id).equals(french.of(id)));
            }
        }
    }

    private static Message first(Note foreground, Unshown unshown, Offer offer,
            boolean asksNotifications) {
        return HomeMessages.first(foreground, unshown, offer, asksNotifications,
                EnumSet.noneOf(Message.class));
    }

    private HomeCard card(Message message, Note foreground, Unshown unshown, Offer offer) {
        return HomeMessages.card(message, french, foreground, unshown, offer, COMMAND,
                RemoteWordsTest.EMULATOR, RemoteTrip.Stage.ASK);
    }

    private static void assertMessage(HomeCard card, Icon icon, String title, String sentence) {
        assertEquals(icon, card.icon);
        assertFalse(card.titleIsName);
        assertEquals(title, card.title);
        assertFalse(card.readyDot);
        assertNull(card.status);
        assertEquals(sentence, card.sentence);
        assertFalse(card.ring);
    }

    /** The texts of {@code src/main/res/<folder>/strings.xml}, as the app reads them. */
    private static HomeCard.Texts texts(String folder) {
        Map<Integer, String> byId = new HashMap<>();
        try {
            // Unit tests run in the directory of the module.
            NodeList declared = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                    .parse(new File("src/main/res/" + folder + "/strings.xml"))
                    .getElementsByTagName("string");
            Map<String, String> byName = new HashMap<>();
            for (int i = 0; i < declared.getLength(); i++) {
                Element text = (Element) declared.item(i);
                byName.put(text.getAttribute("name"),
                        text.getTextContent().replace("\\n", "\n"));
            }
            for (Field field : R.string.class.getFields()) {
                String text = byName.get(field.getName());
                if (text != null) byId.put(field.getInt(null), text);
            }
        } catch (Exception unreadable) {
            throw new AssertionError(unreadable);
        }
        return id -> {
            String text = byId.get(id);
            if (text == null) throw new AssertionError("no text " + id + " in " + folder);
            return text;
        };
    }
}
