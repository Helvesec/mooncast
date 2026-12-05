package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/**
 * The size of the pictures a video read from its address is decoded in, among the
 * qualities of its playlist: the rule, with numbers, and where Media3Player hands it to
 * media3, read from the source.
 */
public class PictureSizesTest {
    /** A Philips 55OLED807 (MediaTek), 20 November. */
    private static final PictureSizes.Size TELEVISION =
            PictureSizes.fixedScreen(true, 3840, 2160);
    /** A television of 1920x1080, as the one of the bench. */
    private static final PictureSizes.Size FULL_HD = PictureSizes.fixedScreen(true, 1920, 1080);

    /** A playlist of X held upright, up to the quality the decoder of the television refused. */
    private static final List<PictureSizes.Size> UPRIGHT =
            sizes(320, 568, 480, 852, 720, 1280, 1080, 1920, 2160, 3840);
    /** Its pictures as media3 names their kind. */
    private static final String AVC = "video/avc";
    /** Its qualities as media3 lists them. */
    private static final List<PictureSizes.Quality> LISTED = qualities(UPRIGHT);

    @Test public void aTelevisionTakesUpToTheLeastQualityThatFillsItsPictureAsShown() {
        String[][] table = {
            // screen, qualities of the playlist                 chosen at the most
            // The video of the incident: 1080x1920 does not fill 1215x2160, the refusal reads it.
            {"3840x2160", "320x568 480x852 720x1280 1080x1920 2160x3840", "2160x3840"},
            {"3840x2160", "1080x1920 1440x2560 2160x3840", "1440x2560"},
            {"3840x2160", "640x360 1280x720 1920x1080 3840x2160", "3840x2160"},
            {"3840x2160", "720x720 1080x1080 2160x2160", "2160x2160"},
            // Wider than the screen and filling it: a bound of the screen took 1920x1080.
            {"3840x2160", "1280x720 1920x1080 4096x2160", "4096x2160"},
            // A single file: there is nothing else to take.
            {"3840x2160", "2160x3840", "2160x3840"},
            // Both fill the picture shown: the least of them.
            {"3840x2160", "2160x3840 2880x5120", "2160x3840"},
            // The qualities of X on a television of 1920x1080: a bound of the screen took 480x852.
            {"1920x1080", "320x568 480x852 720x1280 1080x1920", "720x1280"},
            // The upright scene of the bench: a bound of the screen took 540x960.
            {"1920x1080", "540x960 720x1280 1080x1920", "720x1280"},
            {"1920x1080", "1280x720 1920x1088", "1920x1088"},
            {"1920x1080", "640x360 1280x720 1920x1080 3840x2160", "1920x1080"},
        };
        for (String[] row : table) {
            PictureSizes.Size screen = parse(row[0]).get(0);
            assertEquals(row[0] + " " + row[1], row[2], PictureSizes.largestWithin(
                    parse(row[1]), PictureSizes.fixedScreen(true, screen.width, screen.height))
                    .toString());
        }
        assertEquals("2160x3840", PictureSizes.largestWithin(UPRIGHT, TELEVISION).toString());
    }

    /** A television does not turn: a picture held upright is shown upright on it. */
    @Test public void theScreenOfATelevisionShowsAPictureAsItIs() {
        assertEquals("3840x2160", TELEVISION.toString());
        assertEquals("1215x2160", PictureSizes.shownOn(TELEVISION,
                PictureSizes.size(2160, 3840)).toString());
        assertEquals("608x1080", PictureSizes.shownOn(FULL_HD,
                PictureSizes.size(540, 960)).toString());
        assertEquals("3840x2160", PictureSizes.shownOn(TELEVISION,
                PictureSizes.size(1920, 1080)).toString());
        assertEquals("3840x2025", PictureSizes.shownOn(TELEVISION,
                PictureSizes.size(4096, 2160)).toString());
        // Within 2 %: 2116 lines of 2160 fill it, 1920 do not.
        PictureSizes.Size shown = PictureSizes.size(1215, 2160);
        assertTrue(PictureSizes.size(2160, 3840).fills(shown));
        assertTrue(PictureSizes.size(1191, 2117).fills(shown));
        assertTrue(!PictureSizes.size(1080, 1920).fills(shown));
        assertTrue(!PictureSizes.size(1189, 2160).fills(shown));
        assertEquals("takes the qualities up to the least that fills its picture as shown on "
                + "3840x2160, the screen of this television, which does not turn",
                PictureSizes.told(true, TELEVISION));
    }

    /** A telephone or a tablet turns: media3 chooses as it does by itself. */
    @Test public void aTelephoneOrATabletIsToldNothing() {
        assertNull(PictureSizes.fixedScreen(false, 1080, 2400));
        assertNull(PictureSizes.fixedScreen(false, 2560, 1600));
        assertEquals("2160x3840", PictureSizes.largestWithin(UPRIGHT, null).toString());
        assertEquals("takes the qualities as media3 does by itself: the screen of a telephone "
                + "or a tablet turns", PictureSizes.told(false, null));
        // A television whose screen says no size is told nothing either.
        assertNull(PictureSizes.fixedScreen(true, 0, 0));
        assertNull(PictureSizes.fixedScreen(true, -1, 2160));
        assertEquals("takes the qualities as media3 does by itself: the screen of this "
                + "television says no size", PictureSizes.told(true, null));
    }

    @Test public void aQualityOfNoSizeIsNotTaken() {
        assertEquals("720x1280", PictureSizes.largestWithin(
                sizes(-1, -1, 720, 1280), TELEVISION).toString());
        assertNull(PictureSizes.largestWithin(sizes(-1, -1), TELEVISION));
        assertNull(PictureSizes.largestWithin(new ArrayList<>(), TELEVISION));
    }

    /** Media3Player tells media3 that the screen of a television does not turn. */
    @Test public void media3IsToldTheScreenDoesNotTurn() throws IOException {
        String player = source("Media3Player.java");
        assertTrue(player.contains("Point screen = Util.getCurrentDisplayModeSize(app); "
                + "boolean television = ThisDevice.isTelevision(app); "
                + "PictureSizes.Size fixed = PictureSizes.fixedScreen(television, "
                + "screen.x, screen.y);"));
        assertTrue(player.contains("log.info(\"Player: media3 \" + "
                + "PictureSizes.told(television, fixed));"));
        assertTrue(player.contains("if (screen != null) { player.setTrackSelectionParameters("
                + "player.getTrackSelectionParameters().buildUpon() "
                + ".setViewportSizeToPhysicalDisplaySize(false).build()); }"));
        assertTrue(!player.contains("setMaxVideoSize"));
    }

    /**
     * The kind of device is the one the app reads everywhere else, a bench's kind included:
     * a bench that takes the device for a telephone sees the player of a telephone.
     */
    @Test public void thePlayerTakesTheKindOfDeviceTheAppDecides() throws IOException {
        String player = source("Media3Player.java");
        assertTrue(!player.contains("UiModeManager"));
        assertTrue(!player.contains("FEATURE_LEANBACK"));
        assertTrue(player.contains("ThisDevice.isTelevision(app)"));
        String device = source("../ThisDevice.java");
        assertTrue(device.contains("DeviceKind imposed = BenchRun.options().deviceKind; "
                + "if (imposed != null) return imposed;"));
        assertTrue(device.contains("public static boolean isTelevision(Context context) { "
                + "return kind(context) == DeviceKind.TELEVISION; }"));
    }

    /** The video of the incident: refused in 2160x3840, it is read again in 1080x1920. */
    @Test public void aQualityTheDecoderRefusedIsLeftForTheNextLargest() {
        PictureSizes.Tries video = new PictureSizes.Tries(new PictureSizes.Refused());
        assertTrue(video.decodes(AVC, 2160, 3840));
        assertEquals("1080x1920", video.refusal(4003, avc(2160, 3840), LISTED, TELEVISION)
                .toString());
        // For this video it is put behind every other, and so is anything larger both ways.
        assertTrue(!video.decodes(AVC, 2160, 3840));
        assertTrue(!video.decodes(AVC, 2176, 3840));
        assertTrue(!video.decodes(AVC, 4320, 7680));
        assertTrue(video.decodes(AVC, 3840, 2160));
        assertTrue(video.decodes(AVC, 2160, 2160));
        assertTrue(video.decodes(AVC, 1080, 1920));
        // Pictures of no known size are not kept from the decoder.
        assertTrue(video.decodes(AVC, -1, -1));
        // Refused again in the next quality, then in the next: the least is the last.
        assertEquals("720x1280", video.refusal(4003, avc(1080, 1920), LISTED, TELEVISION)
                .toString());
        assertEquals("480x852", video.refusal(4003, avc(720, 1280), LISTED, TELEVISION)
                .toString());
        assertEquals("320x568", video.refusal(4003, avc(480, 852), LISTED, TELEVISION)
                .toString());
        assertNull(video.refusal(4003, avc(320, 568), LISTED, TELEVISION));
    }

    @Test public void eachRefusalOfADecoderIsTriedAgainButNoOther() {
        String[][] table = {
            // media3 error, refused, what is read next ("-": the video is given up)
            {"4003", "2160x3840", "1080x1920"},  // decoding failed, as on the television
            {"4001", "2160x3840", "1080x1920"},  // no decoder could be set up for it
            {"4004", "2160x3840", "1080x1920"},  // beyond what the decoder says it does
            {"4005", "2160x3840", "-"},          // no decoder of that kind: no size helps
            {"4006", "2160x3840", "-"},          // the system took the decoder back
            {"2001", "2160x3840", "-"},          // the network
            {"4003", "-1x-1", "-"},              // no pictures: the sound, say
        };
        for (String[] row : table) {
            PictureSizes.Refused refused = new PictureSizes.Refused();
            PictureSizes.Tries video = new PictureSizes.Tries(refused);
            PictureSizes.Size size = parse(row[1]).get(0);
            PictureSizes.Size next = video.refusal(Integer.parseInt(row[0]),
                    avc(size.width, size.height), LISTED, TELEVISION);
            assertEquals(row[0] + " " + row[1], row[2], next == null ? "-" : next.toString());
            // Only what is tried again is kept from this video, and nothing yet from the next.
            assertEquals(row[0] + " " + row[1], row[2].equals("-"),
                    video.decodes(AVC, 2160, 3840));
            assertTrue(row[0] + " " + row[1], refused.decodes(AVC, 2160, 3840));
        }
    }

    /**
     * What a video keeps from the next ones of the process: the sizes refused before any
     * picture of them was drawn, once a smaller quality of the same video is drawn; for
     * pictures of their kind, and every size at least as wide and as tall.
     */
    @Test public void onlyWhatTheDecoderIsSeenNotToDecodeIsKeptForTheNextVideos() {
        String[][] table = {
            // what happens to one video, in order    kept for the next videos ("-": none)
            // The incident: refused at its first pictures, then drawn in the next quality.
            {"refused 2160x3840, drawn 1080x1920", "2160x3840"},
            // Not yet known while nothing smaller is drawn.
            {"refused 2160x3840", "-"},
            // Two refused before a third is drawn: both are the decoder's.
            {"refused 2160x3840, refused 1080x1920, drawn 720x1280", "2160x3840 1080x1920"},
            // Refused in every quality: no decoder was seen to work, the card is shown.
            {"refused 2160x3840, refused 1080x1920, refused 720x1280, refused 480x852, "
                    + "refused 320x568, drawn 320x568", "-"},
            // Given up when refused again in the same size: what it was refused in goes too.
            {"refused 2160x3840, refused 2160x3840, drawn 1080x1920", "-"},
            // Drawn only in a size it was refused in, or larger: no smaller quality worked.
            {"refused 1080x1920, drawn 2160x3840", "-"},
            // Refused while it played in that size: a failure of that video, read smaller once.
            {"drawn 1080x1920, refused 1080x1920, drawn 720x1280", "-"},
            {"drawn 2160x3840, refused 2160x3840, drawn 1080x1920", "-"},
            // Drawn before in a smaller quality, refused at the first pictures of a larger.
            {"drawn 1080x1920, refused 2160x3840, drawn 1080x1920", "2160x3840"},
            // Drawn later in the size refused: its decoder decodes it after all.
            {"refused 2160x3840, drawn 1080x1920, drawn 2160x3840", "-"},
        };
        for (String[] row : table) {
            PictureSizes.Refused refused = new PictureSizes.Refused();
            PictureSizes.Tries video = new PictureSizes.Tries(refused);
            for (String step : row[0].split(", ")) {
                PictureSizes.Size size = parse(step.split(" ")[1]).get(0);
                if (step.startsWith("refused")) {
                    video.refusal(4003, avc(size.width, size.height), LISTED, TELEVISION);
                } else {
                    video.drawn(AVC, size);
                }
            }
            List<String> kept = new ArrayList<>();
            for (PictureSizes.Size size : UPRIGHT) {
                if (!refused.decodes(AVC, size.width, size.height)) kept.add(size.toString());
            }
            List<String> expected = new ArrayList<>();
            for (PictureSizes.Size size : UPRIGHT) {
                for (String least : row[1].split(" ")) {
                    PictureSizes.Size one = least.equals("-") ? null : parse(least).get(0);
                    if (one != null && size.width >= one.width && size.height >= one.height
                            && !expected.contains(size.toString())) {
                        expected.add(size.toString());
                    }
                }
            }
            assertEquals(row[0], expected, kept);
            // Another kind of pictures is another decoder.
            assertTrue(row[0], refused.decodes("video/hevc", 2160, 3840));
        }
    }

    /** The next video of the process does not pay for the same refusal; a new process does. */
    @Test public void aSizeKeptInThisProcessIsLeftOutOfTheNextVideoAtOnce() {
        PictureSizes.Refused refused = new PictureSizes.Refused();
        PictureSizes.Tries first = new PictureSizes.Tries(refused);
        assertEquals("1080x1920", first.refusal(4003, avc(2160, 3840), LISTED, TELEVISION)
                .toString());
        List<PictureSizes.Quality> kept = first.drawn(AVC, PictureSizes.size(1080, 1920));
        assertEquals("[2160x3840]", kept.toString());
        assertEquals("video/avc 2160x3840 and larger, which its decoder refused, left out of "
                + "the next videos until pictures as large are drawn",
                PictureSizes.keptFromNext(kept));
        // Told once.
        assertEquals("[]", first.drawn(AVC, PictureSizes.size(1080, 1920)).toString());
        assertNull(PictureSizes.keptFromNext(first.drawn(AVC, PictureSizes.size(720, 1280))));
        // What the renderer of pictures says of each quality of the next video.
        PictureSizes.Tries next = new PictureSizes.Tries(refused);
        assertTrue(!next.decodes(AVC, 2160, 3840));
        assertTrue(next.decodes(AVC, 1080, 1920));
        assertTrue(next.decodes(AVC, 3840, 2160));
        assertTrue(next.decodes("video/hevc", 2160, 3840));
        // A kind not known is kept from nothing.
        assertTrue(next.decodes(null, 2160, 3840));
        // A new process starts with nothing refused.
        assertTrue(PictureSizes.REFUSED != refused);
        assertTrue(new PictureSizes.Refused().decodes(AVC, 2160, 3840));
    }

    /**
     * A size kept from the next videos is kept until pictures of its kind as wide and as
     * tall are drawn, by any video: then its decoder decodes it, and it is taken back.
     */
    @Test public void aSizeKeptIsTakenBackOncePicturesAsLargeAreDrawn() {
        PictureSizes.Refused refused = new PictureSizes.Refused();
        PictureSizes.Tries first = new PictureSizes.Tries(refused);
        assertEquals("1080x1920", first.refusal(4003, avc(2160, 3840), LISTED, TELEVISION)
                .toString());
        assertEquals("[2160x3840]", first.drawn(AVC, PictureSizes.size(1080, 1920)).toString());
        // The next videos of the morning of the incident: none of them takes it back.
        PictureSizes.Tries next = new PictureSizes.Tries(refused);
        for (PictureSizes.Size size : sizes(406, 720, 576, 1024, 640, 1280, 720, 720, 720,
                1280, 1920, 1080, 2160, 2160, 3840, 2160)) {
            next.drawn(AVC, size);
        }
        // Nor pictures of another kind, or of a kind not known.
        next.drawn("video/hevc", PictureSizes.size(2160, 3840));
        next.drawn(null, PictureSizes.size(2160, 3840));
        assertTrue(!refused.decodes(AVC, 2160, 3840));
        assertTrue(!refused.decodes(AVC, 4320, 7680));
        // Pictures of its kind as large, of another video: decoded, and larger ones too.
        next.drawn(AVC, PictureSizes.size(2176, 3840));
        assertTrue(refused.decodes(AVC, 2160, 3840));
        assertTrue(refused.decodes(AVC, 4320, 7680));
    }

    /**
     * The log says a size kept from the next videos until pictures as large are drawn, and
     * says it once they are, as the size is offered again. It said "while the app runs", and
     * nothing of a size taken back.
     */
    @Test public void theLogSaysASizeKeptAndTakenBack() {
        PictureSizes.Refused refused = new PictureSizes.Refused();
        PictureSizes.Tries first = new PictureSizes.Tries(refused);
        first.refusal(4003, avc(2160, 3840), LISTED, TELEVISION);
        assertEquals("video/avc 2160x3840 and larger, which its decoder refused, left out of "
                + "the next videos until pictures as large are drawn",
                first.drawnNews(AVC, PictureSizes.size(1080, 1920)));
        PictureSizes.Tries next = new PictureSizes.Tries(refused);
        assertNull(next.drawnNews(AVC, PictureSizes.size(1080, 1920)));
        assertEquals("video/avc 2160x3840, offered to the next videos again",
                next.drawnNews(AVC, PictureSizes.size(2176, 3840)));
        assertTrue(refused.decodes(AVC, 2160, 3840));
        assertNull("said once", next.drawnNews(AVC, PictureSizes.size(2176, 3840)));
    }

    /** Pictures of a kind not known are refused for that video, and kept from no other. */
    @Test public void aRefusalOfAKindNotKnownIsKeptForThatVideoAlone() {
        PictureSizes.Refused refused = new PictureSizes.Refused();
        PictureSizes.Tries video = new PictureSizes.Tries(refused);
        assertEquals("1080x1920", video.refusal(4003, PictureSizes.quality(null, 2160, 3840),
                LISTED, TELEVISION).toString());
        assertTrue(!video.decodes(AVC, 2160, 3840));
        assertEquals("[]", video.drawn(AVC, PictureSizes.size(1080, 1920)).toString());
        assertTrue(refused.decodes(AVC, 2160, 3840));
    }

    /** A file of one quality refused is given up at once, and again the next time: no loop. */
    @Test public void aFileOfOneQualityRefusedIsGivenUp() {
        PictureSizes.Refused refused = new PictureSizes.Refused();
        List<PictureSizes.Quality> file = qualities(sizes(2160, 3840));
        PictureSizes.Tries video = new PictureSizes.Tries(refused);
        assertNull(video.refusal(4003, avc(2160, 3840), file, TELEVISION));
        assertNull(video.refusal(4003, avc(2160, 3840), file, TELEVISION));
        assertNull(new PictureSizes.Tries(refused).refusal(4003, avc(2160, 3840), file,
                TELEVISION));
        assertTrue(refused.decodes(AVC, 2160, 3840));
    }

    /** A size refused twice for one video gives it up: it is tried once. */
    @Test public void aSizeIsTriedOnceForAVideo() {
        PictureSizes.Tries video = new PictureSizes.Tries(new PictureSizes.Refused());
        List<PictureSizes.Quality> file = qualities(sizes(1080, 1920, 2160, 3840));
        assertEquals("1080x1920", video.refusal(4003, avc(2160, 3840), file, null).toString());
        assertNull(video.refusal(4003, avc(2160, 3840), file, null));
    }

    /**
     * A playlist that says 2160x3840 of pictures of 2176x3840: the quality refused is the
     * one media3 calls by the same name, and it is left out in the size the list says,
     * which media3 chooses by.
     */
    @Test public void aQualityIsRefusedInTheSizeItsListSays() {
        PictureSizes.Refused refused = new PictureSizes.Refused();
        PictureSizes.Tries video = new PictureSizes.Tries(refused);
        List<PictureSizes.Quality> said = new ArrayList<>();
        said.add(PictureSizes.quality("0", AVC, 1080, 1920));
        said.add(PictureSizes.quality("1", AVC, 2160, 3840));
        assertEquals("1080x1920", video.refusal(4003, PictureSizes.quality("1", AVC, 2176, 3840),
                said, TELEVISION).toString());
        assertTrue(!video.decodes(AVC, 2160, 3840));
        assertTrue(!video.decodes(AVC, 2176, 3840));
        // Kept for the next videos in both sizes, once 1080x1920 is drawn.
        assertEquals("[2176x3840, 2160x3840]",
                video.drawn(AVC, PictureSizes.size(1080, 1920)).toString());
        assertTrue(!refused.decodes(AVC, 2160, 3840));
        // Pictures media3 calls nothing, or by a name the list has not, are refused in their
        // own size alone.
        PictureSizes.Tries unnamed = new PictureSizes.Tries(new PictureSizes.Refused());
        assertEquals("2160x3840", unnamed.refusal(4003, avc(2176, 3840), said, TELEVISION)
                .toString());
        PictureSizes.Tries other = new PictureSizes.Tries(new PictureSizes.Refused());
        assertEquals("2160x3840", other.refusal(4003, PictureSizes.quality("7", AVC, 2176,
                3840), said, TELEVISION).toString());
        // The size the list says is kept for the next videos only when it says about the
        // pictures refused; far from them it is left out of that video alone.
        String[][] table = {
            // said of the quality, its pictures refused   kept for the next videos
            {"3840x2160", "3904x2160", "[3904x2160, 3840x2160]"},  // 64 pixels, within 2 %
            {"640x360", "640x368", "[640x368, 640x360]"},          // 8 pixels, beyond 2 %
            {"640x360", "1920x1080", "[1920x1080]"},               // much smaller
            {"3840x2160", "2160x3840", "[2160x3840]"},             // turned
            // At the bounds: 2 % of the larger side, 16 pixels, and both sides near.
            {"3840x2160", "3918x2160", "[3918x2160, 3840x2160]"},  // 78 pixels, 2 % of 3918
            {"3840x2160", "3920x2160", "[3920x2160]"},             // 80 pixels, beyond 2 %
            {"640x360", "640x376", "[640x376, 640x360]"},          // 16 pixels
            {"640x360", "640x377", "[640x377]"},                   // 17 pixels
            {"1920x1080", "1920x2160", "[1920x2160]"},             // one side the same
        };
        for (String[] row : table) {
            PictureSizes.Size listed = parse(row[0]).get(0);
            PictureSizes.Size pictures = parse(row[1]).get(0);
            List<PictureSizes.Quality> list = new ArrayList<>();
            list.add(PictureSizes.quality("0", AVC, 320, 180));
            list.add(PictureSizes.quality("1", AVC, listed.width, listed.height));
            PictureSizes.Tries one = new PictureSizes.Tries(new PictureSizes.Refused());
            assertEquals(row[1], "320x180", one.refusal(4003, PictureSizes.quality("1", AVC,
                    pictures.width, pictures.height), list, null).toString());
            assertTrue(row[1], !one.decodes(AVC, listed.width, listed.height));
            assertEquals(row[1], row[2], one.drawn(AVC, PictureSizes.size(320, 180)).toString());
        }
    }

    /**
     * A quality left for a video is one this device was not seen not to decode either: a
     * size kept by an earlier video of the process, of another shape than the one refused,
     * leaves out what it covers.
     */
    @Test public void aQualityLeftIsOneThisDeviceDecodes() {
        String[][] table = {
            // kept by an earlier video, refused now        read next
            {"-", "2160x3840", "1080x1920"},
            // A square, 1080x1080: 1080x1920 covers it, 720x1280 does not.
            {"1080x1080", "2160x3840", "720x1280"},
            // A wide one, 1280x720: no quality held upright covers it.
            {"1280x720", "2160x3840", "1080x1920"},
            // Kept for pictures of another kind: these decode.
            {"hevc 1080x1080", "2160x3840", "1080x1920"},
            // Everything smaller kept: the video is given up.
            {"320x568", "2160x3840", "-"},
        };
        for (String[] row : table) {
            PictureSizes.Refused refused = new PictureSizes.Refused();
            if (!row[0].equals("-")) {
                String[] kept = row[0].split(" ");
                PictureSizes.Size size = parse(kept[kept.length - 1]).get(0);
                refused.add(kept.length > 1 ? "video/hevc" : AVC, size);
            }
            PictureSizes.Size refusedNow = parse(row[1]).get(0);
            PictureSizes.Size next = new PictureSizes.Tries(refused).refusal(4003,
                    avc(refusedNow.width, refusedNow.height), LISTED, TELEVISION);
            assertEquals(row[0], row[2], next == null ? "-" : next.toString());
        }
    }

    /** A telephone or a tablet is told no screen: the largest quality left is read. */
    @Test public void aTelephoneReadsTheLargestQualityLeft() {
        PictureSizes.Tries video = new PictureSizes.Tries(new PictureSizes.Refused());
        assertEquals("1080x1920", video.refusal(4003, avc(2160, 3840), LISTED, null).toString());
    }

    /**
     * The renderer of pictures says a size the video was refused in, or that this device
     * does not decode, exceeds what it decodes, which puts it behind every other;
     * Media3Player reads the video again after a refusal, keeps the qualities of its video
     * as media3 lists them, and tells the sizes it draws once the video is loaded.
     */
    @Test public void media3IsToldOfARefusalAndTheVideoIsReadAgain() throws IOException {
        String renderers = source("Media3Renderers.java");
        assertTrue(renderers.contains("int said = super.supportsFormat(decoders, format); "
                + "if (RendererCapabilities.getFormatSupport(said) != C.FORMAT_HANDLED "
                + "|| sizes.decodes(format.sampleMimeType, format.width, format.height)) { "
                + "return said; } return said & ~RendererCapabilities.FORMAT_SUPPORT_MASK "
                + "| C.FORMAT_EXCEEDS_CAPABILITIES;"));
        assertTrue(renderers.contains("out.add(new EvenSized(sizes, "));
        assertTrue(!renderers.contains("REFUSED"));
        String player = source("Media3Player.java");
        assertTrue(player.contains("private final PictureSizes.Tries sizes = "
                + "new PictureSizes.Tries(PictureSizes.REFUSED);"));
        assertTrue(player.contains("new Media3Renderers(context, sizes)"));
        assertTrue(player.contains("PictureSizes.Quality refused = refusedPictures(error); "
                + "PictureSizes.Size next = sizes.refusal(error.errorCode, refused, qualities, "
                + "screen); if (next != null) {"));
        assertTrue(player.contains("course.loadsAgain(); player.prepare(); return; }"));
        // After the two that were there: a file read as a playlist, a stream gone ahead.
        assertTrue(player.indexOf("ERROR_CODE_BEHIND_LIVE_WINDOW")
                < player.indexOf("refusedPictures(error)"));
        assertTrue(player.indexOf("refusedPictures(error)")
                < player.indexOf("reports.onError(Failures.ofMedia3("));
        assertTrue(player.contains("@Override public void onTracksChanged(Tracks tracks) { "
                + "if (released) return; List<PictureSizes.Quality> listed = qualities(tracks); "
                + "if (!listed.isEmpty()) qualities = listed; tellChosen(tracks); }"));
        assertTrue(player.contains("@Override public void onRenderedFirstFrame() { "
                + "if (released) return; course.pictureDrawn(); picturesDrawn(); }"));
        assertTrue(player.contains("if (shown[0] > 0) reports.onPictureSize(shown[0], shown[1]); "
                + "picturesDrawn(); }"));
        assertTrue(player.contains("Format pictures = player.getVideoFormat(); "
                + "if (!course.isLoaded() || pictures == null) return; "
                + "String said = sizes.drawnNews(pictures.sampleMimeType, "
                + "PictureSizes.size(pictures.width, pictures.height)); if (said != null) { "
                + "reports.onNews(PlayerNews.QUALITY, pictures.width + \"x\" + pictures.height "
                + "+ \", drawn: \" + said); }"));
    }

    static List<PictureSizes.Size> sizes(int... widthsAndHeights) {
        List<PictureSizes.Size> out = new ArrayList<>();
        for (int i = 0; i < widthsAndHeights.length; i += 2) {
            out.add(PictureSizes.size(widthsAndHeights[i], widthsAndHeights[i + 1]));
        }
        return out;
    }

    /** Qualities of AVC pictures of these sizes. */
    static List<PictureSizes.Quality> qualities(List<PictureSizes.Size> sizes) {
        List<PictureSizes.Quality> out = new ArrayList<>();
        for (PictureSizes.Size size : sizes) out.add(avc(size.width, size.height));
        return out;
    }

    static PictureSizes.Quality avc(int width, int height) {
        return PictureSizes.quality(AVC, width, height);
    }

    private static List<PictureSizes.Size> parse(String row) {
        List<PictureSizes.Size> out = new ArrayList<>();
        for (String size : row.split(" ")) {
            String[] two = size.split("x");
            out.add(PictureSizes.size(Integer.parseInt(two[0]), Integer.parseInt(two[1])));
        }
        return out;
    }

    static String source(String file) throws IOException {
        return new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/media/" + file).toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
    }
}
