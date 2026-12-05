package tv.mooncast.receiver.music;

import tv.mooncast.receiver.music.CardRemote.Stop;

/**
 * Where the card of the music that holds the remote draws the mark of the stop that has it
 * ({@link CardRemote}), from the boxes of the card, of its bar and of its round, all in the
 * coordinates of the card. The frame is the whole card, marked by a rim on its edge alone: a
 * halo outside it would fall outside its window. The bar and the button take the halo of a
 * control of the reference layout as well (hud/FocusHalo). The mark of the bar goes around
 * the line alone, with a little room, and never around the times under it: the times are no
 * part of what Left and Right move. A track whose length is not said
 * shows no bar: its mark then goes around the words, where the bar would be. Computed
 * without Android.
 */
public final class CardMarks {
    /** The room the mark of the bar leaves around its line, in dp. */
    public static final float BAR_ROOM_DP = 4;

    /** A box in the coordinates of the card, with its corners, and whether a halo goes outside it. */
    public static final class Box {
        public final float left;
        public final float top;
        public final float right;
        public final float bottom;
        public final float radius;
        public final boolean halo;

        public Box(float left, float top, float right, float bottom, float radius) {
            this(left, top, right, bottom, radius, false);
        }

        Box(float left, float top, float right, float bottom, float radius, boolean halo) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
            this.radius = radius;
            this.halo = halo;
        }

        public float width() {
            return right - left;
        }

        public float height() {
            return bottom - top;
        }
    }

    private final float cardCorner;
    private final float barRoom;
    private final float barCorner;

    /**
     * @param cardCorner the corners of the card
     * @param barRoom the room the mark of the bar leaves around its line
     * @param barCorner the corners of that mark
     */
    public CardMarks(float cardCorner, float barRoom, float barCorner) {
        this.cardCorner = cardCorner;
        this.barRoom = barRoom;
        this.barCorner = barCorner;
    }

    /**
     * The mark of {@code at}, or null for none.
     *
     * @param card the box of the whole card
     * @param bar the box of the line of the bar, without its times, also while they are
     *        awaited; null when the card lays no bar, for a track without a length
     * @param words the box of the words of the card, which hold the bar
     * @param round the box of the round button
     */
    public Box of(Stop at, Box card, Box bar, Box words, Box round) {
        if (at == null) return null;
        switch (at) {
            case FRAME:
                return new Box(card.left, card.top, card.right, card.bottom, cardCorner, false);
            case BAR:
                Box around = bar != null ? bar : words;
                return new Box(around.left - barRoom, around.top - barRoom,
                        around.right + barRoom, around.bottom + barRoom, barCorner, true);
            default:
                return new Box(round.left, round.top, round.right, round.bottom,
                        Math.min(round.width(), round.height()) / 2, true);
        }
    }
}
