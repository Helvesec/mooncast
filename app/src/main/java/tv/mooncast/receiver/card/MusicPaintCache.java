package tv.mooncast.receiver.card;

/** A bounded set of size-dependent shaders; a frame's opacity is applied by the paint. */
final class MusicPaintCache<T> {
    interface Factory<T> {
        T create(boolean radial, float x0, float y0, float x1, float y1, int first, int last);
    }
    // A full-width 4K glass needs ceil(50 * 3840 / 810) inner strokes plus its other layers.
    private static final int CAPACITY = 256;
    private final Object[] values = new Object[CAPACITY];
    private final float[][] geometry = new float[CAPACITY][4];
    private final int[][] colours = new int[CAPACITY][2];
    private final boolean[] radial = new boolean[CAPACITY];
    private final Factory<T> factory;
    private int count;
    private int next;

    MusicPaintCache(Factory<T> factory) { this.factory = factory; }

    @SuppressWarnings("unchecked")
    T get(boolean circle, float x0, float y0, float x1, float y1, int first, int last) {
        for (int i = 0; i < count; i++) {
            float[] box = geometry[i];
            if (radial[i] == circle && box[0] == x0 && box[1] == y0 && box[2] == x1
                    && box[3] == y1 && colours[i][0] == first && colours[i][1] == last) {
                return (T) values[i];
            }
        }
        int at = next;
        next = (next + 1) % CAPACITY;
        count = Math.min(CAPACITY, count + 1);
        radial[at] = circle;
        float[] box = geometry[at];
        box[0] = x0; box[1] = y0; box[2] = x1; box[3] = y1;
        colours[at][0] = first; colours[at][1] = last;
        T value = factory.create(circle, x0, y0, x1, y1, first, last);
        values[at] = value;
        return value;
    }
}
