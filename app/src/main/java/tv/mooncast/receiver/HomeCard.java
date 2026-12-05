package tv.mooncast.receiver;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * What the card of the home screen says of the receiver at one instant: the name of
 * the receiver, a line of state and a sentence while a sender can find it or soon will; a
 * title and a sentence when it cannot; a ring while something is under way; and what can be
 * pressed. The port, the code, the second name, the record refused and the message of a
 * failed start are not for the viewer: they go to the log ({@link #diagnosis}).
 *
 * <p>While something is missing the card says it first, in the cards of {@link HomeMessages}
 * (states 9 to 13 and 40). The card also decides what it is drawn over ({@link #ground}).
 */
final class HomeCard {
    /** The texts of the app in the language of the device; see {@link UnshownWords.Texts}. */
    interface Texts {
        String of(int id);
    }

    /** The pictogram at the top of the card. */
    enum Icon { AIRPLAY, WIFI, BELL }

    /** What can be pressed, in the order of the card: the quiet button first. */
    enum Action {
        /** "Fermer": closes the card. */
        CLOSE,
        /** "Connexion": opens the network settings of Android. */
        CONNECTION,
        /** "Réessayer": asks the receiver to try at once what it tries again by itself. */
        RETRY,
        /** "Plus tard": the card of a message gives way to the next one. */
        LATER,
        /** "Autoriser": opens the setting of the system "Display over other apps". */
        ALLOW,
        /**
         * "Ouvrir les réglages": opens the screen of the settings where the viewer turns on
         * the remote of the card ({@link RemoteWords}).
         */
        OPEN_SETTINGS,
        /** "Continuer": the card of a message gives way to the next one, or asks Android. */
        CONTINUE
    }

    /** What "Réessayer" has the receiver try again at once. */
    enum Retry {
        /** Its start, which failed. */
        START,
        /** Its announcement, which the system refused or did not answer. */
        ANNOUNCEMENT,
        /** Nothing: nothing failed. */
        NOTHING
    }

    /** What the card does when a screen of a session comes in front of it. */
    enum Covered {
        /** It closes: that screen lies over what was on screen, as the card did. */
        CLOSE,
        /** It hides, the scene staying under that screen, and comes back after it. */
        HIDE
    }

    /** How long a card whose "Réessayer" was pressed says "Nouvel essai…". */
    static final long RETRYING_MS = 1_400;

    /** Every text a card may say, for a test that each is in both languages. */
    static final int[] TEXTS = {R.string.home_ready, R.string.home_starting,
        R.string.home_announcing, R.string.home_choose, R.string.home_session,
        R.string.home_session_from, R.string.home_no_network, R.string.home_no_network_say,
        R.string.home_not_announced, R.string.home_not_announced_say,
        R.string.home_start_failed, R.string.home_start_failed_say, R.string.home_retrying,
        R.string.card_close, R.string.card_connection, R.string.home_retry};

    final Icon icon;
    /** The name of the receiver, or the title of a card that says what is wrong. */
    final String title;
    /** Whether {@link #title} is the name of the receiver, which is set larger. */
    final boolean titleIsName;
    /** The green dot of a receiver that is ready, before {@link #status}. */
    final boolean readyDot;
    /** The line of state under the name; null on a card with a title. */
    final String status;
    /** The sentence; null when there is none. */
    final String sentence;
    /** Whether the thin ring turns under the sentence. */
    final boolean ring;
    final List<Action> actions;
    /** Whether the card is the wide one, 47 cqw instead of 40. */
    final boolean wide;
    /** The small line over {@link #command}; null with it. */
    final String commandHint;
    /** The command that gives the permission from a computer; null when none. */
    final String command;
    /**
     * The steps the viewer takes, numbered under the sentence, each a line of the list; none
     * on every card but the one that offers the remote of the card ({@link RemoteWords}).
     */
    final List<String> steps;
    /**
     * The small line under {@link #steps}, as a note: the television will show a warning of
     * its own as the setting is turned on. On every card that tells steps, however many;
     * null on every other card.
     */
    final String warning;
    /**
     * Whether the title and the sentence break their lines balanced: on the cards of the remote
     * of the card ({@link RemoteWords}), whose sentences of three lines left a word or two
     * alone on the last one. Every other card breaks them as Android does by default.
     */
    final boolean balanced;

    private HomeCard(Icon icon, String title, boolean titleIsName, boolean readyDot,
            String status, String sentence, boolean ring, List<Action> actions, boolean wide) {
        this(icon, title, titleIsName, readyDot, status, sentence, ring, actions, wide, null,
                null, Collections.emptyList(), null, false);
    }

    private HomeCard(Icon icon, String title, boolean titleIsName, boolean readyDot,
            String status, String sentence, boolean ring, List<Action> actions, boolean wide,
            String commandHint, String command, List<String> steps, String warning,
            boolean balanced) {
        this.icon = icon;
        this.title = title;
        this.titleIsName = titleIsName;
        this.readyDot = readyDot;
        this.status = status;
        this.sentence = sentence;
        this.ring = ring;
        this.actions = actions;
        this.wide = wide;
        this.commandHint = commandHint;
        this.command = command;
        this.steps = steps;
        this.warning = warning;
        this.balanced = balanced;
    }

    /**
     * The card of a message ({@link HomeMessages}): a title and a sentence, the buttons that
     * answer it, and the command with the line over it, both null when there is none.
     */
    static HomeCard message(Icon icon, String title, String sentence, List<Action> actions,
            boolean wide, String commandHint, String command) {
        return new HomeCard(icon, title, false, false, null, sentence, false,
                Collections.unmodifiableList(actions), wide, commandHint, command,
                Collections.emptyList(), null, false);
    }

    /**
     * The wide card of a message of the remote of the card with no steps, its lines balanced
     * as on the card of the steps ({@link #balanced}).
     */
    static HomeCard balanced(Icon icon, String title, String sentence, List<Action> actions) {
        return new HomeCard(icon, title, false, false, null, sentence, false,
                Collections.unmodifiableList(actions), true, null, null,
                Collections.emptyList(), null, true);
    }

    /**
     * The wide card of a message whose sentence leads to {@code steps}, numbered under it, and
     * {@code warning} in small under them; a step alone is not numbered
     * ({@link HomeCardViews#number}).
     */
    static HomeCard steps(Icon icon, String title, String sentence, List<String> steps,
            String warning, List<Action> actions) {
        return new HomeCard(icon, title, false, false, null, sentence, false,
                Collections.unmodifiableList(actions), true, null, null,
                Collections.unmodifiableList(steps), warning, true);
    }

    /** Whether {@code other} says and offers the same: the screen draws it again only if not. */
    @Override public boolean equals(Object other) {
        if (!(other instanceof HomeCard)) return false;
        HomeCard card = (HomeCard) other;
        return icon == card.icon && titleIsName == card.titleIsName
                && readyDot == card.readyDot && ring == card.ring && wide == card.wide
                && Objects.equals(title, card.title) && Objects.equals(status, card.status)
                && Objects.equals(sentence, card.sentence) && actions.equals(card.actions)
                && Objects.equals(commandHint, card.commandHint)
                && Objects.equals(command, card.command) && steps.equals(card.steps)
                && Objects.equals(warning, card.warning) && balanced == card.balanced;
    }

    @Override public int hashCode() {
        return Objects.hash(icon, title, status, sentence, actions, command, steps, warning);
    }

    /**
     * @param retrying whether "Réessayer" was pressed less than {@link #RETRYING_MS} ago
     * @param connectionScreen whether Android has a screen for the network, which
     *     "Connexion" opens; the button is hidden where it has none
     * @param device the words that name this device ({@link DeviceWord}), where the
     *     design says "la TV"
     */
    static HomeCard of(Readiness now, Texts texts, boolean retrying, boolean connectionScreen,
            String device) {
        String choose = format(texts.of(R.string.home_choose), now.name);
        switch (now.phase) {
            case READY:
                return named(now, true, texts.of(R.string.home_ready), choose, false);
            case STARTING:
                return named(now, false, texts.of(R.string.home_starting), choose, true);
            case ANNOUNCING:
                return named(now, false, texts.of(R.string.home_announcing), choose, true);
            case SESSION:
                return named(now, false, texts.of(R.string.home_session),
                        now.sender == null || now.sender.isEmpty() ? null
                                : format(texts.of(R.string.home_session_from), now.sender),
                        false);
            case NO_NETWORK:
                return new HomeCard(Icon.WIFI, texts.of(R.string.home_no_network), false,
                        false, null, format(texts.of(R.string.home_no_network_say), device), false,
                        connectionScreen
                                ? Collections.unmodifiableList(
                                        Arrays.asList(Action.CLOSE, Action.CONNECTION))
                                : Collections.singletonList(Action.CLOSE),
                        true);
            case NOT_ANNOUNCED:
                return retrying(texts, retrying, R.string.home_not_announced,
                        R.string.home_not_announced_say);
            case START_FAILED:
                return retrying(texts, retrying, R.string.home_start_failed,
                        R.string.home_start_failed_say);
            default:
                throw new IllegalArgumentException("No card for " + now.phase);
        }
    }

    private static HomeCard named(Readiness now, boolean dot, String status, String sentence,
            boolean ring) {
        return new HomeCard(Icon.AIRPLAY, now.name, true, dot, status, sentence, ring,
                Collections.emptyList(), false);
    }

    private static HomeCard retrying(Texts texts, boolean retrying, int title, int sentence) {
        return new HomeCard(Icon.AIRPLAY,
                texts.of(retrying ? R.string.home_retrying : title), false, false, null,
                texts.of(sentence), true, Collections.singletonList(Action.RETRY), false);
    }

    /** The one place a text is a format; put together as the system does. */
    private static String format(String text, String value) {
        return String.format(Locale.ROOT, text, value);
    }

    /**
     * What "Réessayer" has the receiver try again at once, in {@code phase}: a start that
     * failed while its own retry is still waiting, and not one already under way, so that
     * two cores never listen at once; an announcement while a receiver listens to be
     * announced.
     *
     * @param startWaiting whether the service waits to start the receiver again by itself
     * @param listening whether a receiver listens, which an announcement names
     */
    static Retry retry(Readiness.Phase phase, boolean startWaiting, boolean listening) {
        switch (phase) {
            case START_FAILED: return startWaiting ? Retry.START : Retry.NOTHING;
            case NOT_ANNOUNCED: return listening ? Retry.ANNOUNCEMENT : Retry.NOTHING;
            default: return Retry.NOTHING;
        }
    }

    /**
     * What the card does, lying on {@code ground}, when a screen of a session (the code, the
     * mirror, a video, the music) comes in front of it: one card on screen at a time
     * (design, states 15 and 16), the card of the home screen leaves. Over what is on screen
     * it closes: a session opens its screen by itself there. On the scene it only hides, the
     * scene staying under that screen: MoonCast has to
     * stay open for the next session to be seen, and on a telephone the receiver lives only
     * while it is; the card comes back when the home screen is in front again.
     */
    static Covered covered(CardGround ground) {
        return ground == CardGround.OVER_SCREEN ? Covered.CLOSE : Covered.HIDE;
    }

    /**
     * How far from the top of a screen {@code height} high the card stays on the scene of
     * MoonCast, in pixels: under the row of its name and its clock, which stands
     * {@code logoTop} of the height from the top and is {@code row} high, and a {@code gap}
     * under it. Nothing on a screen not laid out yet.
     */
    static int sceneClearance(int height, float logoTop, int row, int gap) {
        return height <= 0 ? 0 : Math.round(height * logoTop) + row + gap;
    }

    /**
     * What the home screen used to say of the receiver and the card leaves to the log, in
     * one line: the announced or listening port, a port held by another app, whether sound
     * has a separate announcement name, the pairing rule, and any refusal status.
     */
    static String diagnosis(Readiness now) {
        StringBuilder line = new StringBuilder("The home card shows ").append(now.phase);
        if (now.startFailure != null) {
            line.append("; the receiver could not start");
        }
        if (now.port != 0) {
            line.append(now.announced ? "; announced on port "
                    : "; listening on port ").append(now.port);
        }
        if (now.onAnotherPort()) {
            line.append("; another app holds port ").append(now.wantedPort);
        }
        if (now.soundName != null) {
            line.append("; sound has a separate announcement name");
        }
        if (now.codeRequired) {
            line.append("; a code is shown for every device the receiver does not know");
        }
        if (now.refusedRecord != null) {
            line.append("; the system refused to announce ").append(now.refusedRecord.serviceType)
                    .append(" (").append(refusal(now.refusalCode)).append(')');
        }
        return line.toString();
    }

    private static String refusal(int code) {
        if (code == Announcement.NO_ANSWER) return "no answer";
        if (code == Announcement.NOT_TAKEN) return "request not taken";
        return "error " + code;
    }
}
