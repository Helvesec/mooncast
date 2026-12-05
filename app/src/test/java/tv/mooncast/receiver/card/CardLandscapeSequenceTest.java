package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.Test;

/** Exercises the rotation, the image reservation and the attribution through decoder replies. */
public class CardLandscapeSequenceTest {
    @Test public void fourLandscapesFollowEveryThirtySecondsWithAnElevenHundredMillisecondFade() {
        Fixture f = new Fixture();
        f.show();
        assertEquals("", f.sequence.credit());
        f.complete();
        assertEquals("Luca Bravo · CC0 1.0", f.sequence.credit());
        assertEquals(0, f.sequence.reveal(), 0);
        f.at(1_100);
        assertEquals(1, f.sequence.reveal(), 0);
        f.at(29_999);
        assertNull(f.pending);
        f.at(30_000);
        assertEquals(CardLandscape.COAST, f.requested);
        assertEquals("Luca Bravo · CC0 1.0", f.sequence.credit());
        Object lake = f.sequence.current();
        f.complete();
        assertSame(lake, f.sequence.departing());
        assertEquals(0, f.sequence.reveal(), 0);
        f.at(30_384);
        assertEquals("Luca Bravo · CC0 1.0", f.sequence.credit());
        f.at(30_386);
        assertEquals("Marcreation · Unsplash License", f.sequence.credit());
        f.at(30_550);
        assertEquals(.7755613f, f.sequence.reveal(), .00001f);
        f.at(31_099);
        assertSame(lake, f.sequence.departing());
        f.at(31_100);
        assertNull(f.sequence.departing());
        assertFalse(f.live.contains(lake));
        f.at(60_000);
        f.complete();
        f.at(61_100);
        assertEquals("Jeffrey Workman · CC0 1.0", f.sequence.credit());
        f.at(90_000);
        f.complete();
        f.at(91_100);
        assertEquals("Francesco Ungaro · Unsplash License", f.sequence.credit());
        f.at(120_000);
        f.complete();
        f.at(121_100);
        assertEquals("Luca Bravo · CC0 1.0", f.sequence.credit());
        assertEquals(List.of(CardLandscape.LAKE, CardLandscape.COAST, CardLandscape.WATERFALL,
                CardLandscape.AURORA, CardLandscape.LAKE), f.requests);
    }

    @Test public void aSlowDecoderKeepsTheOldPictureAndItsCreditWithoutQueueingMorePhotos() {
        Fixture f = new Fixture();
        f.show();
        f.complete();
        Object lake = f.sequence.current();
        f.at(30_000);
        f.at(300_000);
        assertSame(lake, f.sequence.current());
        assertEquals("Luca Bravo · CC0 1.0", f.sequence.credit());
        assertEquals(2, f.requests.size());
        assertEquals(CardLandscapeSequence.ASLEEP, f.sequence.delay());
        f.complete();
        assertEquals(0, f.sequence.reveal(), 0);
        assertEquals(33, f.sequence.delay());
        f.at(301_100);
        assertEquals(28_900, f.sequence.delay());
    }

    @Test public void hidingDuringADecodeKeepsItsReservationUntilTheLateImageIsReleased() {
        Fixture f = new Fixture();
        f.show();
        f.complete();
        Object lake = f.sequence.current();
        f.at(30_000);
        f.sequence.show(false, 1920, 1080);
        assertSame(lake, f.sequence.current());
        assertEquals(1, f.live.size());
        assertEquals(CardLandscapeSequence.ASLEEP, f.sequence.delay());
        f.show();
        f.at(60_000);
        assertEquals(2, f.requests.size());
        f.complete();
        assertSame(lake, f.sequence.current());
        assertEquals(1, f.live.size());
        assertEquals(3, f.requests.size());
        assertEquals(CardLandscape.COAST, f.requested);
        f.complete();
        assertEquals(2, f.live.size());
    }

    @Test public void aDetachedSceneReleasesTheLateImageWithoutWaitingForAnotherAttachment() {
        Fixture f = new Fixture();
        f.show();
        f.sequence.detach();
        f.complete();
        assertTrue(f.live.isEmpty());
        assertNull(f.pending);
        assertNull(f.sequence.current());
        assertEquals("", f.sequence.credit());
    }

    @Test public void resizingDuringAFadeReleasesTheDepartingPhotoBeforeRequestingOneMore() {
        Fixture f = new Fixture();
        f.show();
        f.complete();
        f.at(30_000);
        f.complete();
        assertEquals(2, f.live.size());
        f.sequence.show(true, 1280, 720);
        assertEquals(1, f.live.size());
        assertEquals(1280, f.width);
        assertEquals(720, f.height);
        assertEquals(CardLandscape.COAST, f.requested);
        f.complete();
        assertEquals(2, f.live.size());
    }

    @Test public void repeatedResizesDoNotQueueDecodesOrKeepAnImageOfAnObsoleteSize() {
        Fixture f = new Fixture();
        f.show();
        f.complete();
        Object lake = f.sequence.current();
        f.sequence.show(true, 1280, 720);
        f.sequence.show(true, 640, 360);
        assertEquals(2, f.requests.size());
        f.complete();
        assertSame(lake, f.sequence.current());
        assertEquals(1, f.live.size());
        assertEquals(640, f.width);
        assertEquals(360, f.height);
        f.complete();
        assertEquals(2, f.live.size());
    }

    @Test public void anUnreadableAssetLeavesThePreviousPhotoAndDoesNotSpinTheWorker() {
        Fixture f = new Fixture();
        f.show();
        f.complete();
        Object lake = f.sequence.current();
        f.at(30_000);
        f.fail();
        assertSame(lake, f.sequence.current());
        assertEquals("Luca Bravo · CC0 1.0", f.sequence.credit());
        assertEquals(30_000, f.sequence.delay());
        f.at(59_999);
        assertNull(f.pending);
        f.at(60_000);
        assertEquals(CardLandscape.COAST, f.requested);
    }

    @Test public void hiddenScenesDoNotDecodeOrRunAFade() {
        Fixture f = new Fixture();
        f.sequence.show(false, 1920, 1080);
        f.at(300_000);
        assertTrue(f.requests.isEmpty());
        f.show();
        f.complete();
        f.at(330_000);
        f.complete();
        f.sequence.show(false, 1920, 1080);
        assertEquals(2, f.live.size());
        f.at(600_000);
        assertEquals(0, f.sequence.reveal(), 0);
        assertEquals(2, f.live.size());
        assertEquals(CardLandscapeSequence.ASLEEP, f.sequence.delay());
    }

    @Test public void aShortageKeepsTheVisiblePictureButReleasesBothHiddenPictures() {
        Fixture f = new Fixture();
        f.show(); f.complete(); f.at(30_000); f.complete();
        Object current = f.sequence.current();
        assertEquals(0, f.sequence.forgetUnseen(image -> 8_294_400));
        assertSame(current, f.sequence.current());
        assertEquals(2, f.live.size());
        f.sequence.show(false, 1920, 1080);
        assertEquals(16_588_800, f.sequence.forgetUnseen(image -> 8_294_400));
        assertTrue(f.live.isEmpty());
        assertNull(f.sequence.current());
        assertNull(f.sequence.departing());
        assertEquals("", f.sequence.credit());
        assertFalse(f.sequence.ready());
        assertEquals(0, f.sequence.forgetUnseen(image -> 8_294_400));
        f.show();
        assertEquals(3, f.requests.size());
        f.complete();
        assertEquals(1, f.live.size());
        assertEquals(0, f.sequence.reveal(), 0);
    }

    @Test public void trimmingHiddenPhotosKeepsTheOutstandingDecodeReservation() {
        Fixture f = new Fixture();
        f.show(); f.complete(); f.at(30_000);
        f.sequence.show(false, 1920, 1080);
        assertEquals(8_294_400, f.sequence.forgetUnseen(image -> 8_294_400));
        assertTrue(f.live.isEmpty());
        f.show();
        assertEquals("the previous worker still owns its place", 2, f.requests.size());
        f.complete();
        assertTrue("the obsolete reply is recycled before another decode", f.live.isEmpty());
        assertEquals(3, f.requests.size());
        f.complete();
        assertEquals(1, f.live.size());
    }

    private static final class Fixture {
        long now;
        int width;
        int height;
        CardLandscape requested;
        Consumer<Object> pending;
        final List<CardLandscape> requests = new ArrayList<>();
        final Set<Object> live = new HashSet<>();
        final CardLandscapeSequence<Object> sequence = new CardLandscapeSequence<>(
                (photo, w, h, completed) -> {
                    assertNull("one decode at a time", pending);
                    assertTrue("one free image place before decoding", live.size() < 2);
                    requested = photo;
                    requests.add(photo);
                    width = w;
                    height = h;
                    pending = completed;
                }, image -> assertTrue("released once", live.remove(image)), () -> now, () -> {});

        void show() { sequence.show(true, 1920, 1080); }
        void at(long time) { now = time; sequence.advance(); }
        void fail() {
            Consumer<Object> reply = pending;
            pending = null;
            reply.accept(null);
        }
        void complete() {
            Consumer<Object> reply = pending;
            pending = null;
            Object image = new Object();
            live.add(image);
            assertTrue("at most two decoded photos", live.size() <= 2);
            reply.accept(image);
        }
    }
}
