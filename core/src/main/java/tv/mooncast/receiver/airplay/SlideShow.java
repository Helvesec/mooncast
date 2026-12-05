package tv.mooncast.receiver.airplay;

import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import tv.mooncast.receiver.protocol.BplistCodec;
import tv.mooncast.receiver.net.ServingThreads;
import tv.mooncast.receiver.protocol.BplistException;

/**
 * A slide show: the sender starts it and from then on the receiver leads. It asks the sender
 * for one photo after the other over the event channel, shows each for the time the sender
 * set, and stops when the sender has no more, or when the show loses the screen.
 *
 * <p>The photos are numbered from 1. The sender answers each request with a property list
 * that holds the image; any other answer is taken for the end of the show.
 */
final class SlideShow implements Runnable {
    private static final String PLIST = "application/x-apple-binary-plist";
    /** How long the sender may take to hand a photo over before the show gives up. */
    private static final long REPLY_TIMEOUT_MS = 15_000;
    /** How long the name of a photo may be: senders give a number, or an identifier. */
    static final int MAX_KEY_CHARACTERS = 1024;

    private final MediaPlayback playback;
    private final ReverseChannel channel;
    /** The path the sender started the show at, such as {@code /slideshows/1}. */
    private final String path;
    private final long slideMs;
    private final String theme;
    /** The device that started the show, as {@link SenderDevice} reads it, or null. */
    private final String device;
    private final ReceiverLog log;
    private final Thread thread;
    private volatile boolean stopped;

    SlideShow(MediaPlayback playback, ReverseChannel channel, String path, double slideSeconds,
            String theme, String device, ReceiverLog log) {
        this.playback = playback;
        this.channel = channel;
        this.path = path;
        this.slideMs = Math.max(1, Math.round(slideSeconds * 1000));
        this.theme = theme;
        this.device = device;
        this.log = log;
        // A show whose thread fails ends as one whose sender has no more photos.
        this.thread = new ServingThreads(log::warn, () -> {
            if (!stopped) playback.slidesFinished(this);
        }).daemon("airplay-slideshow", this);
    }

    void start() { thread.start(); }

    /** Ends the show from outside: it shows nothing more, and reports nothing. */
    void stop() {
        stopped = true;
        thread.interrupt();
    }

    @Override public void run() {
        int shown = 0;
        try {
            for (int asset = 1; !stopped; asset++) {
                Photo photo = fetch(asset);
                if (photo == null || !playback.showSlide(this, photo, asset)) break;
                shown++;
                Thread.sleep(slideMs);
            }
        } catch (InterruptedException ended) {
            Thread.currentThread().interrupt();
        }
        log.info("Slide show over after " + shown + " photos");
        if (!stopped) playback.slidesFinished(this);
    }

    /**
     * The name a sender gives a photo, as a text: a short text or a number is one. Anything
     * else is no name, and the photo is shown without one: a list or a dictionary written
     * out as a text is as long as the tree it stands for.
     */
    static String key(Object named) {
        if (named instanceof Number) return String.valueOf(named);
        return named instanceof String && ((String) named).length() <= MAX_KEY_CHARACTERS
                ? (String) named : "";
    }

    /** Asks the sender for photo number {@code asset}; null when it has none to give. */
    private Photo fetch(int asset) throws InterruptedException {
        ArrayBlockingQueue<Object[]> answer = new ArrayBlockingQueue<>(1);
        channel.get(path + "/assets/" + asset, PLIST,
                (status, body) -> answer.offer(new Object[] {status, body}));
        Object[] reply = answer.poll(REPLY_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        if (reply == null) {
            log.info("Slide show: no answer for photo " + asset);
            return null;
        }
        int status = (Integer) reply[0];
        if (status != 200) {
            log.info("Slide show: photo " + asset + " answered " + status);
            return null;
        }
        try {
            Map<String, Object> entry = BplistCodec.readTreeDictionary((byte[]) reply[1],
                    ReverseChannel.MAX_REPLY_BODY_BYTES);
            Object data = entry.get("data");
            if (!(data instanceof byte[]) || ((byte[]) data).length == 0) {
                log.info("Slide show: photo " + asset + " came without an image");
                return null;
            }
            Object info = entry.get("info");
            return new Photo((byte[]) data, "",
                    key(info instanceof Map<?, ?> ? ((Map<?, ?>) info).get("key") : null), theme,
                    device);
        } catch (BplistException malformed) {
            log.warn("Slide show: photo " + asset + " not understood ("
                    + malformed.getClass().getSimpleName() + ")", null);
            return null;
        }
    }
}
