package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;

import java.util.List;
import java.util.Set;
import org.junit.Test;
import tv.mooncast.receiver.music.Launchers.Candidate;

/**
 * Which apps are launchers, from what answers MAIN/HOME, with the answers read on the bench and on two Philips televisions.
 */
public class LaunchersTest {
    private static final String GOOGLE_TV = "com.google.android.tvlauncher";
    private static final String REFERENCE_LAUNCHER = "tv.reference.launcher";
    private static final String OTHER = "org.example.tv.launcher";
    private static final String SETTINGS = "com.android.tv.settings";
    private static final String OWN = "tv.mooncast.receiver";
    private static final String SYSTEM_UI = "com.android.systemui";
    private static final Set<String> ASIDE = Set.of(OWN, SYSTEM_UI);

    private static Set<String> of(Candidate... answers) {
        return Launchers.of(List.of(answers), ASIDE);
    }

    /** The bench: the launcher of Google TV, and the screen of the settings that stands in. */
    @Test public void theScreenOfTheSettingsThatStandsInIsNoLauncher() {
        assertEquals(Set.of(GOOGLE_TV),
                of(new Candidate(GOOGLE_TV, 0), new Candidate(SETTINGS, -1000)));
    }

    /**
     * The Philips 55OLED807, where none is chosen: the reference layout and another of the
     * same rank, both launchers.
     */
    @Test public void withNoneChosenEveryLauncherOfTheSameRankIsOne() {
        assertEquals(Set.of(REFERENCE_LAUNCHER, OTHER), of(new Candidate(REFERENCE_LAUNCHER, 0),
                new Candidate(OTHER, 0), new Candidate(SETTINGS, -1000)));
    }

    /** Another Philips television: a launcher of another maker, and the reference layout beside it. */
    @Test public void twoLaunchersBesideTheSettingsAreBoth() {
        assertEquals(Set.of(OTHER, REFERENCE_LAUNCHER), of(new Candidate(OTHER, 0),
                new Candidate(REFERENCE_LAUNCHER, 0), new Candidate(SETTINGS, -1000)));
    }

    /** The answer of Android when none is chosen, and MoonCast and the system UI, are none. */
    @Test public void androidMoonCastAndTheSystemUiAreNoLaunchers() {
        assertEquals(Set.of(), of(new Candidate("android", 0)));
        assertEquals(Set.of(), of(new Candidate(OWN, 0), new Candidate(SYSTEM_UI, 0)));
    }

    /** An app with an answer below 0 and another at 0 is a launcher by the second. */
    @Test public void anAppWithOneAnswerOfItsRankIsALauncher() {
        assertEquals(Set.of(OTHER), of(new Candidate(OTHER, -1000), new Candidate(OTHER, 0)));
    }

    @Test public void noAnswerNoLauncher() {
        assertEquals(Set.of(), of());
        assertEquals(Set.of(), of(new Candidate(null, 0)));
    }
}
