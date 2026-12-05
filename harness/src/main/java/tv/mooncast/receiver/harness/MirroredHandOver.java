package tv.mooncast.receiver.harness;

import java.io.IOException;
import java.io.PrintStream;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What a sender that mirrors hands over meanwhile. An iPhone that mirrors its screen gives the
 * receiver, on other connections, the video its page plays:
 * some seconds into its session this hands over a video by its address in the same way,
 * reads its state every second as an iPhone does, and stops it after a while. The session
 * goes on mirroring under it all along, and after it.
 */
final class MirroredHandOver {
    /** The device a sender says it is when it was given none to say. */
    static final String DEFAULT_DEVICE = "02:00:00:00:0B:01";

    private final String address;
    /** Seconds of the session before the video is handed over. */
    double afterSeconds = 5;
    /** Seconds the video is left before it is stopped; 0 leaves it to its own end. */
    double forSeconds = 10;
    /** Where in the video it starts, in seconds. */
    double startSeconds;

    MirroredHandOver(String address) {
        this.address = address;
    }

    /** Hands the video over from a thread of its own, and returns at once. */
    Thread start(FakeSender sender, PrintStream out) {
        Thread thread = new Thread(() -> {
            try {
                run(sender.playback(), out);
            } catch (IOException | RuntimeException failure) {
                out.println("hand-over: failed, " + failure);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
        }, "sender-hand-over");
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private void run(PlaybackSender video, PrintStream out)
            throws IOException, InterruptedException {
        Thread.sleep((long) (afterSeconds * 1000));
        video.openEvents();
        String type = address.toLowerCase(Locale.ROOT).contains(".m3u8") ? "streaming" : "file";
        video.handOverAsIphone(address, 0, startSeconds, type, false);
        out.println("hand-over: " + address + " handed over under the mirroring");
        int printed = 0;
        for (int second = 0; forSeconds <= 0 || second < forSeconds; second++) {
            Map<String, Object> read = video.playbackInfo();
            out.println("hand-over t+" + second + " s: position " + read.get("position")
                    + " of " + read.get("duration") + ", rate " + read.get("rate") + ", ready "
                    + read.get("readyToPlay"));
            printed = printEvents(video, printed, out);
            if (isOver(video)) {
                out.println("hand-over: the receiver says the video is over");
                return;
            }
            Thread.sleep(1000);
        }
        video.stop();
        printEvents(video, printed, out);
        out.println("hand-over: stopped by its sender");
    }

    private static boolean isOver(PlaybackSender video) {
        for (Map<String, Object> event : video.events()) {
            if ("stopped".equals(event.get("state"))) return true;
        }
        return false;
    }

    private static int printEvents(PlaybackSender video, int from, PrintStream out) {
        List<Map<String, Object>> events = video.events();
        for (int i = from; i < events.size(); i++) {
            if (PlaybackSender.asksResource(events.get(i))) continue;
            out.println("hand-over event: " + events.get(i).get("category") + " "
                    + events.get(i).get("state"));
        }
        return events.size();
    }
}
