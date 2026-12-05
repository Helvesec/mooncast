package tv.mooncast.receiver.harness;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;

/**
 * A session the harness recorded, read back from its directory. A session of sound alone has
 * no screen stream, and one whose sender sent no sound has no audio stream.
 */
public final class RecordedSession implements Closeable {
    private final RecordedVideo video;
    private final RecordedAudio audio;

    private RecordedSession(RecordedVideo video, RecordedAudio audio) {
        this.video = video;
        this.audio = audio;
    }

    public static RecordedSession open(File directory) throws IOException {
        return open(directory, true);
    }

    /**
     * @param withAudio false leaves the sound unread, as if the sender had sent none: a
     *        session whose sound cannot be read still has its pictures to replay
     */
    public static RecordedSession open(File directory, boolean withAudio) throws IOException {
        File videoStream = new File(directory, "video.h264");
        File audioStream = new File(directory, "audio.frames");
        if (!videoStream.isFile() && !audioStream.isFile()) {
            throw new RecordingFormatException(directory
                    + " holds neither video.h264 nor audio.frames");
        }
        RecordedVideo video = videoStream.isFile()
                ? RecordedVideo.open(videoStream, new File(directory, "video-frames.csv")) : null;
        try {
            RecordedAudio audio = withAudio && audioStream.isFile()
                    ? RecordedAudio.open(audioStream, new File(directory, "audio-frames.csv"))
                    : null;
            return new RecordedSession(video, audio);
        } catch (IOException | RuntimeException failure) {
            if (video != null) video.close();
            throw failure;
        }
    }

    /** The screen stream, or null. */
    public RecordedVideo video() { return video; }

    /** The audio stream, or null; null as well when the session was opened without its sound. */
    public RecordedAudio audio() { return audio; }

    @Override public void close() throws IOException {
        try {
            if (video != null) video.close();
        } finally {
            if (audio != null) audio.close();
        }
    }
}
