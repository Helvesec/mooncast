package tv.mooncast.receiver.volume;

/** What draws the volume a sender sets: a screen of the app, or the card over other apps. */
public interface VolumeFace {
    /**
     * @param shown the level to show from now on; null to show nothing. Main thread.
     */
    void onVolume(VolumeShown shown);
}
