package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;

public class ScreenWatchTest {
    private static final String SENDER_MARKER = "fixture sender label";
    private static final Class<?> MIRROR = MirrorActivity.class;
    private static final Class<?> MUSIC = MusicActivity.class;
    private static final Class<?> CODE = PairingCodeActivity.class;
    private static final Class<?> MEDIA = MediaActivity.class;

    private final FakeHost host = new FakeHost();
    /** The screens said not to have come, in order. */
    private final List<Class<?>> missed = new ArrayList<>();
    private final List<String> journal = new ArrayList<>();
    private final ScreenWatch watch = new ScreenWatch(host, missed::add, new ReceiverLog() {
        @Override public void info(String message) { journal.add(message); }
        @Override public void warn(String message, Throwable cause) { journal.add(message); }
    });

    @Test public void senderNameIsAbsentWhenTheScreenIsReportedMissing() {
        reportMissingScreen();
        assertJournalOmitsSender();
    }

    @Test public void senderNameIsAbsentWhenTheViewerAnswersTheReport() {
        Unshown report = reportMissingScreen();
        journal.clear();
        watch.answered(report);
        assertJournalOmitsSender();
    }

    @Test public void senderNameIsAbsentWhenAnotherScreenSupersedesTheReport() {
        reportMissingScreen();
        journal.clear();
        watch.onAsked(MUSIC, "music", SENDER_MARKER);
        watch.onUp(MUSIC);
        assertJournalOmitsSender();
    }

    @Test public void screenReportIsSafeToInterpolateIntoTheHomeAndWakeUpJournal() {
        Unshown report = reportMissingScreen();
        assertFalse("The screen report exposed a sender name", report.toString().contains(SENDER_MARKER));
    }

    private Unshown reportMissingScreen() {
        host.access = MirrorScreenAccess.CAN_BE_GRANTED;
        watch.onAsked(MIRROR, "mirror", SENDER_MARKER);
        host.pass(ScreenWatch.WAIT_MS);
        Unshown report = watch.unshown(host.access);
        assertNotNull(report);
        assertEquals(SENDER_MARKER, report.sender);
        return report;
    }

    private void assertJournalOmitsSender() {
        assertEquals(1, journal.size());
        assertFalse("The screen journal exposed a sender name", journal.get(0).contains(SENDER_MARKER));
    }

    // ---- When the viewer is told ----

    /**
     * Another app is in front and the app may not display over it: the system drops the
     * request, the pictures wait ten seconds for a screen and the session closes. Nothing
     * said so on the device.
     */
    @Test public void aScreenThatDidNotComeWithoutThePermissionIsToldToTheViewer() {
        host.access = MirrorScreenAccess.CAN_BE_GRANTED;
        watch.onAsked(MIRROR, "mirror", "Anna's iPhone");
        host.pass(ScreenWatch.WAIT_MS);

        assertEquals(1, host.told.size());
        assertEquals(Unshown.What.SESSION_FROM, host.told.get(0).what);
        assertEquals("Anna's iPhone", host.told.get(0).sender);
        assertEquals(Unshown.Remedy.ALLOW, host.told.get(0).remedy);
    }

    @Test public void screenFailureJournalDoesNotNameTheSender() {
        String name = "screen redaction fixture";
        host.access = MirrorScreenAccess.CAN_BE_GRANTED;
        watch.onAsked(MIRROR, "mirror", name);
        host.pass(ScreenWatch.WAIT_MS);
        Unshown said = watch.unshown(host.access);
        assertNotNull(said);
        assertEquals(name, said.sender);
        watch.answered(said);

        watch.onAsked(MIRROR, "mirror", name);
        host.pass(ScreenWatch.WAIT_MS);
        watch.onAsked(MUSIC, "music", name);
        watch.onUp(MUSIC);

        assertEquals(4, journal.size());
        assertFalse("The screen failure journal logged the sender name",
                journal.stream().anyMatch(line -> line.contains(name)));
    }

    @Test public void nothingIsToldBeforeTheScreenHadItsTime() {
        host.access = MirrorScreenAccess.CAN_BE_GRANTED;
        watch.onAsked(MIRROR, "mirror", "Anna's iPhone");
        host.pass(ScreenWatch.WAIT_MS - 1);
        assertEquals(0, host.told.size());
    }

    /** The app was in front, or the system had another reason to let it through. */
    @Test public void aScreenThatCameIsNotTold() {
        host.access = MirrorScreenAccess.CAN_BE_GRANTED;
        watch.onAsked(MIRROR, "mirror", "Anna's iPhone");
        host.pass(200);
        watch.onUp(MIRROR);
        host.pass(10 * ScreenWatch.WAIT_MS);

        assertEquals(0, host.told.size());
        assertEquals(0, host.waiting());
        assertNull(watch.unshown(MirrorScreenAccess.CAN_BE_GRANTED));
    }

    /** A second video of the same sender: its screen is there, nothing is to come. */
    @Test public void aScreenAlreadyUpIsNotWaitedFor() {
        host.access = MirrorScreenAccess.CAN_BE_GRANTED;
        watch.onUp(MIRROR);
        watch.onAsked(MIRROR, "mirror", "Anna's iPhone");
        assertEquals(0, host.waiting());
    }

    @Test public void aScreenThatWentDownIsWaitedForWhenAskedAgain() {
        host.access = MirrorScreenAccess.CAN_BE_GRANTED;
        watch.onUp(MIRROR);
        watch.onDown(MIRROR);
        watch.onAsked(MIRROR, "mirror", "Anna's iPhone");
        host.pass(ScreenWatch.WAIT_MS);
        assertEquals(1, host.told.size());
    }

    /**
     * A session ended as its screen came up, and the next one asks for the screen: the
     * time the first was given, left running, would judge the second before its own.
     */
    @Test public void aScreenAskedAgainIsGivenItsWholeTime() {
        host.access = MirrorScreenAccess.CAN_BE_GRANTED;
        watch.onAsked(MIRROR, "mirror", "Anna's iPhone");
        host.pass(1_000);
        watch.onUp(MIRROR);
        watch.onDown(MIRROR);
        host.pass(1_000);
        watch.onAsked(MIRROR, "mirror", "Anna's iPhone");

        host.pass(ScreenWatch.WAIT_MS - 1);
        assertEquals(0, host.told.size());
        host.pass(1);
        assertEquals(1, host.told.size());
    }

    /** Asking for the permission would be the wrong thing to say. */
    @Test public void aScreenThatDidNotComeAlthoughAllowedIsNotToldAsAMissingPermission() {
        host.access = MirrorScreenAccess.GRANTED;
        watch.onAsked(MIRROR, "mirror", "Anna's iPhone");
        host.pass(ScreenWatch.WAIT_MS);

        assertEquals(0, host.told.size());
        assertNull(watch.unshown(MirrorScreenAccess.GRANTED));
    }

    /**
     * What asked for a screen that did not come may ask for it again: the board of the code
     * kept waiting for its screen, and opened none for the codes after. With the permission or without it.
     */
    @Test public void aScreenThatDidNotComeIsSaidToWhatAskedForIt() {
        host.access = MirrorScreenAccess.CAN_BE_GRANTED;
        watch.onAsked(CODE, "pairing code", null);
        host.pass(ScreenWatch.WAIT_MS - 1);
        assertEquals("not before its time", List.of(), missed);
        host.pass(1);
        assertEquals(List.of(CODE), missed);

        host.access = MirrorScreenAccess.GRANTED;
        watch.onAsked(MUSIC, "music", "Anna's iPhone");
        host.pass(ScreenWatch.WAIT_MS);
        assertEquals(List.of(CODE, MUSIC), missed);
    }

    @Test public void aScreenThatCameIsNotSaidMissed() {
        host.access = MirrorScreenAccess.CAN_BE_GRANTED;
        watch.onAsked(CODE, "pairing code", null);
        host.pass(200);
        watch.onUp(CODE);
        watch.onAsked(MIRROR, "mirror", "Anna's iPhone");
        watch.close();
        host.pass(10 * ScreenWatch.WAIT_MS);
        assertEquals(List.of(), missed);
    }

    @Test public void theSameScreenAskedTwiceIsToldOnce() {
        host.access = MirrorScreenAccess.CAN_BE_GRANTED;
        watch.onAsked(MIRROR, "mirror", "Anna's iPhone");
        host.pass(1_000);
        watch.onAsked(MIRROR, "mirror", "Anna's iPhone");
        host.pass(10 * ScreenWatch.WAIT_MS);
        assertEquals(1, host.told.size());
    }

    @Test public void eachScreenIsWaitedForByItself() {
        host.access = MirrorScreenAccess.CAN_BE_GRANTED;
        watch.onAsked(MUSIC, "music", "Anna's iPhone");
        host.pass(1_000);
        watch.onAsked(CODE, "pairing code", null);
        watch.onUp(MUSIC);
        host.pass(ScreenWatch.WAIT_MS);

        assertEquals(1, host.told.size());
        assertEquals(Unshown.What.CODE, host.told.get(0).what);
    }

    /**
     * Seen on the bench: the music screen asked back in front as a video ended, and the
     * photo that took the place of the video asked for the media screen in the same
     * moment. The music screen never started under it, and was taken for a screen that did
     * not come.
     */
    @Test public void aScreenCoveredByOneAskedAfterItIsNotTold() {
        host.access = MirrorScreenAccess.CAN_BE_GRANTED;
        watch.onAsked(MUSIC, "music", "Anna's iPhone");
        host.pass(11);
        watch.onAsked(MEDIA, "media", "Anna's iPhone");
        host.pass(100);
        watch.onUp(MEDIA);
        host.pass(10 * ScreenWatch.WAIT_MS);

        assertEquals(0, host.told.size());
        assertEquals("nothing left to judge, nor to write down", 0, host.waiting());
        assertNull(watch.unshown(MirrorScreenAccess.CAN_BE_GRANTED));
    }

    /** As on the bench: the media screen of the video was still up when the photo asked. */
    @Test public void aScreenCoveredByANewOneOfAScreenStillUpIsNotTold() {
        host.access = MirrorScreenAccess.CAN_BE_GRANTED;
        watch.onUp(MEDIA);
        watch.onAsked(MUSIC, "music", "Anna's iPhone");
        watch.onAsked(MEDIA, "media", "Anna's iPhone");
        // The new media screen starts before the one of the video is stopped.
        watch.onUp(MEDIA);
        watch.onDown(MEDIA);
        host.pass(10 * ScreenWatch.WAIT_MS);

        assertEquals(0, host.told.size());
        assertEquals(0, host.waiting());
    }

    /** A screen asked after the one that came up is to come over it: it is waited for. */
    @Test public void aScreenAskedAfterTheOneThatCameUpIsStillWaitedFor() {
        host.access = MirrorScreenAccess.CAN_BE_GRANTED;
        watch.onAsked(MEDIA, "media", "Anna's iPhone");
        watch.onAsked(MUSIC, "music", "Anna's iPhone");
        watch.onUp(MEDIA);
        host.pass(ScreenWatch.WAIT_MS);

        assertEquals(1, host.told.size());
    }

    /** A screen up again, not asked since the other one was, covers nothing that came. */
    @Test public void aScreenUpAgainWithoutBeingAskedCoversNothing() {
        host.access = MirrorScreenAccess.CAN_BE_GRANTED;
        watch.onAsked(MEDIA, "media", "Anna's iPhone");
        watch.onUp(MEDIA);
        watch.onDown(MEDIA);
        watch.onAsked(MUSIC, "music", "Anna's iPhone");
        // The device gives the media screen it took back.
        watch.onUp(MEDIA);
        host.pass(ScreenWatch.WAIT_MS);

        assertEquals(1, host.told.size());
    }

    // ---- When it is taken back ----

    /** It says the same, and offers the permission: the viewer is looking at it. */
    @Test public void theHomeScreenTakesBackWhatTheViewerWasTold() {
        missAMirror();
        watch.onHomeUp();
        assertEquals(1, host.takenBack);
    }

    @Test public void nothingIsTakenBackThatWasNotTold() {
        watch.onHomeUp();
        watch.onUp(MIRROR);
        assertEquals(0, host.takenBack);
    }

    @Test public void whatWasToldIsTakenBackOnce() {
        missAMirror();
        watch.onHomeUp();
        watch.onHomeUp();
        watch.onUp(MUSIC);
        assertEquals(1, host.takenBack);
    }

    /** The device shows a sender: a notice that it could not is in the way. */
    @Test public void aScreenThatComesLaterTakesBackWhatTheViewerWasTold() {
        missAMirror();
        watch.onAsked(MUSIC, "music", "Anna's iPhone");
        watch.onUp(MUSIC);
        assertEquals(1, host.takenBack);
    }

    // ---- What the home screen is given to say ----

    @Test public void theHomeScreenSaysItForAsLongAsThePermissionIsMissing() {
        missAMirror();
        watch.onHomeUp();
        host.pass(3_600_000);

        Unshown said = watch.unshown(MirrorScreenAccess.CAN_BE_GRANTED);
        assertNotNull(said);
        assertEquals("Anna's iPhone", said.sender);
    }

    @Test public void itIsForgottenOnceThePermissionIsGiven() {
        missAMirror();
        assertNull(watch.unshown(MirrorScreenAccess.GRANTED));
        assertEquals("the notification goes with it", 1, host.takenBack);
        assertNull("and does not come back if the permission is withdrawn",
                watch.unshown(MirrorScreenAccess.CAN_BE_GRANTED));
    }

    /**
     * The app was opened first, and the next session got its screen: the home screen does
     * not say again, after it, that one did not show. Its card that offers the permission still says what is missing.
     */
    @Test public void aLaterScreenThatCameErasesWhatWasMissed() {
        missAMirror();
        watch.onHomeUp();
        watch.onAsked(MIRROR, "mirror", "Anna's iPhone");
        watch.onUp(MIRROR);
        assertNull(watch.unshown(MirrorScreenAccess.CAN_BE_GRANTED));
    }

    /** The viewer answered the card that said it: the next home screen does not say it again. */
    @Test public void whatTheViewerAnsweredIsForgotten() {
        missAMirror();
        watch.onHomeUp();
        Unshown said = watch.unshown(MirrorScreenAccess.CAN_BE_GRANTED);
        watch.answered(said);
        assertNull(watch.unshown(MirrorScreenAccess.CAN_BE_GRANTED));
    }

    /** One that did not show after the card was drawn is said in its turn. */
    @Test public void anAnswerToAnOlderOneLeavesTheNewerOne() {
        missAMirror();
        Unshown said = watch.unshown(MirrorScreenAccess.CAN_BE_GRANTED);
        watch.onAsked(CODE, "pairing code", null);
        host.pass(ScreenWatch.WAIT_MS);
        watch.answered(said);

        Unshown newer = watch.unshown(MirrorScreenAccess.CAN_BE_GRANTED);
        assertNotNull(newer);
        assertEquals(Unshown.What.CODE, newer.what);
        watch.answered(null);
        assertNotNull(watch.unshown(MirrorScreenAccess.CAN_BE_GRANTED));
    }

    /**
     * A low-memory device that is no television never gives the permission: the home
     * screen would warn for ever of a session of long ago.
     */
    @Test public void whereThePermissionCannotBeGivenALaterScreenThatCameErasesIt() {
        host.access = MirrorScreenAccess.UNAVAILABLE;
        watch.onAsked(MIRROR, "mirror", "Anna's iPhone");
        host.pass(ScreenWatch.WAIT_MS);
        assertEquals(Unshown.Remedy.OPEN_FIRST, host.told.get(0).remedy);
        assertNotNull(watch.unshown(MirrorScreenAccess.UNAVAILABLE));

        watch.onAsked(MUSIC, "music", "Anna's iPhone");
        watch.onUp(MUSIC);
        assertNull(watch.unshown(MirrorScreenAccess.UNAVAILABLE));
    }

    /** A slow device: the screen was let through, and only took longer than it was given. */
    @Test public void aScreenThatComesLateWasNotMissedAfterAll() {
        missAMirror();
        watch.onUp(MIRROR);

        assertEquals(1, host.takenBack);
        assertNull(watch.unshown(MirrorScreenAccess.CAN_BE_GRANTED));
    }

    @Test public void theLastOneMissedIsTheOneSaid() {
        missAMirror();
        watch.onAsked(CODE, "pairing code", null);
        host.pass(ScreenWatch.WAIT_MS);

        assertEquals(2, host.told.size());
        assertEquals(Unshown.What.CODE, watch.unshown(MirrorScreenAccess.CAN_BE_GRANTED).what);
    }

    @Test public void closingForgetsTheScreensAwaited() {
        host.access = MirrorScreenAccess.CAN_BE_GRANTED;
        watch.onAsked(MIRROR, "mirror", "Anna's iPhone");
        watch.close();
        host.pass(10 * ScreenWatch.WAIT_MS);

        assertEquals(0, host.told.size());
        assertEquals(0, host.waiting());
    }

    @Test public void closingTakesBackWhatTheViewerWasTold() {
        missAMirror();
        watch.close();
        assertEquals(1, host.takenBack);
    }

    private void missAMirror() {
        host.access = MirrorScreenAccess.CAN_BE_GRANTED;
        watch.onAsked(MIRROR, "mirror", "Anna's iPhone");
        host.pass(ScreenWatch.WAIT_MS);
        assertEquals(1, host.told.size());
    }

    /** Runs what is due as its time passes, in the order it is due. */
    private static final class FakeHost implements ScreenWatch.Host {
        final List<Unshown> told = new ArrayList<>();
        int takenBack;
        MirrorScreenAccess access = MirrorScreenAccess.GRANTED;
        private final List<Runnable> tasks = new ArrayList<>();
        private final List<Long> dueAt = new ArrayList<>();
        private long now;

        @Override public void after(long delayMs, Runnable task) {
            tasks.add(task);
            dueAt.add(now + delayMs);
        }

        @Override public void cancel(Runnable task) {
            for (int i = tasks.size() - 1; i >= 0; i--) {
                if (tasks.get(i) == task) {
                    tasks.remove(i);
                    dueAt.remove(i);
                }
            }
        }

        @Override public MirrorScreenAccess access() {
            return access;
        }

        @Override public void tell(Unshown unshown) {
            told.add(unshown);
        }

        @Override public void takeBack() {
            takenBack++;
        }

        int waiting() {
            return tasks.size();
        }

        void pass(long millis) {
            long end = now + millis;
            while (true) {
                int next = -1;
                for (int i = 0; i < tasks.size(); i++) {
                    if (dueAt.get(i) <= end && (next < 0 || dueAt.get(i) < dueAt.get(next))) {
                        next = i;
                    }
                }
                if (next < 0) break;
                now = Math.max(now, dueAt.get(next));
                Runnable due = tasks.remove(next);
                dueAt.remove(next);
                due.run();
            }
            now = end;
        }
    }
}
