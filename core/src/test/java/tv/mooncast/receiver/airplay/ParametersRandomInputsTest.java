package tv.mooncast.receiver.airplay;

import java.nio.charset.StandardCharsets;
import org.junit.Test;
import tv.mooncast.receiver.RandomInputs;

/**
 * Random inputs for text parameters, track descriptions and media addresses.
 */
public final class ParametersRandomInputsTest {
    private static byte[] text(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static final byte[][] PARAMETERS = {
        text("volume: -11.500000\r\n"),
        text("progress: 1234567/2345678/4294967295\r\n"),
        text("Content-Location: http://192.0.2.9:7000/v.mp4\nStart-Position: 0.25\n"),
        text("volume: NaN\r\nvolume: 1e999\r\n:\r\nvolume\r\nprogress: 1//3\r\n"),
        text("a: b\n".repeat(70)),
    };

    @Test public void whateverItsLinesABodyOfParametersIsReadWithoutAnException()
            throws Exception {
        RandomInputs.feed("the reader of text parameters", 30_000,
                RandomInputs.from(PARAMETERS), null, input -> {
                    ParameterLines.of(input, StandardCharsets.UTF_8);
                    TextParameters read = TextParameters.read(input);
                    if (read == null) {
                        TextParameters.unread(input);
                        return;
                    }
                    for (TextParameters.Parameter parameter : read.kept) {
                        TextParameters.volume(parameter.value);
                        TextParameters.progress(parameter.value);
                    }
                });
    }

    /** A description of a track as senders write it: codes of four letters, each with a length. */
    private static byte[] track() {
        byte[] title = text("Une chanson d\u2019\u00e9t\u00e9");
        byte[] item = new byte[8 + title.length + 8 + 4];
        item[0] = 'm'; item[1] = 'i'; item[2] = 'n'; item[3] = 'm';
        item[7] = (byte) title.length;
        System.arraycopy(title, 0, item, 8, title.length);
        int next = 8 + title.length;
        item[next] = 'a'; item[next + 1] = 's'; item[next + 2] = 'a'; item[next + 3] = 'r';
        item[next + 7] = 4;
        item[next + 8] = 'A'; item[next + 9] = 'B'; item[next + 10] = 'B'; item[next + 11] = 'A';
        byte[] listing = new byte[8 + item.length];
        listing[0] = 'm'; listing[1] = 'l'; listing[2] = 'i'; listing[3] = 't';
        listing[7] = (byte) item.length;
        System.arraycopy(item, 0, listing, 8, item.length);
        return listing;
    }

    @Test public void whateverItsBytesADescriptionOfATrackIsReadWithoutAnException()
            throws Exception {
        RandomInputs.feed("the reader of track descriptions", 30_000,
                RandomInputs.from(track()), null, input -> {
                    TrackInfoReader.Reading reading = TrackInfoReader.read(input);
                    if (reading != null) reading.track.toString();
                });
    }

    private static final byte[][] ADDRESSES = {
        text("https://media.example:8443/v/master.m3u8?token=abc#t=3"),
        text("http://user:secret@192.0.2.9:7000/a%20b.mp4"),
        text("http://[fe80::1%25en0]:80/x"),
        text("mlhls://localhost/itag/18/mediadata.m3u8"),
        text("HTTP://192.168.7.300./"),
    };

    @Test public void whateverItsTextTheAddressOfAVideoIsJudgedWithoutAnException()
            throws Exception {
        RandomInputs.feed("the judge of media addresses", 30_000,
                RandomInputs.from(ADDRESSES), null, input -> {
                    String address = new String(input, StandardCharsets.UTF_8);
                    MediaAddress.start(address);
                    MediaAddress.reach(address);
                    MediaAddress.refusal(address);
                });
    }
}
