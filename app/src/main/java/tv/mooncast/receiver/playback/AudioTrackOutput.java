package tv.mooncast.receiver.playback;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTimestamp;
import android.media.AudioTrack;
import android.media.PlaybackParams;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** The audio output of the device, through a streaming {@link AudioTrack} with a short buffer. */
final class AudioTrackOutput implements PcmOutput {
    /** How long one write waits for room: a few bursts of the mixer. */
    private static final long ROOM_WAIT_NS = 20_000_000L;
    private static final long ROOM_LOOK_MS = 2;

    private final int sampleRate;
    private final int channels;
    private final ReceiverLog log;
    private final AudioTimestamp stamp = new AudioTimestamp();
    private AudioTrack track;
    private float gain;
    /** How long the last write waited for room. */
    private long lastWriteWaitNs;

    AudioTrackOutput(int sampleRate, int channels, ReceiverLog log)
            throws UnsupportedAudioException, AudioOutputException {
        this.sampleRate = sampleRate;
        this.channels = channels;
        this.log = log;
        track = open();
    }

    @Override public int write(short[] samples, int offset, int count)
            throws AudioOutputException {
        // The platform's own blocking write waits without a bound. A track the mixer no
        // longer plays, as was seen after the process had been stopped for three seconds,
        // then keeps its writer for good, and no interrupt gets it out of there.
        long startNs = System.nanoTime();
        long deadline = startNs + ROOM_WAIT_NS;
        lastWriteWaitNs = 0;
        boolean waited = false;
        while (true) {
            int result = track.write(samples, offset, count, AudioTrack.WRITE_NON_BLOCKING);
            // The output device changed under the track; a new track follows the new one.
            if (result == AudioTrack.ERROR_DEAD_OBJECT) return LOST;
            if (result < 0) {
                throw new AudioOutputException("The audio output takes no sound (code " + result
                        + ")", null);
            }
            if (result > 0 && !waited) return result;
            long nowNs = System.nanoTime();
            lastWriteWaitNs = nowNs - startNs;
            if (result > 0 || nowNs >= deadline) return result;
            waited = true;
            try {
                Thread.sleep(ROOM_LOOK_MS);
            } catch (InterruptedException closing) {
                Thread.currentThread().interrupt();
                return 0;
            }
        }
    }

    @Override public long writeWaitNs() {
        return lastWriteWaitNs;
    }

    @Override public void reopen() throws AudioOutputException {
        AudioTrack retired;
        synchronized (this) {
            retired = track;
            track = null;
        }
        retired.release();
        try {
            AudioTrack replacement = open();
            synchronized (this) {
                track = replacement;
                track.setVolume(gain);
            }
        } catch (UnsupportedAudioException impossible) {
            throw new AudioOutputException("The audio output could not be reopened", impossible);
        }
    }

    /** The platform counts them on 32 bits. */
    @Override public long consumedFrames() {
        return track.getPlaybackHeadPosition() & 0xffffffffL;
    }

    @Override public boolean presentation(Presentation into) {
        if (!track.getTimestamp(stamp)) return false;
        into.frame = stamp.framePosition;
        into.nanoTime = stamp.nanoTime;
        return true;
    }

    @Override public boolean setSpeed(double factor) {
        try {
            // Speed and pitch together amount to a plain change of rate, with no stretching.
            track.setPlaybackParams(new PlaybackParams().setSpeed((float) factor)
                    .setPitch((float) factor));
            return true;
        } catch (IllegalArgumentException | IllegalStateException refused) {
            log.warn("This audio output cannot change speed; drift is corrected by realigning",
                    refused);
            return false;
        }
    }

    @Override public synchronized void setGain(float value) {
        gain = value;
        if (track != null) track.setVolume(value);
    }

    @Override public void discard() {
        track.pause();
        track.flush();
        track.play();
    }

    @Override public int underruns() {
        return track.getUnderrunCount();
    }

    @Override public void release() {
        if (track == null) return;
        try {
            track.pause();
            track.flush();
        } catch (IllegalStateException neverStarted) {
            // Released all the same.
        }
        track.release();
    }

    private AudioTrack open() throws AudioOutputException, UnsupportedAudioException {
        if (channels != 1 && channels != 2) {
            throw new UnsupportedAudioException(channels + " audio channels");
        }
        int mask = channels == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
        int minimumBytes = AudioTrack.getMinBufferSize(sampleRate, mask,
                AudioFormat.ENCODING_PCM_16BIT);
        if (minimumBytes <= 0) {
            throw new UnsupportedAudioException("Sound at " + sampleRate + " Hz");
        }
        int askedBytes = AudioBufferSize.bytes(minimumBytes, sampleRate, channels);
        try {
            AudioTrack opened = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(mask)
                            .build())
                    .setBufferSizeInBytes(askedBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            opened.setVolume(0f);
            opened.play();
            log.info(AudioOutputOpening.describe(askedBytes, minimumBytes,
                    opened.getBufferSizeInFrames(), modeName(opened.getPerformanceMode()),
                    sampleRate, channels));
            return opened;
        } catch (UnsupportedOperationException | IllegalStateException refused) {
            throw new AudioOutputException("The audio output could not be opened", refused);
        }
    }

    private static String modeName(int mode) {
        switch (mode) {
            case AudioTrack.PERFORMANCE_MODE_LOW_LATENCY: return "low latency";
            case AudioTrack.PERFORMANCE_MODE_POWER_SAVING: return "power saving";
            case AudioTrack.PERFORMANCE_MODE_NONE: return "none";
            default: return String.valueOf(mode);
        }
    }
}
