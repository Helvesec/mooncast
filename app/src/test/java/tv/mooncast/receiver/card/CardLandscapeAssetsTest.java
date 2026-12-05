package tv.mooncast.receiver.card;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Set;
import org.junit.Test;

/** The four distributed photographs, the rights attached to each and their Android drawing. */
public class CardLandscapeAssetsTest {
    @Test public void everyPhotographHasItsExactFileAndItsCreditInThePackage() throws Exception {
        String[] hashes = {
                "1d71a8b686c86abb2216fbbcd816b3179b0b975a81859b6c31cf8f90791dbdc4",
                "94c177014116372e675bb0887fe06ac57379dd3cbff79bdb8af9eb5649706c95",
                "6fb0de2498cb3b0c014f409dac31c1ac8ee9ef007196886539299a16fa6cb72f",
                "055c24a5bd7c6c56aba3a98edbefef779377ae8106760b101356bc6f67076571"};
        assertEquals(Set.of("lake.webp", "coast.webp", "waterfall.webp", "aurora.webp"),
                Set.of(new File("src/main/assets/landscapes").list()));
        for (CardLandscape photo : CardLandscape.values()) {
            byte[] bytes = Files.readAllBytes(new File("src/main/assets", photo.asset).toPath());
            StringBuilder sha = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) {
                sha.append(String.format("%02x", b & 0xff));
            }
            assertEquals(photo.asset, hashes[photo.ordinal()], sha.toString());
            ByteBuffer webp = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            assertEquals("RIFF", new String(bytes, 0, 4, StandardCharsets.US_ASCII));
            assertEquals("WEBP", new String(bytes, 8, 4, StandardCharsets.US_ASCII));
            assertEquals("VP8X", new String(bytes, 12, 4, StandardCharsets.US_ASCII));
            assertEquals(2560, 1 + (webp.getInt(24) & 0xFFFFFF));
            assertEquals(1440, 1 + (webp.getInt(27) & 0xFFFFFF));
            String credit = new String(Files.readAllBytes(new File("src/main/assets/licenses",
                    photo == CardLandscape.LAKE ? "LakeLandscape-CREDIT.txt"
                            : photo == CardLandscape.WATERFALL ? "WaterfallLandscape-CREDIT.txt"
                            : "OtherLandscapes-CREDITS.txt").toPath()), StandardCharsets.UTF_8);
            assertTrue(credit.contains(photo.asset));
            assertTrue(credit.contains(photo.credit.split(" · ")[0]));
            assertTrue(credit.contains(sha));
        }
    }

    @Test public void creditsArePhotographerAndApplicableLicenceOnly() {
        assertEquals("Luca Bravo · CC0 1.0", CardLandscape.LAKE.credit);
        assertEquals("Marcreation · Unsplash License", CardLandscape.COAST.credit);
        assertEquals("Jeffrey Workman · CC0 1.0", CardLandscape.WATERFALL.credit);
        assertEquals("Francesco Ungaro · Unsplash License", CardLandscape.AURORA.credit);
    }

    @Test public void decodedPixelsNeverExceedTheScreenEvenWhenItsShapeDiffers() {
        for (int[] screen : new int[][] {{1920, 1080}, {1280, 720}, {3840, 2160}, {1080, 2400},
                {2560, 1080}, {960, 1200}, {800, 600}}) {
            int[] decoded = CardSceneGeometry.decodedSize(2560, 1440, screen[0], screen[1]);
            int[] crop = CardSceneGeometry.decodedCrop(decoded[0], decoded[1], screen[0], screen[1]);
            int width = crop[2] - crop[0];
            int height = crop[3] - crop[1];
            assertTrue(width > 0 && width <= screen[0]);
            assertTrue(height > 0 && height <= screen[1]);
            assertEquals(decoded[0] - crop[2], crop[0], 1);
            assertEquals(decoded[1] - crop[3], crop[1], 1);
            assertEquals(screen[0] / (double) screen[1], width / (double) height, .002);
        }
        assertArrayEquals(new int[] {0, 0, 1920, 1080},
                CardSceneGeometry.decodedCrop(1920, 1080, 1920, 1080));
    }

    @Test public void theDecoderUsesTheBoundedCropAndCompletesEvenAfterDetachment() throws Exception {
        String decode = CardSource.body("CardLandscapeDecoder", "private static Bitmap decode(");
        assertTrue(decode.contains("ImageDecoder.createSource(assets, photo.asset)"));
        assertTrue(decode.contains("CardSceneGeometry.decodedSize("));
        assertTrue(decode.contains("decoder.setTargetSize(size[0], size[1]);"));
        assertTrue(decode.contains("CardSceneGeometry.cropIfNeeded("));
        assertTrue(decode.contains("if (crop != null) decoder.setCrop("
                + "new Rect(crop[0], crop[1], crop[2], crop[3]));"));
        String load = CardSource.body("CardLandscapeDecoder", "static void load(");
        assertTrue(load.contains("CardLandscapeWork.load(WORKER, MAIN::post,"));
        assertTrue(load.contains("() -> decode(assets, photo, width, height), completed,"));
    }

    @Test public void theSceneSharesPhotographsAndReleasesItsPlaceWhenDetached() throws Exception {
        String visible = CardSource.body("CardScene", "public void onVisibilityAggregated(");
        assertTrue(visible.contains("sceneVisible = visible;"));
        assertTrue(visible.contains("showLandscapes();"));
        String shown = CardSource.body("CardScene", "private void showLandscapes()");
        assertTrue(shown.contains("if (!isAttachedToWindow()) return;"));
        assertTrue(shown.contains("sceneVisible && !coveredByOpaqueCard"
                + " && (landscapeAlpha > 0 || landscapeRequested)"));
        String gone = CardSource.body("CardScene", "protected void onDetachedFromWindow()");
        assertTrue(gone.contains("sceneVisible = false;"));
        assertTrue(gone.contains("landscapes.detach(this);"));
        String construct = CardSource.body("CardScene", "public CardScene(Context context, AttributeSet attributes)");
        assertTrue(construct.contains("landscapes = CardSceneLandscapes.shared(resources.getAssets());"));
        assertTrue(construct.contains("photographs = landscapes.sequence;"));
        String shared = CardSource.body("CardSceneLandscapes", "static CardLandscapeScenes<Bitmap> shared(");
        assertTrue(shared.contains("if (shared == null)"));
        assertTrue(shared.contains("return shared;"));
        assertTrue("every released sequence image must recycle its Android bitmap",
                shared.contains("Bitmap::recycle, SystemClock::uptimeMillis"));
    }

    @Test public void receiverMemoryReliefReachesTheSharedHiddenPhotographs() throws Exception {
        String relief = new String(java.nio.file.Files.readAllBytes(java.nio.file.Path.of(
                "src/main/java/tv/mooncast/receiver/MemoryRelief.java")),
                java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(relief.contains("with(\"unseen landscape photos\", "
                + "CardSceneLandscapes::forgetUnseen)"));
        String forget = CardSource.body("CardSceneLandscapes", "public static long forgetUnseen(");
        assertTrue(forget.contains("shared == null ? 0"));
        assertTrue(forget.contains("shared.sequence.forgetUnseen(Bitmap::getAllocationByteCount)"));
    }

    @Test public void theDissolveKeepsTheDepartingImageOpaqueAndTheCreditAtBottomRight() throws Exception {
        String draw = CardSource.body("CardScene", "protected void onDraw(");
        String layer = CardSource.body("CardScene", "private void drawLandscapeLayer(");
        assertTrue(draw.contains("drawLandscapeLayer(canvas, width, height)"));
        assertTrue(layer.contains("drawLandscape(canvas, photographs.departing(), 1);"));
        assertTrue(layer.contains("drawLandscape(canvas, photographs.current(), landscapeReveal());"));
        String reveal = CardSource.body("CardScene", "private float landscapeReveal(");
        assertTrue(reveal.contains("photographs.current() == musicPreparedPhoto"));
        assertTrue(reveal.contains("photographs.departing() == null ? 1 : photographs.reveal()"));
        String photo = CardSource.body("CardScene", "private void drawLandscape(");
        assertTrue(photo.contains("landscape.setAlpha(Math.round(alpha * 255));"));
        String credit = CardSource.body("CardScene", "private void drawCredit(");
        assertTrue(credit.contains("String credit = photographs.credit();"));
        assertTrue(credit.contains("if (credit.isEmpty()) return;"));
        assertTrue(credit.contains("creditPlacement(credit, width, height)"));
        String placement = CardSource.body("CardScene",
                "private CardLandscapeCredit.Placement creditPlacement(");
        assertTrue(placement.contains("CardLandscapeCredit.place(width, height,"));
        assertTrue(placement.contains("attribution.measureText(text)"));
        assertTrue(placement.contains("creditMetrics.ascent, creditMetrics.descent,"));
        assertTrue(placement.contains("creditMargin, creditInset);"));
        assertTrue(credit.contains("drawn.set(placement.left(), placement.top(), "
                + "placement.right(), placement.bottom());"));
        assertTrue(credit.contains("canvas.translate(placement.textLeft(), placement.baseline());"));
        assertTrue(credit.contains("canvas.scale(placement.scale(), placement.scale());"));
        assertTrue(credit.contains("canvas.drawText(credit, 0, 0, attribution);"));
        assertTrue("opaque photographs need no temporary composition layer",
                layer.contains("landscapeAlpha < 1 ? canvas.saveLayerAlpha"));
        assertTrue("opaque credits need no temporary composition layer",
                draw.contains("shownCredit < 1 ? canvas.saveLayerAlpha"));
        assertFalse("no second decoded scene bitmap", layer.contains("createBitmap"));
    }
}
