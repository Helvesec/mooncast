package tv.mooncast.receiver.card;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;
import tv.mooncast.receiver.music.MusicFace;

/**
 * Only a change of rows asks the window to measure and ease its size, never a clock tick.
 * The state takes part as the row it lays ({@link #ONE_LINE}, or its words when they take
 * more lines than the row keeps): new words in the same lines change no row. The bubble keeps
 * for its state the lines of the widest words it can say ({@link #keepState}), so holding the
 * remote or giving it back changes the words of its state, not its rows, even with large
 * text, and its content does not fade out and in for it.
 */
final class MusicCardRows {
    /** The state row the bubble keeps, whatever its words say, or the line kept for none. */
    static final String ONE_LINE = "";

    private final Consumer<Runnable> resize;
    private boolean seen;
    private boolean waiting;
    private Runnable latest;
    private boolean artist;
    private boolean album;
    private boolean times;
    private String state;
    /** The lines kept for the state of a bubble, the column they lie in and its measure. */
    private int stateLines = 1;
    private float column;
    private ToDoubleFunction<String> measure;

    MusicCardRows(Consumer<Runnable> resize) { this.resize = resize; }

    /**
     * Keeps for the state of a bubble the lines that the widest of its words take.
     *
     * @param words the words of each state, as the bubble says them
     * @param column the width of the column of the words
     * @param measure the width of a text, as the state's paint measures it
     * @return the lines kept, at least one
     */
    int keepState(Function<MusicFace.State, String> words, float column,
            ToDoubleFunction<String> measure) {
        this.column = column;
        this.measure = measure;
        stateLines = 1;
        for (MusicFace.State each : MusicFace.State.values()) {
            stateLines = Math.max(stateLines, lines(words.apply(each), column, measure));
        }
        return stateLines;
    }

    /** {@link #ONE_LINE} while {@code words} fit in the lines kept, else the words. */
    String stateRow(String words) {
        return measure == null || lines(words, column, measure) <= stateLines ? ONE_LINE : words;
    }

    /**
     * The lines {@code words} take in a column {@code column} wide, broken between words
     * where they no longer fit, and within a word wider than the column; at least one.
     */
    static int lines(String words, float column, ToDoubleFunction<String> measure) {
        int lines = 1;
        String current = "";
        for (String word : words.split(" ")) {
            String longer = current.isEmpty() ? word : current + " " + word;
            if (current.isEmpty() || measure.applyAsDouble(longer) <= column) {
                current = longer;
            } else {
                lines++;
                current = word;
            }
            double alone = measure.applyAsDouble(current);
            if (alone > column) {
                lines += (int) Math.ceil(alone / column) - 1;
                current = "";
            }
        }
        return lines;
    }

    /**
     * Whether the rows change.
     *
     * @param state the state row: {@link #ONE_LINE}, the words of a state that may take more
     *        than one line, or null for no row
     */
    boolean changed(boolean artist, boolean album, boolean times, String state) {
        boolean changed = seen && (this.artist != artist || this.album != album
                || this.times != times || !Objects.equals(this.state, state));
        seen = true;
        this.artist = artist;
        this.album = album;
        this.times = times;
        this.state = state;
        return changed;
    }

    boolean waiting() { return waiting; }

    void latest(Runnable paint) { latest = paint; }

    void resize(Runnable paint) {
        waiting = true;
        latest = paint;
        resize.accept(() -> {
            waiting = false;
            Runnable next = latest;
            latest = null;
            next.run();
        });
    }
}
