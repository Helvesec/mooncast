package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;
import tv.mooncast.receiver.Announcement.Record;
import tv.mooncast.receiver.Announcement.State;

public class AnnouncementTest {
    private final Announcement announcement = new Announcement();

    @Test public void nothingIsAnnouncedBeforeItIsAskedFor() {
        assertEquals(State.NONE, announcement.state());
        assertNull(announcement.screenName());
    }

    @Test public void askingIsNotBeingAnnounced() {
        announcement.begin(7000);
        assertEquals(State.PENDING, announcement.state());
        assertEquals(7000, announcement.port());
    }

    @Test public void oneRecordAnnouncedIsNotEnough() {
        int attempt = announcement.begin(7000);
        announcement.onRegistered(attempt, Record.SCREEN, "MoonCast");
        assertEquals(State.PENDING, announcement.state());
    }

    @Test public void bothRecordsAnnouncedIsAnnounced() {
        int attempt = announcement.begin(7000);
        announcement.onRegistered(attempt, Record.SOUND, "A1B2C3D4E5F6@MoonCast");
        announcement.onRegistered(attempt, Record.SCREEN, "MoonCast");
        assertEquals(State.ANNOUNCED, announcement.state());
        assertEquals("MoonCast", announcement.screenName());
        assertEquals("MoonCast", announcement.soundName());
    }

    @Test public void theNameIsTheOneTheSystemAnswers() {
        int attempt = announcement.begin(7000);
        announcement.onRegistered(attempt, Record.SCREEN, "MoonCast (2)");
        announcement.onRegistered(attempt, Record.SOUND, "A1B2C3D4E5F6@MoonCast (3)");
        assertEquals("MoonCast (2)", announcement.screenName());
        assertEquals("MoonCast (3)", announcement.soundName());
    }

    @Test public void aRefusalIsToldAndTriedAgainAfterTwoSeconds() {
        int attempt = announcement.begin(7000);
        assertEquals(2_000, announcement.onRefused(attempt, Record.SCREEN, 3));
        assertEquals(State.REFUSED, announcement.state());
        assertEquals(Record.SCREEN, announcement.refusedRecord());
        assertEquals(3, announcement.refusalCode());
    }

    @Test public void oneRecordRefusedIsRefusedThoughTheOtherIsAnnounced() {
        int attempt = announcement.begin(7000);
        announcement.onRegistered(attempt, Record.SCREEN, "MoonCast");
        assertEquals(2_000, announcement.onRefused(attempt, Record.SOUND, 0));
        assertEquals(State.REFUSED, announcement.state());
        assertEquals(Record.SOUND, announcement.refusedRecord());

        // In the other order too.
        Announcement other = new Announcement();
        attempt = other.begin(7000);
        other.onRefused(attempt, Record.SOUND, 0);
        other.onRegistered(attempt, Record.SCREEN, "MoonCast");
        assertEquals(State.REFUSED, other.state());
    }

    @Test public void twoRefusalsOfOneAttemptAreTriedAgainOnce() {
        int attempt = announcement.begin(7000);
        assertEquals(2_000, announcement.onRefused(attempt, Record.SCREEN, 3));
        assertEquals(Announcement.NO_RETRY, announcement.onRefused(attempt, Record.SOUND, 3));
        assertEquals(Announcement.NO_RETRY, announcement.onAnswerLimit(attempt));
    }

    @Test public void theRefusalStaysToldWhileItIsTriedAgain() {
        int first = announcement.begin(7000);
        announcement.onRefused(first, Record.SCREEN, 3);
        int second = announcement.begin(7000);
        assertEquals(State.REFUSED, announcement.state());
        announcement.onRegistered(second, Record.SCREEN, "MoonCast");
        assertEquals(State.REFUSED, announcement.state());
        announcement.onRegistered(second, Record.SOUND, "A1B2C3D4E5F6@MoonCast");
        assertEquals(State.ANNOUNCED, announcement.state());
        assertNull(announcement.refusedRecord());
    }

    @Test public void eachRefusalInARowWaitsTwiceAsLongUpToAMinute() {
        long[] waits = new long[8];
        for (int i = 0; i < waits.length; i++) {
            waits[i] = announcement.onRefused(announcement.begin(7000), Record.SCREEN, 0);
        }
        assertEquals(2_000, waits[0]);
        assertEquals(4_000, waits[1]);
        assertEquals(8_000, waits[2]);
        assertEquals(60_000, waits[6]);
        assertEquals(60_000, waits[7]);
    }

    @Test public void anAnnouncementThatSucceededStartsTheWaitsOver() {
        announcement.onRefused(announcement.begin(7000), Record.SCREEN, 0);
        announcement.onRefused(announcement.begin(7000), Record.SCREEN, 0);
        int attempt = announcement.begin(7000);
        announcement.onRegistered(attempt, Record.SCREEN, "MoonCast");
        announcement.onRegistered(attempt, Record.SOUND, "A1B2C3D4E5F6@MoonCast");
        assertEquals(2_000, announcement.onRefused(announcement.begin(7000), Record.SOUND, 0));
    }

    @Test public void anAnswerOfAnEarlierAttemptCountsForNothing() {
        int first = announcement.begin(7000);
        int second = announcement.begin(7001);
        announcement.onRegistered(first, Record.SCREEN, "MoonCast");
        announcement.onRegistered(first, Record.SOUND, "A1B2C3D4E5F6@MoonCast");
        assertEquals(State.PENDING, announcement.state());
        assertEquals(Announcement.NO_RETRY, announcement.onRefused(first, Record.SCREEN, 3));
        assertEquals(State.PENDING, announcement.state());
        assertEquals(Announcement.NO_RETRY, announcement.onAnswerLimit(first));
        assertEquals(State.PENDING, announcement.state());
        assertEquals(7001, announcement.port());
        announcement.onRegistered(second, Record.SCREEN, "MoonCast");
        announcement.onRegistered(second, Record.SOUND, "A1B2C3D4E5F6@MoonCast");
        assertEquals(State.ANNOUNCED, announcement.state());
    }

    @Test public void aRecordNeverAnsweredForCountsAsRefused() {
        int attempt = announcement.begin(7000);
        announcement.onRegistered(attempt, Record.SCREEN, "MoonCast");
        assertEquals(2_000, announcement.onAnswerLimit(attempt));
        assertEquals(State.REFUSED, announcement.state());
        assertEquals(Record.SOUND, announcement.refusedRecord());
        assertEquals(Announcement.NO_ANSWER, announcement.refusalCode());
    }

    @Test public void theAnswerLimitChangesNothingOnceBothAreAnnounced() {
        int attempt = announcement.begin(7000);
        announcement.onRegistered(attempt, Record.SCREEN, "MoonCast");
        announcement.onRegistered(attempt, Record.SOUND, "A1B2C3D4E5F6@MoonCast");
        assertEquals(Announcement.NO_RETRY, announcement.onAnswerLimit(attempt));
        assertEquals(State.ANNOUNCED, announcement.state());
    }

    @Test public void anAnswerThatComesAfterTheLimitStillCounts() {
        int attempt = announcement.begin(7000);
        assertEquals(2_000, announcement.onAnswerLimit(attempt));
        assertEquals(State.REFUSED, announcement.state());
        // One record late is not both.
        assertEquals(Announcement.NO_RETRY,
                announcement.onRegistered(attempt, Record.SCREEN, "MoonCast"));
        assertEquals(State.REFUSED, announcement.state());
        // Both are announced after all: asking again, which would withdraw them, is called off.
        assertEquals(Announcement.CALL_OFF,
                announcement.onRegistered(attempt, Record.SOUND, "A1B2C3D4E5F6@MoonCast"));
        assertEquals(State.ANNOUNCED, announcement.state());
        assertNull(announcement.refusedRecord());
        assertEquals("MoonCast", announcement.screenName());
    }

    @Test public void aLateAnswerForTheOneRecordThatWasMissingCountsToo() {
        int attempt = announcement.begin(7000);
        announcement.onRegistered(attempt, Record.SCREEN, "MoonCast");
        announcement.onAnswerLimit(attempt);
        assertEquals(Announcement.CALL_OFF,
                announcement.onRegistered(attempt, Record.SOUND, "A1B2C3D4E5F6@MoonCast"));
        assertEquals(State.ANNOUNCED, announcement.state());
    }

    @Test public void anAnnouncementAnsweredLateStartsTheWaitsOver() {
        int attempt = announcement.begin(7000);
        announcement.onAnswerLimit(attempt);
        announcement.onRegistered(attempt, Record.SCREEN, "MoonCast");
        announcement.onRegistered(attempt, Record.SOUND, "A1B2C3D4E5F6@MoonCast");
        assertEquals(2_000, announcement.onRefused(announcement.begin(7000), Record.SOUND, 0));
    }

    @Test public void anAnswerInTimeCallsNothingOff() {
        int attempt = announcement.begin(7000);
        assertEquals(Announcement.NO_RETRY,
                announcement.onRegistered(attempt, Record.SCREEN, "MoonCast"));
        assertEquals(Announcement.NO_RETRY,
                announcement.onRegistered(attempt, Record.SOUND, "A1B2C3D4E5F6@MoonCast"));
    }

    @Test public void aLateAnswerOfAnAttemptAlreadyAskedAgainCountsForNothing() {
        int first = announcement.begin(7000);
        announcement.onAnswerLimit(first);
        int second = announcement.begin(7000);
        announcement.onRegistered(first, Record.SCREEN, "MoonCast");
        assertEquals(Announcement.NO_RETRY,
                announcement.onRegistered(first, Record.SOUND, "A1B2C3D4E5F6@MoonCast"));
        assertEquals(State.REFUSED, announcement.state());
        assertNull(announcement.screenName());
        assertEquals(4_000, announcement.onAnswerLimit(second));
    }

    @Test public void withdrawnRecordsAreNoLongerAnnouncedAndTheirAnswersIgnored() {
        int attempt = announcement.begin(7000);
        announcement.onRegistered(attempt, Record.SCREEN, "MoonCast");
        announcement.withdraw();
        assertEquals(State.NONE, announcement.state());
        assertNull(announcement.screenName());
        announcement.onRegistered(attempt, Record.SOUND, "A1B2C3D4E5F6@MoonCast");
        assertEquals(Announcement.NO_RETRY, announcement.onRefused(attempt, Record.SOUND, 3));
        assertEquals(Announcement.NO_RETRY, announcement.onAnswerLimit(attempt));
        assertEquals(State.NONE, announcement.state());
    }

    @Test public void aWithdrawalForgetsTheRefusalBeforeIt() {
        announcement.onRefused(announcement.begin(7000), Record.SCREEN, 3);
        announcement.withdraw();
        announcement.begin(7000);
        assertEquals(State.PENDING, announcement.state());
    }
}
