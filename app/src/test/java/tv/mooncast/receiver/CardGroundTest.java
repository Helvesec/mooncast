package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.Test;
import tv.mooncast.receiver.CardGround.Card;

/**
 * What each card lies on, said by one rule for all of them, and the permission to display over other apps, asked of Android in one place.
 */
public class CardGroundTest {
    private static final MirrorScreenAccess[] NOT_GRANTED =
            {MirrorScreenAccess.CAN_BE_GRANTED, MirrorScreenAccess.UNAVAILABLE};

    /** The home card: over what is on screen only on a television that has the permission. */
    @Test public void theHomeCardLiesOverTheScreenOnlyOnATelevisionAllowedTo() {
        assertEquals(CardGround.OVER_SCREEN, CardGround.of(Card.HOME,
                MirrorScreenAccess.GRANTED, DeviceKind.TELEVISION));
        assertEquals(CardGround.SCENE, CardGround.of(Card.HOME,
                MirrorScreenAccess.GRANTED, DeviceKind.HANDHELD));
        for (MirrorScreenAccess access : NOT_GRANTED) {
            for (DeviceKind kind : DeviceKind.values()) {
                assertEquals(access + " " + kind, CardGround.SCENE,
                        CardGround.of(Card.HOME, access, kind));
            }
        }
    }

    /**
     * The code and a failure come from a sender, over what is there: over the screen
     * wherever the permission is given, a device held in hand included; on the scene
     * elsewhere.
     */
    @Test public void aCodeAndAFailureLieOverTheScreenWhereverTheAppIsAllowedTo() {
        for (Card card : new Card[] {Card.CODE, Card.FAILURE}) {
            for (DeviceKind kind : DeviceKind.values()) {
                assertEquals(card + " " + kind, CardGround.OVER_SCREEN,
                        CardGround.of(card, MirrorScreenAccess.GRANTED, kind));
                for (MirrorScreenAccess access : NOT_GRANTED) {
                    assertEquals(card + " " + access + " " + kind, CardGround.SCENE,
                            CardGround.of(card, access, kind));
                }
            }
        }
    }

    /**
     * The three screens of a card ask the rule, each for its own card; the code draws the
     * scene under it on the ground of the scene alone, as the card of a failure does.
     */
    @Test public void eachScreenOfACardAsksTheRule() throws Exception {
        assertTrue(source("MainActivity.java").contains(
                "CardGround.of(CardGround.Card.HOME, access, ThisDevice.kind(this))"));
        String code = source("PairingCodeActivity.java");
        assertTrue(code, code.contains(
                "CardGround ground = CardGround.of(CardGround.Card.CODE, OverlayAccess.read(this), "
                        + "ThisDevice.kind(this)); sceneBehind = ground == CardGround.SCENE; "
                        + "findViewById(R.id.pairing_code_scene)"
                        + ".setVisibility( sceneBehind ? View.VISIBLE : View.GONE);"));
        assertTrue(code, code.contains(
                "codes.cover(this, sceneBehind && alpha == 1 && !stage.going());"));
        assertTrue(source("FailureCardActivity.java").contains(
                "CardGround.of(CardGround.Card.FAILURE, OverlayAccess.read(this), "
                        + "ThisDevice.kind(this))"));
    }

    /** Only OverlayAccess asks Android whether the app may display over other apps. */
    @Test public void onlyOneClassAsksForThePermission() throws Exception {
        List<String> asking = new ArrayList<>();
        try (Stream<Path> files = Files.walk(new File("src/main/java").toPath())) {
            for (Path file : (Iterable<Path>) files.filter(Files::isRegularFile)::iterator) {
                if (read(file).contains("Settings.canDrawOverlays(")) {
                    asking.add(file.getFileName().toString());
                }
            }
        }
        assertEquals(List.of("OverlayAccess.java"), asking);
        String access = source("OverlayAccess.java");
        // The three answers MirrorScreenAccess.of reads, in its order: a television is the
        // device that has the leanback feature, exempt from the low-memory restriction.
        assertTrue(access, access.contains("return MirrorScreenAccess.of(allowed(context), "
                + "context.getSystemService(ActivityManager.class).isLowRamDevice(), "
                + "context.getPackageManager().hasSystemFeature("
                + "PackageManager.FEATURE_LEANBACK));"));
        assertFalse(source("ScreenAlerts.java").contains("MirrorScreenAccess.of("));
        assertFalse(source("MainActivity.java").contains("MirrorScreenAccess.of("));
    }

    private static String source(String file) throws IOException {
        return read(new File("src/main/java/tv/mooncast/receiver/" + file).toPath());
    }

    private static String read(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8)
                .replaceAll("\\s+", " ");
    }
}
