package tv.mooncast.receiver.playback;

import java.lang.reflect.Field;

/** The simulated clock waits only once the complete input prefix is actually queued. */
final class MusicJoinTestBarrier {
    private MusicJoinTestBarrier() {}

    @SuppressWarnings("unchecked")
    static void awaitQueuedPrefix(AudioPlayer player) throws Exception {
        if (player == null) return;
        Object resume = field(AudioPlayer.class, "resume").get(player);
        MusicJoinPreparation preparation = (MusicJoinPreparation)
                field(SoundResume.class, "preparation").get(resume);
        if (preparation == null) return;
        if (field(MusicJoinPreparation.class, "finished").getBoolean(preparation)) return;
        long join = field(MusicJoinPreparation.class, "newFrom").getLong(preparation);
        AudioQueue<AudioPlayer.Arrival> queue = (AudioQueue<AudioPlayer.Arrival>)
                field(AudioPlayer.class, "queue").get(player);
        AudioPlayer.Arrival[] arrivals = new AudioPlayer.Arrival[queue.capacity()];
        int count = queue.copyInto(arrivals);
        if (count == 0 || arrivals[count - 1].frame.samplePosition + SentFrames.FRAME
                < join + SimulatedOutput.RATE * 400L / 1000) return;
        prepare(preparation, queue);
    }

    static void prepare(MusicJoinPreparation preparation, AudioQueue<AudioPlayer.Arrival> queue)
            throws Exception {
        Field finished = field(MusicJoinPreparation.class, "finished");
        Field revision = field(MusicJoinPreparation.class, "revision");
        Field previewCount = field(MusicJoinPreparation.class, "previewCount");
        if (!finished.getBoolean(preparation) && revision.getLong(preparation) == 0) {
            throw new AssertionError("Production never published a queue preview");
        }
        long until = System.nanoTime() + 5_000_000_000L;
        while (!finished.getBoolean(preparation) && System.nanoTime() < until) {
            // A previous production snapshot is required. Only replace it when newer
            // arrivals show that a later production turn skipped the occupied exchange.
            if (previewCount.getInt(preparation) != queue.size()) preparation.preview(queue);
            Thread.sleep(1);
        }
        preparation.awaitForTest();
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
