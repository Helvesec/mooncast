package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.Test;

public class PlayerSoundTest {
    private static Map<String, Object> request(Object volume, Object muted) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        if (volume != null) parameters.put("volume", volume);
        if (muted != null) parameters.put("muted", muted);
        return parameters;
    }

    private static float startGain(Object volume, Object muted) {
        return new PlayerSound(request(volume, muted)).gain();
    }

    @Test public void aVideoThePagePlaysWithoutSoundStaysSilent() {
        // What Safari sent for a muted video of a page: full volume, and muted.
        assertEquals(0f, startGain(1.0, Boolean.TRUE), 0);
    }

    /**
     * What an iPhone does 15 ms after it handed over, as muted, a video its page played
     * without sound: it takes the silence off. The video was left at volume 0.
     */
    @Test public void theSilenceTakenOffGivesTheVolumeOfTheRequestBack() {
        PlayerSound sound = new PlayerSound(request(1.0, Boolean.TRUE));
        sound.muted(false);
        assertEquals(1f, sound.gain(), 0);

        PlayerSound quiet = new PlayerSound(request(0.5, Boolean.TRUE));
        quiet.muted(false);
        assertEquals(0.5f, quiet.gain(), 0);
    }

    @Test public void aVideoSilencedWhileItPlaysIsSilentUntilToldOtherwise() {
        PlayerSound sound = new PlayerSound(request(0.5, null));
        sound.muted(true);
        assertEquals(0f, sound.gain(), 0);
        sound.muted(true);
        assertEquals(0f, sound.gain(), 0);
        sound.muted(false);
        assertEquals(0.5f, sound.gain(), 0);
    }

    @Test public void theVolumeOfTheSenderIsTaken() {
        assertEquals(1f, startGain(1.0, null), 0);
        assertEquals(0.5f, startGain(0.5, Boolean.FALSE), 0);
        assertEquals(0f, startGain(0.0, null), 0);
    }

    @Test public void aRequestThatSaysNothingPlaysAtFullVolume() {
        assertEquals(1f, startGain(null, null), 0);
    }

    @Test public void aVolumeThatMeansNothingIsTakenAsAbsent() {
        assertEquals(1f, startGain(Double.NaN, null), 0);
        assertEquals(1f, startGain(7.0, null), 0);
        assertEquals(1f, startGain(-1.0, null), 0);
        assertEquals(1f, startGain("loud", "yes"), 0);
    }

    /** The volume keys of an iPhone, one step: -1.875 dB on the session of its sender. */
    @Test public void theVolumeOfTheSessionMultipliesTheOneOfTheRequest() {
        PlayerSound full = new PlayerSound(request(1.0, null));
        full.session(-1.875);
        assertEquals(0.80584216f, full.gain(), 1e-6f);

        PlayerSound half = new PlayerSound(request(0.5, null));
        half.session(-20);
        assertEquals(0.05f, half.gain(), 1e-6f);
        half.session(0);
        assertEquals(0.5f, half.gain(), 0);
    }

    @Test public void theScaleIsTheOneOfTheSoundOfASession() {
        PlayerSound sound = new PlayerSound(request(0.5, null));
        sound.session(-28.125);
        assertEquals(0.5f * 0.03924f, sound.gain(), 1e-5f);
        sound.session(-30);
        assertEquals(0f, sound.gain(), 0);
        sound.session(-29.999999);
        assertEquals(0.5f * 0.03162f, sound.gain(), 1e-5f);
        sound.session(-30.5);
        assertEquals(0f, sound.gain(), 0);
        sound.session(-144);
        assertEquals(0f, sound.gain(), 0);
        sound.session(Double.NaN);
        assertEquals(0f, sound.gain(), 0);
        sound.session(3);
        assertEquals(0.5f, sound.gain(), 0);
    }

    @Test public void aSilencedVideoStaysSilentWhateverTheSessionSays() {
        PlayerSound sound = new PlayerSound(request(1.0, Boolean.TRUE));
        sound.session(-10);
        assertEquals(0f, sound.gain(), 0);
        sound.muted(false);
        assertEquals(0.31622776f, sound.gain(), 1e-6f);
        sound.muted(true);
        assertEquals(0f, sound.gain(), 0);
    }

    @Test public void aChangeSaysWhatTheLogCallsIt() {
        PlayerSound sound = new PlayerSound(request(1.0, null));
        assertEquals("silenced", PlayerSound.silence(true).on(sound));
        assertEquals(0f, sound.gain(), 0);
        assertEquals("sound given back", PlayerSound.silence(false).on(sound));
        assertEquals(1f, sound.gain(), 0);
        assertEquals("its session is set to -1.875 dB", PlayerSound.sessionAt(-1.875).on(sound));
        assertEquals(0.80584216f, sound.gain(), 1e-6f);
    }
}
