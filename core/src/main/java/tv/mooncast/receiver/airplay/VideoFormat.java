package tv.mooncast.receiver.airplay;

/** H.264 decoder configuration announced by the sender; a new one may follow at any time. */
public final class VideoFormat {
    /** Sequence parameter sets with Annex B start codes. */
    public final byte[] sps;
    /** Picture parameter sets with Annex B start codes. */
    public final byte[] pps;
    public final int width;
    public final int height;

    VideoFormat(byte[] sps, byte[] pps, int width, int height) {
        this.sps = sps;
        this.pps = pps;
        this.width = width;
        this.height = height;
    }
}
