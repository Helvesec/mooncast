package tv.mooncast.receiver.bubble;

import tv.mooncast.receiver.card.BubbleRegion;

/** Fixed placement wire fields. No caller-supplied class, Bundle, or Parcelable is decoded. */
public final class BubblePlacementWire {
    public static final String DESCRIPTOR = "tv.mooncast.receiver.bubble.IPlacementV1";
    public static final int VERSION = 1;
    public static final int VERSION_WITH_SHAPE = 2;
    public static final int VERSION_WITH_FRAME = 3;
    public static final int SHAPE_BUBBLE = 0;
    public static final int SHAPE_CARD = 1;
    public static final int FRAME_MOONCAST = 0;
    public static final int FRAME_LAUNCHER = 1;
    public static final int REQUEST = 1;
    public static final int CLEAR = 2;
    public static final int MAX_BYTES = 1024;
    public static final int MAX_PACKAGE_CHARS = 200;
    public static final int FRACTION_SCALE = BubbleRegion.FRACTION_SCALE;
    private static final int MAX_CARD_SPAN = FRACTION_SCALE * 4 / 5;
    private static final int MAX_CARD_AREA = FRACTION_SCALE * FRACTION_SCALE / 2;

    public interface Input {
        int integer();
        String string();
        BubblePlacementRequests.Token token();
        /** Unread bytes in the message. */
        int remaining();
    }

    public static final class Message {
        public final String packageName;
        public final BubblePlacementRequests.Token token;
        public final BubbleRegion region;

        private Message(String packageName, BubblePlacementRequests.Token token,
                BubbleRegion region) {
            this.packageName = packageName;
            this.token = token;
            this.region = region;
        }
    }

    private BubblePlacementWire() {}

    /** Returns null for malformed messages and card requests beyond the placement limits. */
    public static Message read(int code, int bytes, Input input) {
        if (bytes < 0 || bytes > MAX_BYTES || (code != REQUEST && code != CLEAR)) return null;
        try {
            int version = input.integer();
            boolean hasFrame = version == VERSION_WITH_FRAME;
            if (version != VERSION && version != VERSION_WITH_SHAPE && !hasFrame) return null;
            String packageName = input.string();
            if (!validPackage(packageName)) return null;
            BubblePlacementRequests.Token token = input.token();
            if (token == null) return null;
            BubbleRegion region = null;
            if (code == REQUEST) {
                int left = input.integer(), top = input.integer();
                int right = input.integer(), bottom = input.integer();
                if (left < 0 || top < 0 || right > FRACTION_SCALE || bottom > FRACTION_SCALE
                        || left >= right || top >= bottom) return null;
                BubbleRegion.Shape shape = BubbleRegion.Shape.BUBBLE;
                boolean launcherFrame = false;
                if (version != VERSION) {
                    // Parcel may return zero for a missing integer. Check all remaining fields.
                    int fields = hasFrame ? 2 : 1;
                    if (input.remaining() != fields * Integer.BYTES) return null;
                    int requested = input.integer();
                    if (requested == SHAPE_CARD) {
                        int width = right - left, height = bottom - top;
                        if (width > MAX_CARD_SPAN || height > MAX_CARD_SPAN
                                || width * height > MAX_CARD_AREA) return null;
                        shape = BubbleRegion.Shape.CARD;
                    } else if (requested != SHAPE_BUBBLE) return null;
                    if (hasFrame) {
                        int frame = input.integer();
                        if (frame == FRAME_LAUNCHER && shape == BubbleRegion.Shape.CARD) {
                            launcherFrame = true;
                        } else if (frame != FRAME_MOONCAST) return null;
                    }
                }
                region = new BubbleRegion(left / (float) FRACTION_SCALE,
                        top / (float) FRACTION_SCALE, right / (float) FRACTION_SCALE,
                        bottom / (float) FRACTION_SCALE, shape, launcherFrame);
            }
            return input.remaining() == 0 ? new Message(packageName, token, region) : null;
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    static boolean validPackage(String name) {
        if (name == null || name.isEmpty() || name.length() > MAX_PACKAGE_CHARS) return false;
        boolean start = true;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '.') {
                if (start) return false;
                start = true;
            } else {
                if (!(c >= 'a' && c <= 'z') && !(c >= 'A' && c <= 'Z') && c != '_'
                        && (start || c < '0' || c > '9')) return false;
                start = false;
            }
        }
        return !start;
    }
}
