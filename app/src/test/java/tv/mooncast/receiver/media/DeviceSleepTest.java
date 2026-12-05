package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/**
 * What the sleep of the device ends of what is shown, from what the video says of itself: the
 * rule alone. The presenter and the video together are tested in ScreenTakenTest and
 * MediaPresenterTest.
 */
public class DeviceSleepTest {
    private final List<String> did = new ArrayList<>();
    private boolean playsUnpaused;
    private boolean unseen;
    /** What the video answers when told the device paused it as it goes to sleep. */
    private boolean endsAsleep;
    /** The video answers to its sleep while the order it was given has not changed it yet. */
    private boolean pausedByTheOrder;
    /** The order ends the video itself, as Stop does. */
    private boolean endedByTheOrder;
    /** What Android says of the device when asked whether it is awake. */
    private boolean awake = true;

    private final DeviceSleep sleep = new DeviceSleep(new DeviceSleep.Shown() {
        @Override public boolean playsUnpaused() { return playsUnpaused; }

        @Override public boolean heardAlone() { return unseen; }

        @Override public boolean endsAsleep() {
            did.add("asleep told");
            return endsAsleep;
        }
    }, order -> {
        did.add("order " + order);
        if (pausedByTheOrder) playsUnpaused = false;
        if (endedByTheOrder) {
            playsUnpaused = false;
            unseen = false;
        }
    }, () -> did.add("ended"), () -> {
        did.add("ended");
        did.add("session under it ended");
    }, () -> awake);

    /**
     * A video that becomes heard alone on a device Android says is not awake ends then, and
     * the session under it: the display went off before, and nothing looked at it again. It
     * played on a device asleep, its session open.
     */
    @Test public void aVideoHeardAloneOnADeviceAsleepEndsThenTheSessionUnderIt() {
        playsUnpaused = true;
        unseen = true;
        endsAsleep = true;
        awake = false;

        sleep.onHeardAlone();

        assertEquals(List.of("asleep told", "ended", "session under it ended"), did);
    }

    /** On an awake device it ends nothing, and asks the video nothing. */
    @Test public void aVideoHeardAloneOnAnAwakeDeviceEndsNothing() {
        playsUnpaused = true;
        unseen = true;
        endsAsleep = true;

        sleep.onHeardAlone();

        assertEquals(List.of(), did);
    }

    /**
     * Heard alone, and ended by the order itself, Stop, as the device sleeps: the session
     * under it ends as well, as when the sleep ends the video. It stayed open under nothing,
     * the order of pause and the display off ending both.
     */
    @Test public void aVideoHeardAloneEndedByTheOrderAsleepEndsTheSessionUnderIt() {
        playsUnpaused = true;
        unseen = true;
        endedByTheOrder = true;
        endsAsleep = true;

        sleep.onSessionOrder(ViewerCommand.STOP, false);

        assertEquals(List.of("asleep told", "ended", "session under it ended"), did);
    }

    /** The same order to a video on its screen ends it, and nothing more. */
    @Test public void aVideoOnItsScreenEndedByTheOrderAsleepEndsNothingMore() {
        playsUnpaused = true;
        endedByTheOrder = true;

        sleep.onSessionOrder(ViewerCommand.STOP, false);

        assertEquals(List.of("order STOP", "asleep told"), did);
    }

    @Test public void anOrderOfTheDeviceAwakeIsAnOrderAndNothingMore() {
        playsUnpaused = true;
        unseen = true;
        endsAsleep = true;

        sleep.onSessionOrder(ViewerCommand.PLAY_PAUSE, true);

        assertEquals(List.of("order PLAY_PAUSE"), did);
    }

    @Test public void aVideoThatPlayedAndThatTheSleepEndsEndsAfterTheOrder() {
        playsUnpaused = true;
        pausedByTheOrder = true;
        endsAsleep = true;

        sleep.onSessionOrder(ViewerCommand.PLAY_PAUSE, false);

        assertEquals(List.of("order PLAY_PAUSE", "asleep told", "ended"), did);
    }

    /** One the sleep marks to end with its screen stays for now. */
    @Test public void aVideoThatPlayedAndStaysForItsScreenDoesNotEndYet() {
        playsUnpaused = true;

        sleep.onSessionOrder(ViewerCommand.PLAY_PAUSE, false);

        assertEquals(List.of("order PLAY_PAUSE", "asleep told"), did);
    }

    /** Paused before the order, it was not paused by the sleep: it is not even told of it. */
    @Test public void aVideoPausedBeforeTheOrderOnItsScreenIsNotToldOfTheSleep() {
        endsAsleep = true;

        sleep.onSessionOrder(ViewerCommand.PLAY_PAUSE, false);

        assertEquals(List.of("order PLAY_PAUSE"), did);
    }

    /** Heard alone, played or paused, it ends, and the session under it after it. */
    @Test public void aVideoHeardAloneEndsAsleepAndTheSessionUnderItAfterIt() {
        for (boolean played : new boolean[] {true, false}) {
            did.clear();
            playsUnpaused = played;
            unseen = true;
            endsAsleep = true;

            sleep.onSessionOrder(ViewerCommand.PLAY_PAUSE, false);

            assertEquals(List.of("asleep told", "ended", "session under it ended"), did);
        }
    }

    @Test public void theDisplayOffEndsAVideoHeardAloneAndTheSessionUnderIt() {
        unseen = true;
        endsAsleep = true;

        sleep.onDeviceAsleep();

        assertEquals(List.of("asleep told", "ended", "session under it ended"), did);
    }

    /** A video on its screen ends with that screen, or stays for the device to give it back. */
    @Test public void theDisplayOffLeavesWhatHasAScreenToItsScreen() {
        playsUnpaused = true;
        endsAsleep = true;

        sleep.onDeviceAsleep();

        assertEquals(List.of(), did);
    }

    /** Heard alone with nothing that plays any more: nothing ends. */
    @Test public void theDisplayOffEndsNothingWhenTheVideoSaysItHasNothingToEnd() {
        unseen = true;

        sleep.onDeviceAsleep();

        assertEquals(List.of("asleep told"), did);
    }
}
