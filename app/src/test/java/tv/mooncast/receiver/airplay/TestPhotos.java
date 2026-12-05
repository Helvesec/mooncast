package tv.mooncast.receiver.airplay;

/** Photos as the receiver core hands them over, for the tests of the app. */
public final class TestPhotos {
    private TestPhotos() {}

    /** A photo of {@code data}, named {@code key}. */
    public static Photo of(byte[] data, String key) {
        return new Photo(data, "image/jpeg", key, "");
    }

    /** The same, that {@code device} shows, as its request says it. */
    public static Photo of(byte[] data, String key, String device) {
        return new Photo(data, "image/jpeg", key, "", SenderDevice.of(device));
    }
}
