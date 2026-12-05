package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class BenchBuildsTest {
    @Test public void aDebugBuildHonoursTheBench() {
        assertTrue(BenchBuilds.honoursBench("debug"));
    }

    /**
     * The build that is not debuggable, made to judge durations on what the runtime really
     * runs: a bench that could give it none of its options could not measure it.
     */
    @Test public void theTrialBuildHonoursTheBenchThoughItIsNotDebuggable() {
        assertTrue(BenchBuilds.honoursBench(BenchBuilds.TRIAL));
        assertEquals("trial", BenchBuilds.TRIAL);
    }

    /** Trusting a relay header lets whoever connects name any sender address. */
    @Test public void aReleaseBuildRefusesIt() {
        assertFalse(BenchBuilds.honoursBench("release"));
    }

    /** A build type added later honours nothing until it is named here. */
    @Test public void aBuildNotNamedHereRefusesIt() {
        assertFalse(BenchBuilds.honoursBench("benchmark"));
        assertFalse(BenchBuilds.honoursBench("Debug"));
        assertFalse(BenchBuilds.honoursBench(""));
        assertFalse(BenchBuilds.honoursBench(null));
    }

    /**
     * What the service asks, in the build these tests run in: each variant runs them
     * (testDebugUnitTest, testTrialUnitTest, testReleaseUnitTest), and each answers for its
     * own BuildConfig. The release build refuses the bench, the two others honour it.
     */
    @Test public void theBuildOfTheseTestsHonoursTheBenchUnlessItIsTheRelease() {
        String type = BuildConfig.BUILD_TYPE;
        assertTrue("a build type of app/build.gradle: " + type,
                Arrays.asList("debug", "trial", "release").contains(type));
        assertEquals(!"release".equals(type), BenchBuilds.thisBuildHonoursBench());
    }
}
