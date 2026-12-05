package tv.mooncast.receiver.card;

import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Returns failed decodes to their owner too, so an image reservation never stays occupied. */
final class CardLandscapeWork {
    interface Decode<T> { T run() throws IOException; }

    private CardLandscapeWork() {}

    static <T> void load(Executor worker, Executor owner, Decode<T> decode,
            Consumer<T> completed, Consumer<Throwable> failed) {
        worker.execute(() -> {
            T image;
            try {
                image = decode.run();
            } catch (IOException | RuntimeException | OutOfMemoryError failure) {
                failed.accept(failure);
                image = null;
            }
            T result = image;
            owner.execute(() -> completed.accept(result));
        });
    }
}
