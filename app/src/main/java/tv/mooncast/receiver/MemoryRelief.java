package tv.mooncast.receiver;

import android.content.ComponentCallbacks2;
import java.util.ArrayList;
import java.util.List;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.music.ArtworkBlurBitmap;
import tv.mooncast.receiver.card.CardSceneLandscapes;

/**
 * What the receiver does when the system says that memory runs short: it lets go of what it
 * keeps without needing it, and says so in the log with the level the system gave. No session
 * ends and visible or incoming landscape photos stay. Hidden photos may be released: on return,
 * dark ground remains until the new decode fades in. Every shortage level is answered alike.
 *
 * <p>A shortage is every level the system tells but the one that only says the app is no
 * longer seen, which is told each time one of its screens closes and is no word about
 * memory. Most of the levels are marked as no longer in use: Android 14 stopped telling
 * them, and the devices this app starts at, Android 11 to 13, still do. From Android 14 on
 * an app hears of a shortage once it is in the background, or when the whole device is low.
 *
 * <p>Used from the main thread only.
 */
@SuppressWarnings("deprecation")
final class MemoryRelief {
    /** Something kept that can be let go without ending what a sender is served with. */
    interface Kept {
        /** Lets it go; returns how many bytes it was, 0 when there was nothing. */
        long letGo();
    }

    private static final class Named {
        final String name;
        final Kept kept;

        Named(String name, Kept kept) {
            this.name = name;
            this.kept = kept;
        }
    }

    private final List<Named> all = new ArrayList<>();
    private final Runnable collect;
    private final ReceiverLog log;

    /**
     * @param collect asks the runtime to collect what is no longer referred to: the bytes
     *        let go stay in the heap until it does, and the system is short of them now
     */
    MemoryRelief(Runnable collect, ReceiverLog log) {
        this.collect = collect;
        this.log = log;
        with("prepared cover backdrops", ArtworkBlurBitmap::forget);
        with("unseen landscape photos", CardSceneLandscapes::forgetUnseen);
    }

    /** Adds something to let go at a shortage, named as the log is to name it. */
    MemoryRelief with(String name, Kept kept) {
        all.add(new Named(name, kept));
        return this;
    }

    /** The system told a level of {@link ComponentCallbacks2}. */
    void onTrim(int level) {
        if (!shortage(level)) return;
        relieve(nameOf(level) + ", level " + level);
    }

    /** The system told that the whole device is low, which it does without a level. */
    void onLowMemory() {
        relieve("the whole device is low");
    }

    /** Whether {@code level} tells of memory running short. */
    static boolean shortage(int level) {
        return level != ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN;
    }

    /** The name the system gives {@code level}, as its tools write it. */
    static String nameOf(int level) {
        switch (level) {
            case ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE: return "RUNNING_MODERATE";
            case ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW: return "RUNNING_LOW";
            case ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL: return "RUNNING_CRITICAL";
            case ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN: return "HIDDEN";
            case ComponentCallbacks2.TRIM_MEMORY_BACKGROUND: return "BACKGROUND";
            case ComponentCallbacks2.TRIM_MEMORY_MODERATE: return "MODERATE";
            case ComponentCallbacks2.TRIM_MEMORY_COMPLETE: return "COMPLETE";
            default: return "a level without a name";
        }
    }

    private void relieve(String why) {
        StringBuilder said = new StringBuilder();
        long total = 0;
        for (Named one : all) {
            long bytes = one.kept.letGo();
            if (bytes <= 0) continue;
            total += bytes;
            said.append(said.length() == 0 ? "" : ", ").append(bytes).append(" bytes of ")
                    .append(one.name);
        }
        if (total == 0) {
            log.info("Memory runs short (" + why + "): nothing was kept that could be let go");
            return;
        }
        log.info("Memory runs short (" + why + "): let go of " + said);
        collect.run();
    }
}
