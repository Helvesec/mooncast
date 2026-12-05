package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.net.Socket;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.protocol.CraftedPlist;

/**
 * Requests no sender of good faith writes, sent to a receiver as any device of the network
 * can send them: each is answered, with a refusal or not, and the receiver serves the next.
 */
public final class HostileRequestsTest {
    private static final String PLIST = "Content-Type: application/x-apple-binary-plist\r\n";
    private static final byte[] NOTHING = new byte[0];

    @Rule public final Timeout limit = Timeout.seconds(120);

    /** Answered, whether accepted or refused: what matters is that an answer came. */
    private static void assertAnswered(int status) {
        assertTrue("status " + status, status >= 200 && status < 500);
    }

    /**
     * A property list of some six hundred bytes in which thirty lists each name the next
     * twice: a thousand million texts as a tree. Each of the four requests whose body goes
     * to the log wrote it whole, which took all the memory there is and ended the thread
     * of the connection, or the process on a host that ends with any of its threads.
     */
    @Test public void aBodyThatUnfoldsWithoutEndIsAnsweredAndLeavesTheReceiverServing()
            throws Exception {
        CraftedPlist list = new CraftedPlist();
        int unfolding = list.unfolding(list.text("x"), 30, 2);
        byte[] body = list.build(list.dictionary(
                list.text("type"), list.text("playlistInsert"),
                list.text("streams"), unfolding,
                list.text("settings"), unfolding,
                list.text("params"), unfolding));
        assertTrue(body.length + " bytes", body.length < 700);

        try (TestReceiver receiver = new TestReceiver();
                Socket sender = receiver.connect(60_000)) {
            assertAnswered(TestReceiver.exchange(sender,
                    "POST /action HTTP/1.1\r\nX-Apple-Session-ID: s\r\n" + PLIST, body));
            assertAnswered(TestReceiver.exchange(sender,
                    "POST /play HTTP/1.1\r\nX-Apple-Session-ID: s\r\n" + PLIST, body));
            assertAnswered(TestReceiver.exchange(sender,
                    "PUT /slideshows/1 HTTP/1.1\r\nX-Apple-Session-ID: s\r\n" + PLIST, body));
            assertAnswered(TestReceiver.exchange(sender,
                    "PUT /setProperty?muted HTTP/1.1\r\nX-Apple-Session-ID: s\r\n" + PLIST,
                    body));
            assertAnswered(TestReceiver.exchange(sender,
                    "SETUP rtsp://192.0.2.1/1 RTSP/1.0\r\nCSeq: 1\r\n" + PLIST, body));
            // A body that is read, for it names each object once, and says a lot: sixty
            // texts of ten thousand characters. Its line is no longer than any other.
            CraftedPlist wordy = new CraftedPlist();
            int[] fields = new int[120];
            for (int i = 0; i < fields.length; i += 2) {
                fields[i] = wordy.text("field" + i);
                fields[i + 1] = wordy.text(i + "y".repeat(10_000));
            }
            byte[] largeAction = wordy.build(wordy.dictionary(fields));
            assertEquals(200, TestReceiver.exchange(sender,
                    "POST /action HTTP/1.1\r\nX-Apple-Session-ID: s\r\n" + PLIST, largeAction));
            assertEquals(200, TestReceiver.exchange(sender,
                    "GET /info RTSP/1.0\r\nCSeq: 2\r\n", NOTHING));
            assertTrue(receiver.log.toString(), receiver.log.stream().anyMatch(
                    line -> line.equals("Media request POST /action (" + largeAction.length
                            + " bytes)")));
            for (String line : receiver.log) {
                assertTrue("a line of " + line.length() + " characters", line.length() < 8_000);
            }
        }
    }

    /**
     * A sender names its video in the play request, and names it again when it takes it
     * off its list: the two names are compared. Written as lists that each name the next
     * four times, twenty-eight deep, they are two trees of seventy thousand million million
     * texts in
     * three hundred bytes each, and comparing
     * them never ended: the thread of the connection stayed in it with the lock of
     * everything that is played, so that no video, no photo and no session could start or
     * stop any more. Such a list is refused when it is read.
     */
    @Test public void aNameThatUnfoldsWithoutEndIsRefusedAndNeverCompared() throws Exception {
        CraftedPlist play = new CraftedPlist();
        byte[] played = play.build(play.dictionary(
                play.text("Content-Location"), play.text("http://192.0.2.7/video.mp4"),
                play.text("uuid"), play.unfolding(play.text("x"), 28, 4)));
        CraftedPlist remove = new CraftedPlist();
        int item = remove.dictionary(remove.text("uuid"),
                remove.unfolding(remove.text("x"), 28, 4));
        byte[] removed = remove.build(remove.dictionary(
                remove.text("type"), remove.text("playlistRemove"),
                remove.text("params"), remove.dictionary(remove.text("item"), item)));

        try (TestReceiver receiver = new TestReceiver();
                Socket sender = receiver.connect(20_000);
                Socket other = receiver.connect(20_000)) {
            assertEquals(400, TestReceiver.exchange(sender,
                    "POST /play HTTP/1.1\r\nX-Apple-Session-ID: s\r\n" + PLIST, played));
            assertEquals(400, TestReceiver.exchange(sender,
                    "POST /action HTTP/1.1\r\nX-Apple-Session-ID: s\r\n" + PLIST, removed));
            // Another sender is served: its photo is shown.
            assertEquals(200, TestReceiver.exchange(other,
                    "PUT /photo HTTP/1.1\r\nX-Apple-Session-ID: t\r\n", new byte[] {1, 2, 3}));
            assertEquals(java.util.List.of("photo"), receiver.calls);
        }
    }

    /**
     * The same two names, deep instead of wide: a chain of 1792 lists that is never more
     * than thirty levels deep while it is read, each piece of it being named from the top
     * first. Both requests, of 13 KiB, were accepted, and the comparison of the names went
     * down 1792 lists by recursion: on a thread whose stack is 512 KiB it ran out of it,
     * which nothing catches. A list that deep is refused when it is read.
     */
    @Test public void aNameDeeperThanAListMayBeIsRefusedAndNeverCompared() throws Exception {
        byte[] played = CraftedPlist.chainReadPieceByPiece(1792, 28);
        assertTrue(played.length + " bytes", played.length < 14_000);
        try (TestReceiver receiver = new TestReceiver();
                Socket sender = receiver.connect(20_000)) {
            assertEquals(400, TestReceiver.exchange(sender,
                    "POST /play HTTP/1.1\r\nX-Apple-Session-ID: s\r\n" + PLIST, played));
            assertEquals(400, TestReceiver.exchange(sender,
                    "POST /action HTTP/1.1\r\nX-Apple-Session-ID: s\r\n" + PLIST, played));
            assertEquals(java.util.List.of(), receiver.calls);
            assertEquals(200, TestReceiver.exchange(sender,
                    "GET /info RTSP/1.0\r\nCSeq: 2\r\n", NOTHING));
        }
    }

    private static boolean closedByTheReceiver(Socket socket) throws Exception {
        socket.setSoTimeout(300);
        try {
            return socket.getInputStream().read() < 0;
        } catch (java.net.SocketTimeoutException open) {
            return false;
        } catch (java.io.IOException reset) {
            return true;
        }
    }

    /**
     * Announcing a body costs a line, and the receiver made its array at once: 32 MiB for
     * each connection that said so and sent nothing, as many as a device cared to open.
     * Six of them were 192 MiB held for as long as they stayed, and a few more all there is.
     * Now an announcement takes nothing, and the bodies of all connections, once their
     * first 64 KiB are there, share the room of two of the largest: the others are
     * refused before anything is made for them.
     */
    @Test public void bodiesAnnouncedAndNeverSentTakeNoMoreRoomThanAllBodiesShare()
            throws Exception {
        int largest = 32 * 1024 * 1024;
        try (TestReceiver receiver = new TestReceiver()) {
            java.util.List<Socket> senders = new java.util.ArrayList<>();
            try {
                for (int i = 0; i < 6; i++) {
                    Socket sender = receiver.connect(5_000);
                    senders.add(sender);
                    sender.getOutputStream().write(("PUT /photo HTTP/1.1\r\nX-Apple-Session-ID: s"
                            + i + "\r\nContent-Length: " + largest + "\r\n\r\n").getBytes());
                    sender.getOutputStream().flush();
                }
                for (Socket sender : senders) assertFalse(closedByTheReceiver(sender));
                assertEquals("announced only", 0, receiver.receiver.bodies().takenBytes());
                // Each begins its body, and sends no more of it.
                for (Socket sender : senders) {
                    sender.getOutputStream().write(new byte[64 * 1024]);
                    sender.getOutputStream().flush();
                }
                long deadline = System.nanoTime() + 10_000_000_000L;
                int closed = 0;
                while (System.nanoTime() < deadline && closed < 4) {
                    closed = 0;
                    for (Socket sender : senders) if (closedByTheReceiver(sender)) closed++;
                }
                assertEquals("connections refused for want of room", 4, closed);
                assertEquals(2L * largest, receiver.receiver.bodies().takenBytes());

                // A control message is served meanwhile, and a small photo too.
                try (Socket other = receiver.connect(5_000)) {
                    assertEquals(200, TestReceiver.exchange(other,
                            "GET /info RTSP/1.0\r\nCSeq: 1\r\n", NOTHING));
                    assertEquals(200, TestReceiver.exchange(other,
                            "PUT /photo HTTP/1.1\r\nX-Apple-Session-ID: t\r\n", new byte[60_000]));
                }
            } finally {
                for (Socket sender : senders) sender.close();
            }
            // The two that waited are gone, and their room with them: a large photo passes.
            long deadline = System.nanoTime() + 10_000_000_000L;
            while (receiver.receiver.bodies().takenBytes() != 0 && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }
            assertEquals(0, receiver.receiver.bodies().takenBytes());
            try (Socket photographer = receiver.connect(20_000)) {
                assertEquals(200, TestReceiver.exchange(photographer,
                        "PUT /photo HTTP/1.1\r\nX-Apple-Session-ID: u\r\n", new byte[largest]));
                assertEquals("answered: its room is given back", 0,
                        receiver.receiver.bodies().takenBytes());
            }
            assertEquals(java.util.List.of("photo", "photo cleared", "photo", "photo cleared"),
                    waitForCalls(receiver, 4));
        }
    }

    private static void awaitTaken(TestReceiver receiver, long bytes) throws Exception {
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (receiver.receiver.bodies().takenBytes() != bytes && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertEquals(bytes, receiver.receiver.bodies().takenBytes());
    }

    /**
     * The room of the bodies was held for what a connection announced, for as long as the
     * connection stayed: two that announced 32 MiB each and then sent a byte before each
     * idle limit held all of it, 64 MiB for sixty bytes, and no other sender could show a
     * photo of more than 64 KiB meanwhile. Room is for bodies that arrive: an announcement
     * takes none, and a body that has begun and no longer comes gives its room, and its
     * connection, to the next body that finds none.
     */
    @Test public void aBodyThatDoesNotArriveKeepsNoRoomFromTheBodiesOfOthers() throws Exception {
        int largest = 32 * 1024 * 1024;
        String photo = "PUT /photo HTTP/1.1\r\nX-Apple-Session-ID: t\r\n";
        try (TestReceiver receiver = new TestReceiver();
                Socket first = receiver.connect(5_000);
                Socket second = receiver.connect(5_000);
                Socket other = receiver.connect(20_000)) {
            for (Socket slow : new Socket[] {first, second}) {
                slow.getOutputStream().write(("PUT /photo HTTP/1.1\r\nX-Apple-Session-ID: s\r\n"
                        + "Content-Length: " + largest + "\r\n\r\n").getBytes());
                slow.getOutputStream().write(1);
                slow.getOutputStream().flush();
            }
            // A byte now and then: the photos of another sender are shown meanwhile.
            for (int i = 0; i < 3; i++) {
                assertEquals(200, TestReceiver.exchange(other, photo, new byte[102_400]));
                first.getOutputStream().write(1);
                second.getOutputStream().write(1);
            }
            assertEquals(java.util.List.of("photo", "photo", "photo"), receiver.calls);
            awaitTaken(receiver, 0);

            // Both go as far as a body goes to get its room, and stop there.
            for (Socket slow : new Socket[] {first, second}) {
                slow.getOutputStream().write(new byte[64 * 1024]);
                slow.getOutputStream().flush();
            }
            awaitTaken(receiver, 2L * largest);
            // A quarter of a second is what 64 KiB pay for.
            Thread.sleep(400);
            assertEquals(200, TestReceiver.exchange(other, photo, new byte[102_400]));
            awaitTaken(receiver, largest);
            assertEquals("one room was needed: one connection is cut", 1,
                    (closedByTheReceiver(first) ? 1 : 0) + (closedByTheReceiver(second) ? 1 : 0));
            assertEquals(1, receiver.log.stream().filter(line -> line.equals("Control connection "
                    + "closed: its body came too slowly to keep its room from another")).count());
            assertEquals(4, receiver.calls.size());
        }
    }

    private static java.util.List<String> waitForCalls(TestReceiver receiver, int count)
            throws InterruptedException {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (receiver.calls.size() < count && System.nanoTime() < deadline) Thread.sleep(10);
        return java.util.List.copyOf(receiver.calls);
    }

    private static byte[] audioStream(long compression, long samplesPerFrame)
            throws Exception {
        java.util.Map<String, Object> stream = new java.util.LinkedHashMap<>();
        stream.put("type", 96L);
        stream.put("ct", compression);
        stream.put("sr", 44_100L);
        stream.put("spf", samplesPerFrame);
        return tv.mooncast.receiver.protocol.BplistCodec.write(
                java.util.Map.of("streams", java.util.List.of(stream)));
    }

    /**
     * The length of a frame is a number of the sender's, and it went to the output as it
     * came: the output of the application sizes its buffers by it, and a thousand million
     * uncompressed samples are four gigabytes it then asks for, on a thread nothing catches
     * the failure of. Such a stream is refused like one in a codec that is not decoded, and the session
     * goes on: the stream of an ordinary sender, set up next, is served.
     */
    @Test public void anAudioStreamOfFramesNoSenderHasIsRefusedAndNeverReachesTheOutput()
            throws Exception {
        try (TestReceiver receiver = new TestReceiver();
                Socket sender = receiver.connect(10_000)) {
            assertEquals(200, TestReceiver.exchange(sender,
                    "SETUP rtsp://192.0.2.1/1 RTSP/1.0\r\nCSeq: 1\r\n" + PLIST,
                    tv.mooncast.receiver.protocol.BplistCodec.write(new java.util.LinkedHashMap<>())));
            assertEquals(200, TestReceiver.exchange(sender,
                    "SETUP rtsp://192.0.2.1/1 RTSP/1.0\r\nCSeq: 2\r\n" + PLIST,
                    audioStream(1, 1_000_000_000L)));
            assertEquals(java.util.List.of("session"), receiver.calls);
            assertTrue(receiver.log.toString(),
                    receiver.log.contains("Audio stream in an unsupported format refused"));

            assertEquals(200, TestReceiver.exchange(sender,
                    "SETUP rtsp://192.0.2.1/1 RTSP/1.0\r\nCSeq: 3\r\n" + PLIST,
                    audioStream(2, 352)));
            assertEquals(java.util.List.of("session",
                    "audio ALAC 44100 Hz, 2 ch, 352 samples per frame"), receiver.calls);
        }
    }

    /**
     * {@code first}, then lines of {@code lineBytes} bytes that each give another name, up
     * to {@code length} bytes; the rest, less than a line, is spaces of the last value.
     */
    private static byte[] lines(String first, int length, int lineBytes) {
        byte[] body = new byte[length];
        byte[] start = first.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        System.arraycopy(start, 0, body, 0, start.length);
        int at = start.length;
        for (long number = 0; at + lineBytes <= length; number++) {
            byte[] line = (String.format("%0" + (lineBytes - 2) + "x", number) + ":\n")
                    .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            System.arraycopy(line, 0, body, at, line.length);
            at += line.length;
        }
        java.util.Arrays.fill(body, at, length, (byte) ' ');
        return body;
    }

    /** {@code first}, then {@code more} lines that each give another name. */
    private static byte[] counted(String first, int more) {
        StringBuilder body = new StringBuilder(first);
        for (int i = 0; i < more; i++) body.append('k').append(i).append(": v\n");
        return body.toString().getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    }

    /**
     * The oldest form of a play request is lines of a name and a value, and they were cut
     * and kept whatever their number: the 32 MiB a request may have, in three million
     * lines, took all the memory of a process of 512 MiB within a second and ended the
     * thread of the connection; and one megabyte of lines of five bytes, two hundred
     * thousand names, still cost some forty megabytes for each request, so that a few
     * connections did the same. A sender writes two or three lines: parameters are read
     * only when they are short and few, and refused otherwise before anything is made.
     */
    @Test public void linesOfParametersAreReadOnlyAsShortAndAsFewAsParametersAre()
            throws Exception {
        String text = "Content-Type: text/parameters\r\n";
        String play = "POST /play HTTP/1.1\r\nX-Apple-Session-ID: s\r\n" + text;
        String video = "Content-Location: http://192.0.2.7/video.mp4\n";
        int most = ParameterLines.MAX_BYTES;
        try (TestReceiver receiver = new TestReceiver();
                Socket sender = receiver.connect(60_000)) {
            // 149 790 names in a megabyte, behind the address of a video.
            assertEquals(400, TestReceiver.exchange(sender, play,
                    lines(video, 1024 * 1024 - 1, 7)));
            assertEquals(400, TestReceiver.exchange(sender, play,
                    lines(video, 32 * 1024 * 1024, 11)));
            // Few lines, too long; and short ones, too many.
            assertEquals(400, TestReceiver.exchange(sender, play,
                    lines(video, most + 1, most)));
            assertEquals(400, TestReceiver.exchange(sender, play,
                    counted(video, ParameterLines.MAX_LINES)));
            assertEquals("nothing was played", java.util.List.of(), receiver.calls);

            // The volume of a session: a line, not thousands of them.
            String set = "SET_PARAMETER rtsp://192.0.2.1/1 RTSP/1.0\r\nCSeq: 1\r\n" + text;
            assertEquals(200, TestReceiver.exchange(sender, set,
                    lines("volume: -11.5\r\n", 1024 * 1024 - 1, 7)));
            assertEquals(200, TestReceiver.exchange(sender, set,
                    lines("volume: -11.5\r\n", most + 1, most)));
            assertEquals(200, TestReceiver.exchange(sender, set,
                    counted("volume: -11.5\r\n", ParameterLines.MAX_LINES)));
            assertEquals(200, TestReceiver.exchange(sender,
                    "GET_PARAMETER rtsp://192.0.2.1/1 RTSP/1.0\r\nCSeq: 2\r\n" + text,
                    lines("volume\r\n", 1024 * 1024 + 1, 11)));
            sender.getOutputStream().write(("GET_PARAMETER rtsp://192.0.2.1/1 RTSP/1.0\r\n"
                    + "CSeq: 3\r\n" + text + "Content-Length: 8\r\n\r\nvolume\r\n").getBytes());
            assertEquals("the volume is as it was", "volume: 0.000000", body(sender).trim());

            // Up to both bounds parameters are read as before: far more than senders send.
            assertEquals(200, TestReceiver.exchange(sender, set,
                    counted("volume: -11.5\r\n", ParameterLines.MAX_LINES - 1)));
            sender.getOutputStream().write(("GET_PARAMETER rtsp://192.0.2.1/1 RTSP/1.0\r\n"
                    + "CSeq: 5\r\n" + text + "Content-Length: 8\r\n\r\nvolume\r\n").getBytes());
            assertEquals("volume: -11.500000", body(sender).trim());
            // What a session sets is read up to a length of its own, shorter than the one
            // of a play request, and with it what the log says of it: see TextParameters.
            int mostSet = TextParameters.MAX_BYTES;
            assertTrue(mostSet <= most);
            assertEquals(200, TestReceiver.exchange(sender, set,
                    lines("volume: -7.25\r\n", mostSet, mostSet)));
            sender.getOutputStream().write(("GET_PARAMETER rtsp://192.0.2.1/1 RTSP/1.0\r\n"
                    + "CSeq: 6\r\n" + text + "Content-Length: 8\r\n\r\nvolume\r\n").getBytes());
            assertEquals("volume: -7.250000", body(sender).trim());
            assertEquals(200, TestReceiver.exchange(sender, set,
                    lines("volume: -3\r\n", mostSet + 1, mostSet + 1)));
            sender.getOutputStream().write(("GET_PARAMETER rtsp://192.0.2.1/1 RTSP/1.0\r\n"
                    + "CSeq: 7\r\n" + text + "Content-Length: 8\r\n\r\nvolume\r\n").getBytes());
            assertEquals("volume: -7.250000", body(sender).trim());
            assertEquals(200, TestReceiver.exchange(sender, play,
                    counted(video, ParameterLines.MAX_LINES - 1)));
            assertEquals(200, TestReceiver.exchange(sender, play, lines(video, most, most)));
            assertEquals(java.util.List.of("play", "play"), receiver.calls);
        }
    }

    /**
     * The first line of the next thing the receiver asks for on a channel. The events it
     * reports meanwhile are answered as a sender answers them, and passed over.
     */
    private static String asked(Socket channel) throws Exception {
        java.io.InputStream in = channel.getInputStream();
        while (true) {
            StringBuilder head = new StringBuilder();
            while (!head.toString().endsWith("\r\n\r\n")) {
                int next = in.read();
                if (next < 0) throw new java.io.IOException("The receiver closed the channel");
                head.append((char) next);
            }
            int length = 0;
            for (String line : head.toString().split("\r\n")) {
                if (line.toLowerCase(java.util.Locale.ROOT).startsWith("content-length:")) {
                    length = Integer.parseInt(line.substring(15).trim());
                }
            }
            for (int i = 0; i < length; i++) in.read();
            String first = head.substring(0, head.indexOf("\r\n"));
            if (!first.startsWith("POST /event ")) return first;
            TestReceiver.send(channel, "HTTP/1.1 200 OK\r\n", NOTHING);
        }
    }

    private static void reply(Socket channel, byte[] list) throws Exception {
        TestReceiver.send(channel, "HTTP/1.1 200 OK\r\n" + PLIST, list);
    }

    /** The answer to a request for a photo: three bytes of image, named {@code key}. */
    private static byte[] slide(CraftedPlist list, int key) {
        return list.build(list.dictionary(
                list.text("data"), list.data(new byte[] {1, 2, 3}),
                list.text("info"), list.dictionary(list.text("key"), key)));
    }

    private static boolean logged(TestReceiver receiver, String start) throws Exception {
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (System.nanoTime() < deadline) {
            if (receiver.log.stream().anyMatch(line -> line.startsWith(start))) return true;
            Thread.sleep(10);
        }
        return false;
    }

    /**
     * The photos of a slide show are asked from the sender, and each comes in a list that
     * may be 32 MiB long and names the photo. That name was whatever the list said, written
     * out as a text: a list of 66 KiB in which one text of 65 535 characters is named 511
     * times gave a photo a name of thirty-three million characters, which went to the host
     * and into the log, and took the thread of the show with it where memory was short.
     * The name of a photo is a short text or a number, and the text of a list is bounded
     * whatever its data may be.
     */
    @Test public void aSlideWhoseNameUnfoldsIsNotShownAndANameIsAShortTextOrANumber()
            throws Exception {
        CraftedPlist show = new CraftedPlist();
        byte[] started = show.build(show.dictionary(
                show.text("state"), show.text("playing"),
                show.text("settings"), show.dictionary(
                        show.text("slideDuration"), show.whole(0))));
        try (TestReceiver receiver = new TestReceiver();
                Socket channel = receiver.connect(20_000);
                Socket sender = receiver.connect(20_000)) {
            TestReceiver.send(channel, "POST /reverse HTTP/1.1\r\nUpgrade: PTTH/1.0\r\n"
                    + "Connection: Upgrade\r\nX-Apple-Purpose: slideshow\r\n"
                    + "X-Apple-Session-ID: s\r\n", NOTHING);
            assertEquals(101, TestReceiver.answer(channel));
            assertEquals(200, TestReceiver.exchange(sender,
                    "PUT /slideshows/1 HTTP/1.1\r\nX-Apple-Session-ID: s\r\n" + PLIST, started));

            // Names as senders give them: an identifier, a number.
            assertEquals("GET /slideshows/1/assets/1 HTTP/1.1", asked(channel));
            CraftedPlist first = new CraftedPlist();
            reply(channel, slide(first, first.text("photo-1")));
            assertEquals("GET /slideshows/1/assets/2 HTTP/1.1", asked(channel));
            CraftedPlist second = new CraftedPlist();
            reply(channel, slide(second, second.whole(2)));
            // What is no name: a list, and a text longer than a name is.
            assertEquals("GET /slideshows/1/assets/3 HTTP/1.1", asked(channel));
            CraftedPlist third = new CraftedPlist();
            reply(channel, slide(third, third.list(third.text("a"), third.text("b"))));
            assertEquals("GET /slideshows/1/assets/4 HTTP/1.1", asked(channel));
            CraftedPlist fourth = new CraftedPlist();
            reply(channel, slide(fourth,
                    fourth.text("k".repeat(SlideShow.MAX_KEY_CHARACTERS + 1))));
            // And the name that unfolds: its list is refused, and the show ends there.
            assertEquals("GET /slideshows/1/assets/5 HTTP/1.1", asked(channel));
            CraftedPlist fifth = new CraftedPlist();
            byte[] unfolding = slide(fifth,
                    fifth.unfolding(fifth.text("T".repeat(65_535)), 1, 511));
            assertTrue(unfolding.length + " bytes", unfolding.length < 70_000);
            reply(channel, unfolding);

            assertTrue(receiver.log.toString(),
                    logged(receiver, "Slide show over after 4 photos"));
            assertEquals(java.util.List.of("photo-1", "2", "", ""), receiver.photoKeys);
            assertTrue(receiver.log.toString(),
                    logged(receiver, "Slide show: photo 5 not understood"));
            for (String line : receiver.log) {
                assertTrue("a line of " + line.length() + " characters", line.length() < 8_000);
            }
            assertEquals(200, TestReceiver.exchange(sender,
                    "GET /info RTSP/1.0\r\nCSeq: 2\r\n", NOTHING));
        }
    }

    /** Reads one answer and returns its body. */
    private static String body(Socket socket) throws Exception {
        java.io.InputStream in = socket.getInputStream();
        StringBuilder head = new StringBuilder();
        while (!head.toString().endsWith("\r\n\r\n")) {
            int next = in.read();
            if (next < 0) throw new java.io.IOException("The receiver closed the connection");
            head.append((char) next);
        }
        int length = 0;
        for (String line : head.toString().split("\r\n")) {
            if (line.toLowerCase(java.util.Locale.ROOT).startsWith("content-length:")) {
                length = Integer.parseInt(line.substring(15).trim());
            }
        }
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < length; i++) body.append((char) in.read());
        return body.toString();
    }

    /**
     * A SETUP names its streams in a list, and each one named closed the stream of its
     * kind before it and opened another: ports, threads, and the output of the host made
     * and unmade. One request of 2174 bytes that named a sound stream 1024 times had the
     * output set up 1024 times on the thread of the connection, then was answered 400, its
     * answer being too long to write, with the last of the streams left open. A sender
     * names one stream, or two: past eight the request is refused before anything opens.
     */
    @Test public void aSetupThatNamesAThousandStreamsOpensNone() throws Exception {
        CraftedPlist list = new CraftedPlist();
        int stream = list.dictionary(list.text("type"), list.whole(96),
                list.text("ct"), list.whole(2));
        byte[] thousand = list.build(list.dictionary(list.text("streams"),
                list.unfolding(stream, 1, 1024)));
        CraftedPlist few = new CraftedPlist();
        int sound = few.dictionary(few.text("type"), few.whole(96), few.text("ct"), few.whole(2));
        byte[] nine = few.build(few.dictionary(few.text("streams"),
                few.unfolding(sound, 1, ControlConnection.MAX_STREAMS_PER_SETUP + 1)));
        byte[] eight = few.build(few.dictionary(few.text("streams"),
                few.unfolding(sound, 1, ControlConnection.MAX_STREAMS_PER_SETUP)));

        try (TestReceiver receiver = new TestReceiver();
                Socket sender = receiver.connect(30_000)) {
            // As the first request of a connection: no session opens for it either.
            assertEquals(400, TestReceiver.exchange(sender,
                    "SETUP rtsp://192.0.2.1/1 RTSP/1.0\r\nCSeq: 1\r\n" + PLIST, thousand));
            assertEquals(java.util.List.of(), receiver.calls);
            assertEquals(200, TestReceiver.exchange(sender,
                    "SETUP rtsp://192.0.2.1/1 RTSP/1.0\r\nCSeq: 2\r\n" + PLIST,
                    tv.mooncast.receiver.protocol.BplistCodec.write(new java.util.LinkedHashMap<>())));
            assertEquals(400, TestReceiver.exchange(sender,
                    "SETUP rtsp://192.0.2.1/1 RTSP/1.0\r\nCSeq: 3\r\n" + PLIST, thousand));
            assertEquals(400, TestReceiver.exchange(sender,
                    "SETUP rtsp://192.0.2.1/1 RTSP/1.0\r\nCSeq: 4\r\n" + PLIST, nine));
            assertEquals(java.util.List.of("session"), receiver.calls);

            // Up to the bound each is served, as before.
            assertEquals(200, TestReceiver.exchange(sender,
                    "SETUP rtsp://192.0.2.1/1 RTSP/1.0\r\nCSeq: 5\r\n" + PLIST, eight));
            assertEquals(1 + ControlConnection.MAX_STREAMS_PER_SETUP, receiver.calls.size());
        }
    }
}
