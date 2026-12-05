package tv.mooncast.receiver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * What the card of the home screen says before it shows the receiver, while something is
 * missing (design, states 9 to 13 and 40): one message at a time, each
 * with a button that answers it, in the order of what matters most. A message that is
 * answered gives way to the next one, until the next opening of the app ({@link RemoteOffer}
 * says what one is): nothing is kept of it, no preference and no file ({@link HomeAnswers}).
 * A message whose cause is gone, a permission given, leaves by itself.
 *
 * <ol>
 *   <li>{@link Message#FOREGROUND}: the system refused the service its place in the
 *       foreground (state 13).
 *   <li>{@link Message#UNSHOWN}: a screen a sender brought up could not be shown (state 12).
 *       It says what is (the restart wording): it is gone, and is started again.
 *   <li>{@link Message#ALLOW}, then {@link Message#KEEP_OPEN} or {@link Message#OPEN_FIRST}:
 *       the app may not display over other apps (states 9, 10, 11). "Plus tard" on the first
 *       leads to the second, as in the design. Where the permission can be given, the
 *       second carries the command that gives it from a computer, in a small line,
 *       on the narrow card of the design, as the third.
 *   <li>{@link Message#NOTIFICATIONS}: the app may not show notifications, and Android may
 *       still ask (state 40); "Continuer" opens the dialog of the system.
 *   <li>{@link Message#REMOTE}: the service that gives the card of the music the remote may be
 *       turned on, offered at each opening while it is off ({@link RemoteOffer}); the card
 *       says the steps, and "Ouvrir les réglages" opens the screen they start from
 *       ({@link RemoteScreens}, {@link RemoteWords}).
 *   <li>{@link Message#REMOTE_ON}: back from there, the service on: "Le réglage est
 *       activé", once ({@link RemoteTrip}).
 * </ol>
 */
final class HomeMessages {
    /** A message of the card, in the order they come. */
    enum Message {
        FOREGROUND, UNSHOWN, ALLOW, KEEP_OPEN, OPEN_FIRST, NOTIFICATIONS, REMOTE, REMOTE_ON
    }

    /** Every text a message may say, for a test that each is in both languages. */
    static final int[] TEXTS = {R.string.home_later, R.string.home_allow,
        R.string.home_open_settings, R.string.home_continue, R.string.home_allow_title, R.string.home_allow_say,
        R.string.home_keep_open_title, R.string.home_keep_open_say,
        R.string.home_open_first_say, R.string.home_command_also, R.string.home_command_only,
        R.string.home_unshown_again_from, R.string.home_unshown_again,
        R.string.home_unshown_code_again, R.string.home_refused_title,
        R.string.home_refused_say, R.string.home_was_refused_title,
        R.string.home_was_refused_say, R.string.home_notifications_title,
        R.string.home_notifications_say, R.string.unshown_session, R.string.unshown_code,
        R.string.home_remote_title};

    private HomeMessages() {}

    /**
     * The message the card says now; null when it says none and shows the receiver.
     *
     * @param foreground what became of the place of the service in the foreground
     * @param unshown what could not be shown, until ScreenWatch forgets it; null
     * @param offer what gives the app the permission to display over other apps
     * @param asksNotifications whether the app may still ask to show notifications
     * @param answered the messages answered since the app was opened
     */
    static Message first(ForegroundPlace.Note foreground, Unshown unshown,
            MirrorScreenAccess.Offer offer, boolean asksNotifications, Set<Message> answered) {
        return first(foreground, unshown, offer, asksNotifications, false, answered);
    }

    /**
     * The message the card says now, the service that gives the card of the music the remote
     * offered or not; see the other {@link #first}.
     *
     * @param offersRemote whether the card offers that service ({@link RemoteOffer#due})
     */
    static Message first(ForegroundPlace.Note foreground, Unshown unshown,
            MirrorScreenAccess.Offer offer, boolean asksNotifications, boolean offersRemote,
            Set<Message> answered) {
        return first(foreground, unshown, offer, asksNotifications, offersRemote, false,
                answered);
    }

    /**
     * The message the card says now, back from the settings with the service on or not;
     * see the other {@link #first}.
     *
     * @param remoteOn whether the card says the service was turned on ({@link RemoteTrip})
     */
    static Message first(ForegroundPlace.Note foreground, Unshown unshown,
            MirrorScreenAccess.Offer offer, boolean asksNotifications, boolean offersRemote,
            boolean remoteOn, Set<Message> answered) {
        for (Message due : due(foreground, unshown, offer, asksNotifications, offersRemote,
                remoteOn)) {
            if (!answered.contains(due)) return due;
        }
        return null;
    }

    private static List<Message> due(ForegroundPlace.Note foreground, Unshown unshown,
            MirrorScreenAccess.Offer offer, boolean asksNotifications, boolean offersRemote,
            boolean remoteOn) {
        List<Message> due = new ArrayList<>();
        if (foreground != ForegroundPlace.Note.NONE) due.add(Message.FOREGROUND);
        if (unshown != null) due.add(Message.UNSHOWN);
        switch (offer) {
            case SETTING:
                due.add(Message.ALLOW);
                due.add(Message.KEEP_OPEN);
                break;
            case COMMAND:
                due.add(Message.KEEP_OPEN);
                break;
            case OPEN_FIRST:
                due.add(Message.OPEN_FIRST);
                break;
            default:
                break;
        }
        if (asksNotifications) due.add(Message.NOTIFICATIONS);
        if (offersRemote) due.add(Message.REMOTE);
        if (remoteOn) due.add(Message.REMOTE_ON);
        return due;
    }

    /**
     * The card of {@code message}.
     *
     * @param command the command that gives the permission from a computer
     * @param remoteScreen the screen "Ouvrir les réglages" of {@link Message#REMOTE} opens,
     *        whose steps the card says ({@link RemoteWords})
     * @param remoteStage where the viewer is on the way to that screen
     */
    static HomeCard card(Message message, HomeCard.Texts texts, ForegroundPlace.Note foreground,
            Unshown unshown, MirrorScreenAccess.Offer offer, String command,
            RemoteScreens.Choice remoteScreen, RemoteTrip.Stage remoteStage) {
        List<HomeCard.Action> later = Arrays.asList(HomeCard.Action.LATER,
                message == Message.ALLOW ? HomeCard.Action.ALLOW : HomeCard.Action.CONTINUE);
        List<HomeCard.Action> next = Collections.singletonList(HomeCard.Action.CONTINUE);
        switch (message) {
            case FOREGROUND:
                return HomeCard.message(HomeCard.Icon.AIRPLAY,
                        texts.of(ForegroundWords.title(foreground)),
                        texts.of(ForegroundWords.sentence(foreground)), next, false, null, null);
            case UNSHOWN:
                return HomeCard.message(HomeCard.Icon.AIRPLAY,
                        UnshownWords.cardTitle(texts::of, unshown),
                        UnshownWords.cardSentence(texts::of, unshown), next, false, null, null);
            case ALLOW:
                return HomeCard.message(HomeCard.Icon.AIRPLAY,
                        texts.of(R.string.home_allow_title), texts.of(R.string.home_allow_say),
                        later, true, null, null);
            case KEEP_OPEN:
                return HomeCard.message(HomeCard.Icon.AIRPLAY,
                        texts.of(R.string.home_keep_open_title),
                        texts.of(R.string.home_keep_open_say), next, false,
                        texts.of(offer == MirrorScreenAccess.Offer.SETTING
                                ? R.string.home_command_also : R.string.home_command_only),
                        command);
            case OPEN_FIRST:
                return HomeCard.message(HomeCard.Icon.AIRPLAY,
                        texts.of(R.string.home_keep_open_title),
                        texts.of(R.string.home_open_first_say), next, false, null, null);
            case REMOTE:
                return RemoteWords.card(texts, remoteScreen, remoteStage);
            case REMOTE_ON:
                return RemoteWords.on(texts);
            default:
                return HomeCard.message(HomeCard.Icon.BELL,
                        texts.of(R.string.home_notifications_title),
                        texts.of(R.string.home_notifications_say), later, true, null, null);
        }
    }
}
