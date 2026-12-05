package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.AirPlayReceiver;
import tv.mooncast.receiver.protocol.BplistCodec;

/**
 * The answer to OPTIONS names the methods the receiver serves, and no other: each one it
 * names is asked for and answered, and each one it does not name gets the 501 of a request
 * that is not served. Those it does not name are the methods a sender could try and, so
 * that none is served unseen, every word of the code that takes the requests which could be
 * a method.
 */
public final class AnnouncedMethodsTest {
    private static final String PLIST = "application/x-apple-binary-plist";

    /** One request of a method, which a receiver that serves the method answers. */
    private static final class Probe {
        final String target;
        final String contentType;
        final byte[] body;

        Probe(String target, String contentType, byte[] body) {
            this.target = target;
            this.contentType = contentType;
            this.body = body;
        }
    }

    /**
     * A request for every method the receiver may name. One it names without an entry here
     * fails the test: whoever adds a method to the answer adds the request that shows it
     * served.
     */
    private static Map<String, Probe> probes() throws Exception {
        String session = "rtsp://127.0.0.1/1";
        byte[] nothing = BplistCodec.write(new LinkedHashMap<>());
        Map<String, Probe> probes = new LinkedHashMap<>();
        probes.put("OPTIONS", new Probe("*", null, null));
        probes.put("GET", new Probe("/info", null, null));
        probes.put("POST", new Probe("/feedback", null, null));
        probes.put("SETUP", new Probe(session, PLIST, nothing));
        probes.put("RECORD", new Probe(session, null, null));
        probes.put("FLUSH", new Probe(session, null, null));
        probes.put("GET_PARAMETER", new Probe(session, "text/parameters",
                "volume\r\n".getBytes(StandardCharsets.US_ASCII)));
        probes.put("SET_PARAMETER", new Probe(session, "text/parameters",
                "volume: -20.000000\r\n".getBytes(StandardCharsets.US_ASCII)));
        probes.put("TEARDOWN", new Probe(session, null, null));
        probes.put("PUT", new Probe("/setProperty?forwardEndTime", PLIST, nothing));
        return probes;
    }

    /**
     * Methods a sender could try: those of RTSP, those of HTTP, and those senders of audio
     * have been known to use. The receiver serves none of them unless it says so. The code
     * has no word for most of them: they are here so that one served by something else than
     * its name is seen too.
     */
    private static final List<String> OTHERS = Arrays.asList("ANNOUNCE", "PAUSE", "DESCRIBE",
            "PLAY", "REDIRECT", "SETPEERS", "SETPEERSX", "SETRATEANCHORTIME", "FLUSHBUFFERED",
            "PUT", "DELETE", "HEAD", "PATCH");

    @Rule public final Timeout limit = Timeout.seconds(30);

    private ReceiverFixture fixture;

    @After public void stop() {
        if (fixture != null) fixture.close();
    }

    @Test public void receiverThatMirrorsServesTheMethodsItNamesAndNoOther() throws Exception {
        fixture = new ReceiverFixture();
        List<String> named = namedMethods();
        assertFalse("a receiver that only mirrors takes no PUT", named.contains("PUT"));
        assertServesExactly(named);
    }

    @Test public void receiverThatPlaysMediaServesTheMethodsItNamesAndNoOther()
            throws Exception {
        fixture = ReceiverFixture.withPlayback();
        List<String> named = namedMethods();
        assertTrue("photos and properties come by PUT", named.contains("PUT"));
        assertServesExactly(named);
    }

    @Test public void methodsOfTheOlderAudioSendersAreNotNamed() throws Exception {
        // ANNOUNCE opens the stream of such a sender and PAUSE suspends it; neither is
        // served, with or without media playback.
        for (boolean playback : new boolean[] {false, true}) {
            fixture = playback ? ReceiverFixture.withPlayback() : new ReceiverFixture();
            List<String> named = namedMethods();
            assertFalse(named.toString(), named.contains("ANNOUNCE"));
            assertFalse(named.toString(), named.contains("PAUSE"));
            fixture.close();
        }
    }

    private void assertServesExactly(List<String> named) throws Exception {
        Map<String, Probe> probes = probes();
        assertEquals("a method is named once", new TreeSet<>(named).size(), named.size());
        for (String method : named) {
            Probe probe = probes.get(method);
            int status = ask(method, probe == null ? plain() : probe);
            assertNotEquals(method + " is named in the answer to OPTIONS and not served\n"
                    + fixture.log(), 501, status);
            assertNotNull("no request in this test shows " + method + " served", probe);
            assertEquals(method + " " + probe.target + "\n" + fixture.log(), 200, status);
        }
        assertFalse("a named method was not served\n" + fixture.log(),
                fixture.log().contains("Not served"));
        // A method is served by a word of the code: its name, which the request is compared
        // with. Whatever name is added there is asked for here, named or not.
        Set<String> words = methodLikeWordsOfTheCode();
        assertTrue("the words of the code hold the methods it serves: " + words,
                words.containsAll(named));
        Set<String> others = new TreeSet<>(OTHERS);
        others.addAll(words);
        others.removeAll(named);
        for (String method : others) {
            Probe probe = probes.containsKey(method) ? probes.get(method) : plain();
            assertEquals(method + " is not named in the answer to OPTIONS\n" + fixture.log(),
                    501, ask(method, probe));
        }
    }

    /**
     * Every text the classes that take the requests hold which is written as a method is:
     * capitals, digits and underscores. A method the receiver serves is one of them, being
     * what its code compares the method of a request with; most are other names, of an
     * encoding or of a state, which are asked for like the rest and not served.
     */
    private static Set<String> methodLikeWordsOfTheCode() throws Exception {
        String folder = AirPlayReceiver.class.getPackage().getName().replace('.', '/');
        Path code = Paths.get(AirPlayReceiver.class.getProtectionDomain().getCodeSource()
                .getLocation().toURI());
        Set<String> words = new TreeSet<>();
        if (Files.isDirectory(code)) {
            collectWords(code.resolve(folder), words);
        } else {
            try (FileSystem archive = FileSystems.newFileSystem(code, (ClassLoader) null)) {
                collectWords(archive.getPath(folder), words);
            }
        }
        return words;
    }

    private static void collectWords(Path folder, Set<String> words) throws IOException {
        List<Path> classes;
        try (Stream<Path> files = Files.list(folder)) {
            classes = files.filter(file -> file.toString().endsWith(".class"))
                    .collect(Collectors.toList());
        }
        assertFalse("no class in " + folder, classes.isEmpty());
        for (Path file : classes) {
            for (String text : textsOfClass(Files.readAllBytes(file))) {
                if (text.matches("[A-Z][A-Z0-9_]*")) words.add(text);
            }
        }
    }

    /**
     * The texts a compiled class holds: the entries of its table of constants that the code
     * uses as a text (kind 8), each of which points at the characters (kind 1).
     */
    private static List<String> textsOfClass(byte[] compiled) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(compiled));
        assertEquals("a compiled class", 0xCAFEBABE, in.readInt());
        in.readInt();
        int count = in.readUnsignedShort();
        String[] characters = new String[count];
        List<Integer> texts = new ArrayList<>();
        for (int entry = 1; entry < count; entry++) {
            int kind = in.readUnsignedByte();
            switch (kind) {
                case 1: characters[entry] = in.readUTF(); break;
                case 8: texts.add(in.readUnsignedShort()); break;
                case 7: case 16: case 19: case 20: in.skipBytes(2); break;
                case 15: in.skipBytes(3); break;
                case 3: case 4: case 9: case 10: case 11: case 12: case 17: case 18:
                    in.skipBytes(4);
                    break;
                case 5: case 6:
                    // A long or a double takes two places of the table.
                    in.skipBytes(8);
                    entry++;
                    break;
                default: throw new IOException("Unknown constant of kind " + kind);
            }
        }
        List<String> found = new ArrayList<>();
        for (int text : texts) found.add(characters[text]);
        return found;
    }

    /** A request without a body, for a method this test knows no better request of. */
    private static Probe plain() {
        return new Probe("rtsp://127.0.0.1/1", null, null);
    }

    /** The methods of the {@code Public} header of the answer to OPTIONS, in its order. */
    private List<String> namedMethods() throws IOException {
        try (RtspClient client = connect()) {
            RtspReply reply = client.exchange("OPTIONS", "*", null, null);
            assertEquals(200, reply.status());
            String named = reply.header("Public");
            assertNotNull("the answer to OPTIONS names the methods served", named);
            List<String> methods = new ArrayList<>();
            for (String method : named.split(",")) methods.add(method.trim());
            return methods;
        }
    }

    /** One request on a connection of its own, so that no request leans on another. */
    private int ask(String method, Probe probe) throws IOException {
        try (RtspClient client = connect()) {
            return client.exchange(method, probe.target, probe.contentType, probe.body).status();
        }
    }

    private RtspClient connect() throws IOException {
        Socket socket = new Socket(fixture.host(), fixture.receiver.port());
        socket.setTcpNoDelay(true);
        return new RtspClient(socket, "MoonCast-AnnouncedMethodsTest/1.0");
    }
}
