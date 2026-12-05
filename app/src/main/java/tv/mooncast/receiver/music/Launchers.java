package tv.mooncast.receiver.music;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Which apps of the device are launchers, without Android: every app with an activity that
 * answers MAIN/HOME at a priority of 0 or more. No launcher need be chosen as the default: on a Philips television none is, and
 * Android answers the default with its own chooser, of the package "android", which MoonCast
 * took for the launcher; Down at the bottom of the reference layout never gave the card the remote. Left
 * out: an answer below 0, the screen of the settings that stands in when nothing else answers
 * (known to report a negative priority); the package "android"; and the apps set aside,
 * MoonCast and the system UI.
 */
public final class Launchers {
    /** An answer to MAIN/HOME: the package of the activity, and its priority. */
    public static final class Candidate {
        final String app;
        final int priority;

        public Candidate(String app, int priority) {
            this.app = app;
            this.priority = priority;
        }
    }

    private Launchers() {}

    /** The packages that are launchers among {@code answers}, none of {@code aside}. */
    public static Set<String> of(List<Candidate> answers, Set<String> aside) {
        Set<String> found = new HashSet<>();
        for (Candidate answer : answers) {
            if (answer.app == null || answer.priority < 0 || answer.app.equals("android")
                    || aside.contains(answer.app)) {
                continue;
            }
            found.add(answer.app);
        }
        return Set.copyOf(found);
    }
}
