package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.protocol.PairedSenders;
import tv.mooncast.receiver.protocol.PairingCodeListener;

/** The test sender as it is run on a bench, when it pairs by the code on the screen. */
public final class FakeSenderMainCodeTest {
    @Rule public final Timeout limit = Timeout.seconds(60);
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final PairedSenders memory = PairedSenders.inMemory();
    private final CodePairingTest.SteppedClock clock = new CodePairingTest.SteppedClock();
    private volatile String shown;
    /** Where whoever reads the screen writes the code down; null when nobody does. */
    private volatile File written;
    private ReceiverFixture fixture;
    private File clip;

    @Before public void start() throws Exception {
        fixture = new ReceiverFixture(builder -> builder.pairingClock(clock)
                .pairedSenders(memory).requirePairingCode(true)
                .pairingCodes(new PairingCodeListener() {
                    @Override public void onCodeShown(String code) {
                        shown = code;
                        File file = written;
                        if (file == null) return;
                        try {
                            Files.write(file.toPath(), (code + "\n").getBytes(
                                    StandardCharsets.US_ASCII));
                        } catch (java.io.IOException failure) {
                            throw new IllegalStateException(failure);
                        }
                    }

                    @Override public void onCodeHidden() {
                        shown = null;
                    }
                }));
        clip = folder.newFile("clip.h264");
        try (InputStream in = TestClip.class.getResourceAsStream(
                "testsrc2-640x360-30fps-3s.h264")) {
            Files.write(clip.toPath(), in.readAllBytes());
        }
    }

    @After public void stop() {
        fixture.close();
    }

    @Test public void theCodeReadOnTheScreenPairsThenTheSameSenderComesBackWithoutOne()
            throws Exception {
        written = new File(folder.getRoot(), "code.txt");
        File identity = new File(folder.getRoot(), "sender.key");
        assertEquals(text(), 0, run("--pair-code-file", written.getPath(), "--identity",
                identity.getPath()));
        assertTrue(text(), text().contains("Paired by the code"));
        assertEquals(1, memory.size());
        assertEquals(15, fixture.sink.videoFrameCount());

        assertEquals(text(), 0, run("--identity", identity.getPath(), "--no-pair-setup"));
        assertEquals(30, fixture.sink.videoFrameCount());
        assertEquals(1, memory.size());
    }

    @Test public void aSenderThatAsksForACodeAndLeavesComesBackLaterWithIt() throws Exception {
        assertEquals(text(), 0, run("--code-request-only"));
        String code = shown;
        assertTrue("a code is on screen after the sender left: " + text(), code != null);
        assertEquals(0, fixture.sink.videoFrameCount());
        // The code is typed for fifteen seconds; the sender then connects again.
        clock.now += 15_000;
        assertEquals(text(), 0, run("--pair-code", code, "--code-already-shown"));
        assertTrue(text(), text().contains("Paired by the code"));
        assertTrue(text(), !text().contains("The receiver was asked to show a pairing code\n"));
        assertEquals(1, memory.size());
        assertEquals(15, fixture.sink.videoFrameCount());
    }

    @Test public void aWrongCodeEndsTheRunWithoutASession() throws Exception {
        // The code is not known before it is shown: two runs, and at most one hits it.
        int refused = 0;
        for (String guess : List.of("0000", "0001")) {
            out.reset();
            if (run("--pair-code", guess) == 1 && text().contains("The code was refused")) {
                refused++;
            }
        }
        assertTrue(text(), refused >= 1);
        assertTrue("no picture came from a refused sender",
                fixture.sink.videoFrameCount() == 0 || refused == 1);
    }

    @Test public void aSenderThatNeverPairedIsTurnedAway() throws Exception {
        SenderException refused = org.junit.Assert.assertThrows(SenderException.class,
                () -> run());
        assertEquals(0, fixture.sink.videoFrameCount());
        // What it is told says what to do about it: the code, or a receiver without it.
        assertTrue(refused.getMessage(), refused.getMessage().contains("requires the code"));
    }

    private int run(String... options) throws Exception {
        List<String> args = new ArrayList<>(List.of(fixture.host(),
                Integer.toString(fixture.receiver.port()), clip.getPath(), "0.25", "60",
                "--no-audio"));
        args.addAll(List.of(options));
        return FakeSenderMain.run(args.toArray(new String[0]),
                new PrintStream(out, true, "UTF-8"), new PrintStream(new ByteArrayOutputStream()));
    }

    private String text() {
        return new String(out.toByteArray(), StandardCharsets.UTF_8) + "\n" + fixture.log();
    }
}
