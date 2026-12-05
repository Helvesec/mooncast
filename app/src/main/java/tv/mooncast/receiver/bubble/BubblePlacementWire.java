package tv.mooncast.receiver.bubble;

import tv.mooncast.receiver.card.BubbleRegion;

/** The fixed V1 wire fields. No caller-supplied class, Bundle, or Parcelable is decoded. */
public final class BubblePlacementWire {
    public static final String DESCRIPTOR = "tv.mooncast.receiver.bubble.IPlacementV1";
    public static final int VERSION = 1;
    public static final int REQUEST = 1;
    public static final int CLEAR = 2;
    public static final int MAX_BYTES = 1024;
    public static final int MAX_PACKAGE_CHARS = 200;
    public static final int FRACTION_SCALE = 10_000;

    public interface Input {
        int integer();
        String string();
        BubblePlacementRequests.Token token();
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

    /** Returns null for every malformed, oversized, unknown, or trailing-field message. */
    public static Message read(int code, int bytes, Input input) {
        if (bytes < 0 || bytes > MAX_BYTES || (code != REQUEST && code != CLEAR)) return null;
        try {
            if (input.integer() != VERSION) return null;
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
                region = new BubbleRegion(left / (float) FRACTION_SCALE,
                        top / (float) FRACTION_SCALE, right / (float) FRACTION_SCALE,
                        bottom / (float) FRACTION_SCALE);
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
