package tv.mooncast.receiver.media;

import android.view.SurfaceHolder;

/**
 * A player that plays nothing and notes what it is told: what a test reads to know which
 * orders reached the player of the platform, and through which it reports as that player
 * would.
 */
final class NotingPlayer implements PlatformPlayer {
    /** Where the test reports what the player of the platform would. */
    final Reports reports;
    String location;
    /** The gain last set, or -1 before any. */
    float volume = -1;
    boolean onScreen;
    boolean picturesNeeded = true;
    boolean picturesAtLoad = true;
    final java.util.List<Boolean> pictureOrders = new java.util.ArrayList<>();
    int loads;
    Runnable loaded = () -> {};
    int starts;
    int pauses;
    boolean running;
    boolean released;
    boolean live;
    long positionMs;
    /** Where a move may go, as the test says; a file of 45 s unless it says otherwise. */
    long earliestMs;
    long latestMs = 45_000;
    /** Every position it was told to move to, in order. */
    final java.util.List<Long> moves = new java.util.ArrayList<>();
    /** How many times it was asked where it is or where a move may go. */
    int asked;
    /** How many times it was told to load again what it gave up. */
    int loadedAgain;
    /** What it answers when told to: true, as a player that can. */
    boolean loadsAgain = true;
    /** Every speed it took, in order. */
    final java.util.List<Float> speeds = new java.util.ArrayList<>();
    /** It refuses any speed, as a player that cannot change it. */
    boolean refusesSpeed;
    /** The pictures it dropped and did not say, as the test says. */
    int droppedUnsaid;
    /** It was asked for them once released, when they would be lost. */
    boolean droppedAskedReleased;

    NotingPlayer(Reports reports) {
        this.reports = reports;
    }

    @Override public void setVolume(float gain) { volume = gain; }

    @Override public void load(String address) {
        location = address;
        picturesAtLoad = picturesNeeded;
        loads++;
        loaded.run();
    }

    @Override public boolean loadAgain() {
        if (loadsAgain) loadedAgain++;
        return loadsAgain;
    }

    @Override public void setDisplay(SurfaceHolder holder) { onScreen = holder != null; }

    @Override public void setPicturesNeeded(boolean needed) {
        picturesNeeded = needed;
        pictureOrders.add(needed);
    }

    @Override public void seekTo(long moveToMs) {
        positionMs = moveToMs;
        moves.add(moveToMs);
    }

    @Override public void start() { running = true; starts++; }

    @Override public void pause() { running = false; pauses++; }

    @Override public void setSpeed(float speed) {
        if (refusesSpeed) throw new IllegalArgumentException("unsupported speed " + speed);
        speeds.add(speed);
    }

    @Override public boolean isLive() { return live; }

    @Override public long positionMs() {
        asked++;
        return positionMs;
    }

    @Override public long earliestMs() {
        asked++;
        return earliestMs;
    }

    @Override public long latestMs() {
        asked++;
        return latestMs;
    }

    @Override public int droppedUnsaid() {
        if (released) droppedAskedReleased = true;
        return droppedUnsaid;
    }

    @Override public void release() {
        running = false;
        released = true;
    }
}
