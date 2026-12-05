package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import org.junit.Test;

/** Actual queue policy with manually scheduled worker and UI executors; no Android clock. */
public final class ArtworkBackgroundWorkTest {
    @Test public void progressRefreshesShareOnePreparationAndOneUiDelivery() {
        Fixture f = new Fixture();
        for (int i = 0; i < 12; i++) f.request("one");
        assertEquals(1, f.worker.size());
        assertTrue(f.prepared.isEmpty());
        assertTrue(f.shown.isEmpty());
        f.worker.next();
        assertEquals(Arrays.asList("one"), f.prepared);
        assertTrue("Preparation cannot draw on its worker", f.shown.isEmpty());
        assertEquals(1, f.ui.size());
        f.ui.next();
        assertEquals(Arrays.asList("blur:one"), f.shown);
        f.request("one");
        assertEquals(0, f.worker.size());
    }

    @Test public void newerArtworkReplacesThePendingCoverWhileOneIsBeingPrepared() {
        Fixture f = new Fixture();
        f.whilePreparing = cover -> {
            if (cover.equals("one")) {
                f.request("two");
                f.request("three");
            }
        };
        f.request("one");
        f.worker.next();
        assertEquals("The middle cover was never decoded", Arrays.asList("one", "three"),
                f.prepared);
        assertEquals("One draining worker, not one queued task per cover", 0, f.worker.size());
        assertEquals("The superseded preparation is never queued", 1, f.ui.size());
        f.ui.next();
        assertEquals(Arrays.asList("blur:three"), f.shown);
    }

    @Test public void anOldUiCallbackCannotOverwriteTheNewCoverEvenWhenDeliveredLast() {
        Fixture f = new Fixture();
        f.request("one");
        f.worker.next();
        Runnable late = f.ui.take();
        f.request("two");
        f.worker.next();
        assertEquals("The queued publication is reused", 0, f.ui.size());
        late.run();
        assertEquals(Arrays.asList("blur:two"), f.shown);
    }

    @Test public void manyPreparedCoversRetainOnlyOnePublicationForTheLatestResult() {
        Fixture f = new Fixture();
        for (int i = 0; i < 20; i++) {
            f.request("cover-" + i);
            f.worker.next();
            assertEquals("A blocked UI never accumulates image-owning tasks", 1, f.ui.size());
        }
        assertEquals(20, f.prepared.size());
        assertTrue(f.shown.isEmpty());
        f.ui.next();
        assertEquals(Arrays.asList("blur:cover-19"), f.shown);
        assertEquals(0, f.ui.size());
    }

    @Test public void aNewRequestInvalidatesAResultBeforeItsReplacementIsPrepared() {
        Fixture f = new Fixture();
        f.request("one");
        f.worker.next();
        f.request("two");
        f.ui.next();
        assertTrue("The previous result cannot appear while its replacement is awaited",
                f.shown.isEmpty());
        f.worker.next();
        f.ui.next();
        assertEquals(Arrays.asList("blur:two"), f.shown);
    }

    @Test public void closeReleasesTheUndeliveredImageWithoutWaitingForTheUi() throws Exception {
        Fixture f = new Fixture();
        f.request("one");
        f.worker.next();
        Field image = ArtworkBackgroundWork.class.getDeclaredField("ready");
        image.setAccessible(true);
        assertNotNull(image.get(f.work));
        f.work.close();
        assertNull("The queued task must not retain the closed presentation's pixels",
                image.get(f.work));
        f.ui.next();
        assertTrue(f.shown.isEmpty());
    }

    @Test public void aFailedPreparationStillPublishesItsNullResult() {
        Fixture f = new Fixture();
        f.result = cover -> null;
        f.request("one");
        f.worker.next();
        f.ui.next();
        assertEquals(Arrays.asList((String) null), f.shown);
    }

    @Test public void closeDropsPreparedAndPendingArtworkBeforeEitherCanReachTheView() {
        Fixture f = new Fixture();
        f.whilePreparing = cover -> { f.request("two"); f.work.close(); };
        f.request("one");
        f.worker.next();
        assertEquals(Arrays.asList("one"), f.prepared);
        assertEquals("A preparation invalidated by close never reaches the UI queue",
                0, f.ui.size());
        assertTrue(f.shown.isEmpty());
        assertEquals(0, f.worker.size());
    }

    @Test public void aClosedViewCanFollowTheSameArtworkAgainWithoutAcceptingItsOldCallback() {
        Fixture f = new Fixture();
        f.request("one");
        f.worker.next();
        f.work.close();
        f.result = cover -> "fresh:" + cover;
        f.request("one");
        f.worker.next();
        assertEquals(1, f.ui.size());
        f.ui.next();
        assertEquals(Arrays.asList("fresh:one"), f.shown);
    }

    @Test public void closeBeforeTheWorkerStartsReleasesItsUnpreparedCover() {
        Fixture f = new Fixture();
        f.request("one");
        f.work.close();
        f.worker.next();
        assertTrue(f.prepared.isEmpty());
        assertEquals(0, f.ui.size());
        f.request("two");
        f.worker.next();
        f.ui.next();
        assertEquals(Arrays.asList("blur:two"), f.shown);
    }

    @Test public void theFirstMissingCoverIsDeliveredOnceWithoutSchedulingAWorker() {
        Fixture f = new Fixture();
        f.request(null);
        f.request(null);
        assertEquals(Arrays.asList((String) null), f.shown);
        assertEquals(0, f.worker.size());
        assertEquals(0, f.ui.size());
    }

    @Test public void removingArtworkClearsImmediatelyAndInvalidatesItsPendingResult() {
        Fixture f = new Fixture();
        f.request("one");
        f.worker.next();
        f.request(null);
        assertEquals(Arrays.asList((String) null), f.shown);
        f.ui.next();
        assertEquals(Arrays.asList((String) null), f.shown);
        f.request(null);
        assertEquals(1, f.shown.size());
        assertEquals(0, f.worker.size());
    }

    @Test public void aChangedImageRevisionRequestsANewPreparationDespiteTheSameObject() {
        Fixture f = new Fixture();
        f.request("one");
        f.worker.next();
        f.result = cover -> "revised:" + cover;
        f.work.request("one", 2, f.shown::add);
        f.worker.next();
        assertEquals(1, f.ui.size());
        f.ui.next();
        assertEquals(Arrays.asList("one", "one"), f.prepared);
        assertEquals(Arrays.asList("revised:one"), f.shown);
    }

    @Test public void aChangedWordLayoutReplacesThePendingBlurEvenForTheSameCover() {
        ManualExecutor worker = new ManualExecutor(), ui = new ManualExecutor();
        List<Float> positions = new ArrayList<>();
        List<String> shown = new ArrayList<>();
        ArtworkBackgroundWork<String> work = new ArtworkBackgroundWork<>(worker, ui,
                (cover, top) -> { positions.add(top); return cover + top; });
        work.request("one", 1, .52f, shown::add);
        worker.next();
        work.request("one", 1, .43f, shown::add);
        ui.next();
        assertTrue("The old exposure must not be published", shown.isEmpty());
        worker.next();
        ui.next();
        assertEquals(Arrays.asList(.52f, .43f), positions);
        assertEquals(Arrays.asList("one0.43"), shown);
        work.request("one", 1, .43f, shown::add);
        assertEquals(0, worker.size());
    }

    @Test public void androidUsesTheWorkerAndTheMainLooperAndTheScreenRejectsOldCovers()
            throws Exception {
        String wrapper = source("ArtworkBackground");
        assertTrue(wrapper.contains("Executors.newSingleThreadExecutor"));
        assertTrue(wrapper.contains("new Handler(Looper.getMainLooper())"));
        assertTrue(wrapper.contains(
                "new ArtworkBackgroundWork<>(WORKER, task -> main.post(task),"));
        assertTrue(wrapper.contains("ArtworkBlurBitmap.prepare(source, top)"));
        assertTrue(wrapper.contains("work.request(cover, version, titleTop, completed);"));
        assertTrue(wrapper.contains("work.close();"));
        String screen = source("MusicScreenView");
        assertTrue(screen.contains("requestedCover != cover || requestedTitleTop != titleTop"));
        assertTrue(screen.contains("artwork.close();"));
        assertTrue(screen.contains("transition.clear();"));
        assertTrue(screen.contains("ValueAnimator.areAnimatorsEnabled()"));
        assertTrue(screen.contains("scene.prepareLandscape(this.landscapeReady)"));
        assertTrue(screen.contains("scene.artworkBackground(backdrop, landscape * transition.alpha()"));
        String scene = source("CardScene");
        String shown = CardSource.body("CardScene", "private void showLandscapes(");
        assertTrue(shown.contains("sceneVisible && !coveredByOpaqueCard"
                + " && (landscapeAlpha > 0 || landscapeRequested)"));
        assertTrue(scene.contains("float shownCredit = creditAlpha * landscapeCreditReveal();"));
        assertTrue(scene.contains("if (shownCredit > 0)"));
        assertTrue(scene.contains("Math.round(shownCredit * 255)"));
    }

    private static String source(String name) throws Exception {
        return new String(Files.readAllBytes(Paths.get(
                "src/main/java/tv/mooncast/receiver/card/" + name + ".java")),
                StandardCharsets.UTF_8);
    }

    private static final class Fixture {
        final ManualExecutor worker = new ManualExecutor();
        final ManualExecutor ui = new ManualExecutor();
        final List<String> prepared = new ArrayList<>();
        final List<String> shown = new ArrayList<>();
        Consumer<String> whilePreparing = ignored -> { };
        UnaryOperator<String> result = cover -> "blur:" + cover;
        final ArtworkBackgroundWork<String> work = new ArtworkBackgroundWork<>(worker, ui,
                cover -> {
                    prepared.add(cover);
                    whilePreparing.accept(cover);
                    return result.apply(cover);
                });

        void request(String cover) { work.request(cover, 1, shown::add); }
    }

    private static final class ManualExecutor implements Executor {
        private final ArrayDeque<Runnable> tasks = new ArrayDeque<>();
        @Override public void execute(Runnable command) { tasks.addLast(command); }
        int size() { return tasks.size(); }
        Runnable take() { return tasks.removeFirst(); }
        void next() { take().run(); }
    }
}
