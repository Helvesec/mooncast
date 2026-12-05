package tv.mooncast.receiver;

import static org.junit.Assert.*;
import org.junit.Test;

/** Package ownership and the selected HOME must agree, even with other installed homes. */
public class CurrentHomeTest {
    @Test public void bothTheSelectedPackageAndItsActualUidMustMatch() {
        Packages packages = new Packages();
        CurrentHome home = new CurrentHome(packages);
        assertTrue(home.owns(7, "example.home"));
        assertTrue(home.isCurrentHome(7, "example.home"));
        assertFalse(home.isCurrentHome(8, "example.home"));
        assertFalse(home.isCurrentHome(7, "example.other"));
        assertFalse(home.owns(8, "example.home"));
        packages.home = new CurrentHome.Home("example.other", 8);
        assertFalse(home.isCurrentHome(7, "example.home"));
        assertEquals("example.other", home.packageName());
        packages.home = null;
        assertFalse(home.isCurrentHome(7, "example.home"));
        assertNull(home.packageName());
    }
    private static final class Packages implements CurrentHome.Packages {
        CurrentHome.Home home = new CurrentHome.Home("example.home", 7);
        public CurrentHome.Home selected() { return home; }
        public String[] forUid(int uid) {
            return uid == 7 ? new String[] {"example.home"} : null;
        }
    }
}
