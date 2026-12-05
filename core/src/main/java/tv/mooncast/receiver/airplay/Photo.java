package tv.mooncast.receiver.airplay;

/** A photo a sender asks the receiver to show, exactly as it was sent. */
public final class Photo {
    /** The image file: a JPEG from every sender seen so far. The array belongs to the host. */
    public final byte[] data;
    /** The {@code Content-Type} the sender gave, or an empty string. */
    public final String contentType;
    /** The name the sender gives this image, by which it may ask for it again; may be empty. */
    public final String assetKey;
    /** How the sender wants the image to come in, such as {@code Dissolve}; may be empty. */
    public final String transition;
    /** The device that shows it, as its request names it, or null: {@link SessionInfo#isOf}. */
    public final String senderDevice;

    Photo(byte[] data, String contentType, String assetKey, String transition) {
        this(data, contentType, assetKey, transition, null);
    }

    /** {@code senderDevice} as {@link SenderDevice} reads it. */
    Photo(byte[] data, String contentType, String assetKey, String transition,
            String senderDevice) {
        this.data = data;
        this.contentType = contentType;
        this.assetKey = assetKey;
        this.transition = transition;
        this.senderDevice = senderDevice;
    }

    @Override public String toString() {
        return data.length + " bytes";
    }
}
