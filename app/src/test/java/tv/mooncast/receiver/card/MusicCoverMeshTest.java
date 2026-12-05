package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import org.junit.Test;

public final class MusicCoverMeshTest {
    private static final int SIZE = 384;
    private static final int FACE = 17 * 13;
    private static final int CENTRE = 6 * 17 + 8;

    @Test public void keepsTheSixteenByTwelveLensAndItsOriginalDepthAndTextureScale() {
        MusicCoverMesh mesh = new MusicCoverMesh(SIZE, SIZE);
        assertEquals(554, mesh.vertexCount);
        assertEquals(2640, mesh.indices.length);
        assertEquals(.30f, MusicCoverMesh.bulge(0), 1e-6f);
        assertEquals(.05f, MusicCoverMesh.bulge(1), 1e-6f);
        mesh.project(90);
        assertEquals(SIZE * .8f, mesh.positions[2 * CENTRE], .0001f);
        assertEquals(SIZE * .2f, mesh.positions[2 * (FACE + CENTRE)], .0001f);
        assertEquals(SIZE * .3f, mesh.extent, .0001f);
        mesh.project(180);
        int left = FACE + 6 * 17;
        int right = left + 16;
        assertEquals(SIZE, mesh.positions[2 * left], .0001f);
        assertEquals(0, mesh.positions[2 * right], .0001f);
        assertEquals(-SIZE * .09f, mesh.textures[2 * left], .0001f);
        assertEquals(SIZE * 1.09f, mesh.textures[2 * right], .0001f);
    }

    @Test public void theRestFrameIsTheCompleteFlatFaceWithNoSheen() {
        MusicCoverMesh mesh = new MusicCoverMesh(SIZE, SIZE);
        mesh.project(0);
        assertEquals(16 * 12 * 6, mesh.indexCount);
        assertEquals(0, mesh.glintPeak);
        for (int row = 0; row <= 12; row++) {
            for (int column = 0; column <= 16; column++) {
                int index = row * 17 + column;
                assertEquals(column * SIZE / 16f, mesh.positions[2 * index], Math.ulp((float) SIZE));
                assertEquals(row * SIZE / 12f, mesh.positions[2 * index + 1], Math.ulp((float) SIZE));
                assertEquals(mesh.positions[2 * index], mesh.textures[2 * index], 0);
                assertEquals(mesh.positions[2 * index + 1], mesh.textures[2 * index + 1], 0);
            }
        }
        assertEquals(SIZE * SIZE, filledPixels(mesh));
        mesh.project(360);
        assertEquals(0, mesh.glintPeak);
        assertEquals(SIZE * SIZE, filledPixels(mesh));
    }

    @Test public void visibleTrianglesFillOneContinuousLensWithoutPaintingItsHiddenFace() {
        MusicCoverMesh mesh = new MusicCoverMesh(SIZE, SIZE);
        for (float angle : new float[] {0, .1f, 15, 30, 60, 90, 120, 180, 270, 330, 359.9f}) {
            mesh.project(angle);
            assertTrue("visible at " + angle, mesh.indexCount > 0);
            assertEquals(0, mesh.indexCount % 6);
            AwtMusicPen.Picture rendered = render(mesh);
            int filled = 0;
            for (int y = 0; y < SIZE; y++) {
                int first = SIZE, last = -1;
                for (int x = 0; x < SIZE; x++) {
                    if ((rendered.pixels()[y * SIZE + x] >>> 24) != 0) {
                        first = Math.min(first, x);
                        last = x;
                        filled++;
                    }
                }
                for (int x = first; x <= last; x++)
                    assertNotEquals("no hole at " + angle, 0, rendered.pixels()[y * SIZE + x] >>> 24);
            }
            assertEquals("no overlapping hidden triangles at " + angle,
                    triangleArea(mesh), filled, SIZE * 3f);
        }
    }

    @Test public void fitsWideAndTallBoxesAndReusesEveryOutputBufferThroughAWholeTurn() {
        for (float[] box : new float[][] {{384, 384}, {640, 360}, {240, 480}, {768, 768}}) {
            MusicCoverMesh mesh = new MusicCoverMesh(box[0], box[1]);
            float[] positions = mesh.positions, textures = mesh.textures;
            int[] glints = mesh.glints;
            short[] indices = mesh.indices;
            for (int degree = 0; degree <= 360; degree++) {
                mesh.project(degree);
                assertSame(positions, mesh.positions);
                assertSame(textures, mesh.textures);
                assertSame(glints, mesh.glints);
                assertSame(indices, mesh.indices);
                assertTrue(mesh.glintPeak <= 114);
                for (int i = 0; i < mesh.vertexCount; i++) {
                    assertTrue(Float.isFinite(positions[2 * i]));
                    assertTrue(Float.isFinite(textures[2 * i]));
                    assertTrue(positions[2 * i] >= -.001f && positions[2 * i] <= box[0] + .001f);
                    assertTrue(positions[2 * i + 1] >= -.001f
                            && positions[2 * i + 1] <= box[1] + .001f);
                    assertEquals(0xFFFFFF, glints[i] & 0xFFFFFF);
                }
            }
        }
    }

    @Test public void theSheenMovesAcrossTheLensAndTheRimRetainsItsTexturePixel() {
        MusicCoverMesh mesh = new MusicCoverMesh(SIZE, SIZE);
        mesh.project(30);
        int[] before = mesh.glints.clone();
        assertTrue(mesh.glintPeak > 0);
        mesh.project(60);
        boolean moved = false;
        for (int i = 0; i < before.length; i++) moved |= before[i] != mesh.glints[i];
        assertTrue(moved);
        for (int i = 2 * FACE; i < mesh.vertexCount; i += 2) {
            float dx = mesh.textures[2 * i] - mesh.textures[2 * (i + 1)];
            float dy = mesh.textures[2 * i + 1] - mesh.textures[2 * (i + 1) + 1];
            assertEquals(1, Math.hypot(dx, dy), .0001);
        }
    }

    private static int filledPixels(MusicCoverMesh mesh) {
        AwtMusicPen.Picture image = render(mesh);
        int count = 0;
        for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++)
            if ((image.pixels()[y * SIZE + x] >>> 24) != 0) count++;
        return count;
    }

    private static AwtMusicPen.Picture render(MusicCoverMesh mesh) {
        int[] pixels = new int[SIZE * SIZE];
        java.util.Arrays.fill(pixels, 0xffffffff);
        return MusicCoverRaster.draw(mesh, new AwtMusicPen.Picture(SIZE, SIZE, pixels), false);
    }

    private static double triangleArea(MusicCoverMesh mesh) {
        double area = 0;
        for (int i = 0; i < mesh.indexCount; i += 3) {
            int a = 2 * mesh.indices[i], b = 2 * mesh.indices[i + 1], c = 2 * mesh.indices[i + 2];
            area += Math.abs((mesh.positions[b] - mesh.positions[a])
                    * (mesh.positions[c + 1] - mesh.positions[a + 1])
                    - (mesh.positions[b + 1] - mesh.positions[a + 1])
                    * (mesh.positions[c] - mesh.positions[a])) / 2;
        }
        return area;
    }
}
