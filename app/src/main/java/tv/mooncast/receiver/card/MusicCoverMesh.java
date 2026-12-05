package tv.mooncast.receiver.card;

/**
 * An orthographic capsule lens: both faces bulge from a thin elliptical rim, and the
 * cover projects through them so its back is mirrored. The first and last thirty degrees
 * morph between the flat cover and the lens. Projection reuses every allocated buffer.
 */
public final class MusicCoverMesh {
    public static final int COLUMNS = 16;
    public static final int ROWS = 12;
    public static final float RIM_DEPTH = .05f;
    public static final float BULGE_DEPTH = .25f;
    public static final float TEXTURE_ZOOM = 1.18f;
    private static final int FRONT = 0;
    private static final int BACK = 1;
    private static final int RIM = 2;
    private static final float RISE = .95f;
    private static final float HALF_PI = (float) (Math.PI / 2);
    private static final float VISIBLE = 1e-3f;
    private static final float SHEEN = .45f;
    private static final int[] TRIANGLES = {0, 1, 2, 0, 2, 3};
    private static final int[][] FAR_TO_NEAR = {{BACK, RIM, FRONT}, {FRONT, RIM, BACK}};

    public final float width;
    public final float height;
    private final float halfWidth;
    private final float halfHeight;
    private final int faceVertices = (COLUMNS + 1) * (ROWS + 1);
    private final int ring = 2 * (COLUMNS + ROWS);
    public final int vertexCount = 2 * faceVertices + 2 * ring;
    private final int quadCount = 2 * COLUMNS * ROWS + ring;
    private final float[] flatX = new float[vertexCount];
    private final float[] flatY = new float[vertexCount];
    private final float[] lensX = new float[vertexCount];
    private final float[] lensY = new float[vertexCount];
    private final float[] lensZ = new float[vertexCount];
    private final float[] nx = new float[vertexCount];
    private final float[] ny = new float[vertexCount];
    private final float[] nz = new float[vertexCount];
    /** One texture pixel separates the two copies of a rim vertex. */
    private final float[] rimShift = new float[2 * vertexCount];
    private final float[] turnedX = new float[vertexCount];
    public final float[] textures = new float[2 * vertexCount];
    public final float[] positions = new float[2 * vertexCount];
    public final int[] glints = new int[vertexCount];
    private final int[] quads = new int[4 * quadCount];
    private final float[] winding = new float[quadCount];
    private final int[] quadPart = new int[quadCount];
    public final short[] indices = new short[6 * quadCount];
    public int indexCount;
    public int glintPeak;
    /** Unfitted horizontal extent of the latest projection; drawing fits it inside the box. */
    public float extent;

    public MusicCoverMesh(float width, float height) {
        this.width = width;
        this.height = height;
        halfWidth = width / 2f;
        halfHeight = height / 2f;
        build();
    }

    private void build() {
        for (int part = 0; part <= 1; part++) {
            for (int row = 0; row <= ROWS; row++) {
                for (int column = 0; column <= COLUMNS; column++) {
                    lens(part * faceVertices + row * (COLUMNS + 1) + column,
                            column * 2f / COLUMNS - 1f, row * 2f / ROWS - 1f,
                            part == FRONT ? 1f : -1f);
                }
            }
        }
        int[] outline = new int[ring];
        int step = 0;
        for (int column = 0; column < COLUMNS; column++) outline[step++] = column;
        for (int row = 0; row < ROWS; row++) outline[step++] = row * (COLUMNS + 1) + COLUMNS;
        for (int column = COLUMNS; column >= 1; column--)
            outline[step++] = ROWS * (COLUMNS + 1) + column;
        for (int row = ROWS; row >= 1; row--) outline[step++] = row * (COLUMNS + 1);
        int rim = 2 * faceVertices;
        for (int j = 0; j < ring; j++) {
            for (int part = 0; part <= 1; part++) {
                int source = part * faceVertices + outline[j];
                int index = rim + 2 * j + part;
                flatX[index] = flatX[source];
                flatY[index] = flatY[source];
                lensX[index] = lensX[source];
                lensY[index] = lensY[source];
                lensZ[index] = lensZ[source];
                float ax = lensX[source] / (halfWidth * halfWidth);
                float ay = lensY[source] / (halfHeight * halfHeight);
                float length = Math.max(1e-6f, sqrt(ax * ax + ay * ay));
                nx[index] = ax / length;
                ny[index] = ay / length;
                if (part == BACK) {
                    rimShift[2 * index] = -nx[index];
                    rimShift[2 * index + 1] = -ny[index];
                }
            }
        }
        int quad = 0;
        for (int part = 0; part <= 1; part++) {
            for (int row = 0; row < ROWS; row++) {
                for (int column = 0; column < COLUMNS; column++) {
                    int corner = part * faceVertices + row * (COLUMNS + 1) + column;
                    quad = quad(quad, part, corner, corner + 1,
                            corner + COLUMNS + 2, corner + COLUMNS + 1);
                }
            }
        }
        for (int j = 0; j < ring; j++) {
            int next = (j + 1) % ring;
            quad = quad(quad, RIM, rim + 2 * j, rim + 2 * next,
                    rim + 2 * next + 1, rim + 2 * j + 1);
        }
    }

    private void lens(int index, float u, float v, float side) {
        flatX[index] = u * halfWidth;
        flatY[index] = v * halfHeight;
        float du = u * sqrt(1f - v * v / 2f);
        float dv = v * sqrt(1f - u * u / 2f);
        float radius = Math.min(1f, sqrt(du * du + dv * dv));
        lensX[index] = du * halfWidth;
        lensY[index] = dv * halfHeight;
        lensZ[index] = side * height * bulge(radius);
        float slope = radius > 1e-4f ? -height * bulgeSlope(radius) / radius : 0f;
        float ax = slope * du / halfWidth;
        float ay = slope * dv / halfHeight;
        float length = sqrt(ax * ax + ay * ay + 1f);
        nx[index] = ax / length;
        ny[index] = ay / length;
        nz[index] = side / length;
    }

    private int quad(int quad, int part, int a, int b, int c, int d) {
        quads[4 * quad] = a;
        quads[4 * quad + 1] = b;
        quads[4 * quad + 2] = c;
        quads[4 * quad + 3] = d;
        float ex = lensX[c] - lensX[a], ey = lensY[c] - lensY[a], ez = lensZ[c] - lensZ[a];
        float fx = lensX[d] - lensX[b], fy = lensY[d] - lensY[b], fz = lensZ[d] - lensZ[b];
        float cx = ey * fz - ez * fy, cy = ez * fx - ex * fz, cz = ex * fy - ey * fx;
        float outward = cx * (nx[a] + nx[c]) + cy * (ny[a] + ny[c]) + cz * (nz[a] + nz[c]);
        winding[quad] = outward >= 0f ? 1f : -1f;
        quadPart[quad] = part;
        return quad + 1;
    }

    /** Updates positions, texture coordinates, additive sheen and visible triangles in place. */
    public void project(float degrees) {
        float radians = degrees * ((float) Math.PI / 180f);
        float c = (float) Math.cos(radians), s = (float) Math.sin(radians);
        float effect = MusicCoverTurnCurve.effect(degrees);
        float zoom = 1f + (TEXTURE_ZOOM - 1f) * effect;
        float widest = 0f;
        for (int i = 0; i < vertexCount; i++) {
            float x = flatX[i] + (lensX[i] - flatX[i]) * effect;
            float y = flatY[i] + (lensY[i] - flatY[i]) * effect;
            float turned = x * c + lensZ[i] * effect * s;
            turnedX[i] = turned;
            widest = Math.max(widest, Math.abs(turned));
            positions[2 * i + 1] = y;
            textures[2 * i] = halfWidth + x * zoom + rimShift[2 * i];
            textures[2 * i + 1] = halfHeight + y * zoom + rimShift[2 * i + 1];
        }
        extent = widest;
        float fit = widest > halfWidth ? halfWidth / widest : 1f;
        int peak = 0;
        for (int i = 0; i < vertexCount; i++) {
            positions[2 * i] = halfWidth + turnedX[i] * fit;
            positions[2 * i + 1] = halfHeight + positions[2 * i + 1] * fit;
            int alpha = (int) (255f * effect * sheen(nx[i] * c + nz[i] * s,
                    ny[i], -nx[i] * s + nz[i] * c));
            peak = Math.max(peak, alpha);
            glints[i] = (alpha << 24) | 0xFFFFFF;
        }
        glintPeak = peak;
        indexCount = 0;
        for (int part : FAR_TO_NEAR[c >= 0f ? 0 : 1]) {
            for (int quad = 0; quad < quadCount; quad++) {
                if (quadPart[quad] != part) continue;
                int base = 4 * quad;
                int a = 2 * quads[base], b = 2 * quads[base + 1];
                int cc = 2 * quads[base + 2], d = 2 * quads[base + 3];
                float area = (positions[cc] - positions[a]) * (positions[d + 1] - positions[b + 1])
                        - (positions[cc + 1] - positions[a + 1]) * (positions[d] - positions[b]);
                if (winding[quad] * area <= VISIBLE) continue;
                for (int corner : TRIANGLES) indices[indexCount++] = (short) quads[base + corner];
            }
        }
    }

    private static float sheen(float x, float y, float z) {
        if (z <= 0f) return 0f;
        float across = .8f * x - .6f * y;
        return Math.max(0f, Math.min(1f, SHEEN * (streak((across - .42f) / .2f)
                + .6f * streak((across + .3f) / .12f))));
    }

    private static float streak(float offset) {
        float reach = 1f - offset * offset;
        return reach > 0f ? reach * reach : 0f;
    }

    static float bulge(float radius) {
        return RIM_DEPTH + BULGE_DEPTH
                * (float) Math.sin(HALF_PI * Math.min(1f, (1f - radius) / RISE));
    }

    private static float bulgeSlope(float radius) {
        return 1f - radius >= RISE ? 0f : -BULGE_DEPTH * HALF_PI / RISE
                * (float) Math.cos(HALF_PI * (1f - radius) / RISE);
    }

    private static float sqrt(float value) { return (float) Math.sqrt(value); }
}
