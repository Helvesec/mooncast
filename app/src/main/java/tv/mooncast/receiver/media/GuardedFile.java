package tv.mooncast.receiver.media;

import android.net.Uri;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.ParserException;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.TransferListener;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * What media3 fetches a file with, behind {@link Mp4Guard}: every piece of the file it
 * reads is shown to the guard, and the reading fails once the guard has seen that the
 * file is one of protected content. media3 then gives the video up at once, as for a
 * file it cannot read, and does not try again.
 *
 * <p>What the guard read in the index of the file of what it holds to be played is
 * left, once, where the player that asked for the file looks for it: media3 reads the
 * index through here before it says what tracks it found, so it is there by then.
 */
@OptIn(markerClass = UnstableApi.class)
final class GuardedFile implements DataSource {
    /** The reading of a file, or of a playlist, of protected content, refused. */
    static final class Refused extends ParserException {
        /** @param dataType what was being read, as media3 names it: a file or a playlist */
        Refused(String protection, int dataType) {
            super("its content is protected (" + protection + "); its key is not asked for",
                    null, /* contentIsMalformed= */ false, dataType);
        }
    }

    /** True when {@code error}, or what it came from, is a reading refused by its guard. */
    static boolean refused(Throwable error) {
        for (int depth = 0; error != null && depth < 8; depth++) {
            if (error instanceof Refused) return true;
            error = error.getCause();
        }
        return false;
    }

    /**
     * What fetches as {@code web} does, each file behind a guard of its own.
     *
     * @param described where what the index of the file describes is left, on the thread
     *        that loads the file
     */
    static DataSource.Factory over(DataSource.Factory web,
            AtomicReference<Mp4Guard.Described> described) {
        return () -> new GuardedFile(web.createDataSource(), described);
    }

    private final DataSource source;
    private final AtomicReference<Mp4Guard.Described> described;
    private final Mp4Guard guard = new Mp4Guard();
    /** Where in the file the next byte read is. */
    private long at;
    private boolean describedTold;

    private GuardedFile(DataSource source, AtomicReference<Mp4Guard.Described> described) {
        this.source = source;
        this.described = described;
    }

    @Override public void addTransferListener(TransferListener listener) {
        source.addTransferListener(listener);
    }

    @Override public long open(DataSpec spec) throws IOException {
        at = spec.position;
        return source.open(spec);
    }

    @Override public int read(byte[] buffer, int offset, int length) throws IOException {
        int read = source.read(buffer, offset, length);
        if (read > 0) {
            guard.saw(at, buffer, offset, read);
            at += read;
            if (!describedTold && guard.described() != null) {
                describedTold = true;
                described.set(guard.described());
            }
            String protection = guard.protection();
            if (protection != null) throw new Refused(protection, C.DATA_TYPE_MEDIA);
        }
        return read;
    }

    @Override public Uri getUri() { return source.getUri(); }

    @Override public Map<String, List<String>> getResponseHeaders() {
        return source.getResponseHeaders();
    }

    @Override public void close() throws IOException { source.close(); }
}
