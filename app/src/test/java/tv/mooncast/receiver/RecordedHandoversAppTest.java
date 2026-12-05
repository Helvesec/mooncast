package tv.mooncast.receiver;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.view.SurfaceHolder;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MediaSelection;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.TestSessions;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.media.MainThread;
import tv.mooncast.receiver.media.MediaPresenter;
import tv.mooncast.receiver.media.RecordedHandoversPlayers;
import tv.mooncast.receiver.media.Overlay;
import tv.mooncast.receiver.media.ScreenStop;
import tv.mooncast.receiver.media.SoundCard;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.music.SharedFocus;
import tv.mooncast.receiver.music.SoundFocus;

/** Recorded core calls and player reports through the session desk and media presenter.
 * Media and music windows attach after 200 and 300 ms, as their activity handovers do.
 */
public class RecordedHandoversAppTest {
    /** A main thread whose clock never goes back, kept busy by what its tasks do. */
    static final class BusyThread implements MainThread {
        private static final class Waiting {
            final long atMs;
            final long order;
            final Runnable task;

            Waiting(long atMs, long order, Runnable task) {
                this.atMs = atMs;
                this.order = order;
                this.task = task;
            }
        }

        private final List<Waiting> waiting = new ArrayList<>();
        private long nowMs = -60_000;
        private long orders;

        @Override public void post(Runnable task) { postDelayed(task, 0); }

        @Override public void postDelayed(Runnable task, long delayMs) {
            waiting.add(new Waiting(nowMs + delayMs, orders++, task));
        }

        @Override public void removeCallbacks(Runnable task) {
            waiting.removeIf(entry -> entry.task == task);
        }

        @Override public long nowMs() { return nowMs; }

        void busy(long ms) { nowMs += ms; }

        void runUntil(long until) {
            while (true) {
                Waiting next = null;
                for (Waiting entry : waiting) {
                    if (entry.atMs > until) continue;
                    if (next == null || entry.atMs < next.atMs
                            || entry.atMs == next.atMs && entry.order < next.order) {
                        next = entry;
                    }
                }
                if (next == null) break;
                waiting.remove(next);
                nowMs = Math.max(nowMs, next.atMs);
                next.task.run();
            }
            nowMs = Math.max(nowMs, until);
        }
    }

    /** One run: the app of this commit, fed one passage. */
    static final class Run {
        final String passage;
        final String variant;
        final BusyThread main = new BusyThread();
        final List<String> out = new ArrayList<>();
        final ReceiverLog log = new ReceiverLog() {
            @Override public void info(String message) { note("log", message); }

            @Override public void warn(String message, Throwable cause) {
                note("log", "! " + message);
            }
        };
        final RecordedHandoversPlayers.Players players;
        final MediaPresenter presenter;
        final SessionDesk desk;
        final SharedFocus shared;
        final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
                SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
                (proxy, method, arguments) -> null);
        final List<String> stack = new ArrayList<>(List.of("home"));
        String front = "home";
        int screens;
        MediaScreenProbe media;
        boolean mediaComing;
        boolean musicUp;
        boolean musicComing;
        final MusicFace music = new MusicFace("music screen");
        final MusicFace card = new MusicFace("music card");

        Run(String passage, String variant, boolean releaseCosts) {
            this.passage = passage;
            this.variant = variant;
            players = RecordedHandoversPlayers.players(main, main::busy, what -> note("player", what));
            players.releaseCosts = releaseCosts;
            presenter = RecordedHandoversPlayers.presenter(main, players, new Host(), log);
            VolumeBoard volumes = new VolumeBoard(new WhileInFront.Timer() {
                @Override public void after(long delay, Runnable task) {
                    main.postDelayed(task, delay);
                }

                @Override public void cancel(Runnable task) { main.removeCallbacks(task); }
            }, main::nowMs, ReceiverLog.NONE);
            shared = new SharedFocus(new SoundFocus.Platform() {
                @Override public boolean request() { return true; }

                @Override public void abandon() {}
            }, main);
            RecordedHandoversPlayers.focus(presenter, shared.part());
            desk = new SessionDesk(main, log, () -> "", presenter, presenter::playing, volumes,
                    shared.part(), image -> null, () -> new SessionDesk.Cards() {
                        @Override public void openMirror() { note("SCREEN", "mirror asked"); }

                        @Override public void openMusic() { musicAsked(); }

                        @Override public NowPlaying.Screen layMusicCard() {
                            note("SCREEN", "MUSIC CARD laid over " + front);
                            return card;
                        }
                    }, new SessionDesk.Host() {
                        @Override public void onSession(boolean open) {
                            note("desk", "session " + (open ? "open" : "closed"));
                        }

                        @Override public void lookAtLifetime() {}

                        @Override public void picturesHidden(boolean hidden) {}

                        @Override public void soundSilenced(boolean silenced) {
                            note("SOUND", "the song is " + (silenced ? "silenced" : "heard"));
                        }

                        @Override public void endSession(SessionInfo target) {
                            note("desk", "END OF THE SESSION asked");
                        }
                    });
        }

        void note(String kind, String what) {
            out.add(String.format(Locale.ROOT, "%8d\t%s\t%s", main.nowMs(), kind, what));
        }

        void front(String why) {
            String top = stack.get(stack.size() - 1);
            if (top.equals(front)) return;
            note("FRONT", top + "   (" + why + ")");
            front = top;
        }

        final class Host implements MediaPresenter.Host {
            @Override public void openMediaScreen() {
                note("SCREEN", "media screen asked");
                if (media != null || mediaComing) return;
                mediaComing = true;
                main.postDelayed(() -> {
                    mediaComing = false;
                    MediaScreenProbe shown = new MediaScreenProbe(++screens);
                    if (!presenter.attach(shown)) {
                        note("SCREEN", "media screen m" + shown.id + " turned away");
                        return;
                    }
                    media = shown;
                    stack.add("media m" + shown.id);
                    front("media screen attached");
                    presenter.setDisplay(surface);
                }, 200);
            }

            @Override public void onViewerLeft() { note("host", "viewer left: the core is to stop"); }

            @Override public void onPlaybackTaken() {
                note("host", "playback taken");
                desk.onPlaybackTaken();
            }

            @Override public boolean hasSenderSession() { return desk.inSession(); }

            @Override public void onShowing(boolean showing) {
                note("host", "showing " + showing);
                desk.onMediaShowing(showing);
            }

            @Override public void onScreenTakenByDevice(boolean taken) {
                desk.onMediaScreenTaken(taken);
            }

            @Override public void sayFailure(tv.mooncast.receiver.media.FailureCause cause) {
                note("SCREEN", "FAILURE CARD " + cause);
            }

            @Override public void endFailure() { note("SCREEN", "failure card taken away"); }

            @Override public SoundCard laySoundCard() {
                note("SCREEN", "SOUND CARD laid over " + front);
                return new SoundCard() {
                    boolean shown;

                    @Override public void show(Overlay now) {
                        if (!shown) note("SCREEN", "sound card shows");
                        shown = true;
                    }

                    @Override public void lift() { note("SCREEN", "SOUND CARD lifted"); }
                };
            }

            @Override public boolean mayLaySoundCards() { return true; }

            @Override public void onClipUnseen(boolean unseen) {
                note("host", "clip unseen " + unseen);
                desk.onClipUnseen(unseen);
            }

            @Override public void onVideoStarted(boolean follows) {
                note("host", "video started, follows " + follows);
                desk.music().onVideoStarted(follows);
            }
        }

        final class MediaScreenProbe implements MediaPresenter.Screen {
            final int id;
            String said = "";

            MediaScreenProbe(int id) { this.id = id; }

            @Override public void onVideo() {}

            @Override public void onVideoSize(int width, int height) {}

            @Override public void onSoundOnly(boolean sound) {
                if (sound) note("SCREEN", "m" + id + " sound only");
            }

            @Override public void onOverlay(Overlay shown) {
                String now = (shown.waitInTheMiddle() ? "RING" : "no ring")
                        + (shown.covered ? ", black over the picture" : "")
                        + (shown.paused ? ", paused" : "")
                        + (shown.videoHudState() != Overlay.Hud.HIDDEN ? ", HUD " + shown.hud : "");
                if (!now.equals(said)) note("SCREEN", "m" + id + " overlay: " + now);
                said = now;
            }

            @Override public void onPhoto(Bitmap photo) {}

            @Override public void onMediaEnded() {
                note("SCREEN", "media screen m" + id + " ENDS");
                presenter.clearDisplay(surface);
                stack.remove("media m" + id);
                if (media == this) media = null;
                front("media screen ended");
            }
        }

        final class MusicFace implements NowPlaying.Screen {
            final String name;

            MusicFace(String name) { this.name = name; }

            @Override public void onTrackChanged() {}

            @Override public void onMusicEnded() {
                note("SCREEN", name + " ENDS");
                if (this == music) {
                    musicUp = false;
                    stack.remove("music");
                    front("music screen ended");
                }
            }
        }

        void musicAsked() {
            note("SCREEN", "music screen asked");
            if (musicUp) {
                stack.remove("music");
                stack.add("music");
                front("music screen brought in front");
                return;
            }
            if (musicComing) return;
            musicComing = true;
            main.postDelayed(() -> {
                musicComing = false;
                if (!desk.music().attach(music)) {
                    note("SCREEN", "music screen turned away");
                    return;
                }
                musicUp = true;
                stack.add("music");
                front("music screen attached");
            }, 300);
        }

        /** The viewer pressed Home on the media screen, as MediaActivity tells it. */
        void home() {
            note("viewer", "HOME on the media screen");
            MediaScreenProbe gone = media;
            if (gone == null) return;
            boolean musicLeft = ScreenStop.VIEWER_LEFT.leavesTheMusicUnder(false);
            presenter.onScreenStopped(gone, ScreenStop.VIEWER_LEFT, false,
                    () -> desk.onMediaScreenLeftForElsewhere(musicLeft));
            stack.remove("media m" + gone.id);
            stack.add("home");
            media = null;
            front("home pressed");
        }

        void deliver(String[] f) {
            String kind = f[2];
            String call = f[3];
            if (kind.equals("sink")) {
                switch (call) {
                    case "play": {
                        Map<String, String> v = fields(f, 4);
                        Map<String, Object> parameters = new LinkedHashMap<>();
                        parameters.put("uuid", v.get("uuid"));
                        parameters.put("clientBundleID", v.get("client"));
                        parameters.put("mediaType", "streaming");
                        PlaybackRequest request = new PlaybackRequest(location(v.get("uuid")),
                                Double.parseDouble(v.get("frac")),
                                Double.parseDouble(v.get("start")),
                                Double.parseDouble(v.get("rate")), parameters)
                                .withSenderSession(v.get("session"))
                                .withSenderDevice(v.get("device"));
                        note("core", "play " + v.get("uuid") + " (core k=" + v.get("k") + ")");
                        String uuid = v.get("uuid");
                        presenter.onPlay(request, status -> note("TO SENDER",
                                "status " + status + " for " + uuid));
                        break;
                    }
                    case "seek":
                        note("core", "seek " + f[4]);
                        presenter.onSeek(Double.parseDouble(f[4]));
                        break;
                    case "rate":
                        note("core", "rate " + f[4]);
                        presenter.onRate(Double.parseDouble(f[4]));
                        break;
                    case "selection":
                        note("core", "selection");
                        presenter.onSelection(MediaSelection.NONE);
                        break;
                    case "muted":
                        presenter.onMuted(Boolean.parseBoolean(f[4]));
                        break;
                    case "volume":
                        presenter.onVolume(Double.parseDouble(f[4]));
                        break;
                    case "stop":
                        note("core", "stop");
                        presenter.onStop();
                        break;
                    case "takenBack":
                        note("core", "takenBack");
                        presenter.onTakenBack();
                        break;
                    case "queued":
                        note("core", "queued");
                        presenter.onQueued();
                        break;
                    default:
                        note("core", "ignored sink " + call);
                }
                return;
            }
            switch (call) {
                case "onSessionOpened":
                    note("core", "session opened");
                    desk.onSessionOpened(TestSessions.of("Phone"));
                    break;
                case "onSessionClosed":
                    note("core", "session closed");
                    desk.onSessionClosed();
                    break;
                case "onAudioFormat":
                    note("core", "sound opened (SETUP of the audio stream)");
                    desk.onSoundOpened();
                    break;
                case "onAudioClosed":
                    note("core", "sound closed");
                    desk.onSoundClosed();
                    break;
                case "onSessionCovered":
                    note("core", "session covered " + f[5] + " cover " + f[6]);
                    desk.onSessionCovered(Boolean.parseBoolean(f[5]), Long.parseLong(f[6]));
                    break;
                case "onSessionUncovered":
                    note("core", "session uncovered, cover " + f[5]);
                    desk.onSessionUncovered(Long.parseLong(f[5]));
                    break;
                case "onTrackInfo":
                    desk.onTrackInfo(new TrackInfo("Song", "Artist", ""));
                    break;
                case "onTrackArtwork":
                    desk.onTrackArtwork(new byte[4]);
                    break;
                default:
                    break;
            }
        }

        static Map<String, String> fields(String[] f, int from) {
            Map<String, String> values = new LinkedHashMap<>();
            for (int i = from; i < f.length; i++) {
                int equals = f[i].indexOf('=');
                if (equals > 0) values.put(f[i].substring(0, equals), f[i].substring(equals + 1));
            }
            return values;
        }


    }

    static String location(String uuid) { return "http://media.example/" + uuid + ".m3u8"; }

    interface Mapping { long of(long logMs); }

    private static final class Timed {
        final long atMs;
        final int order;
        final Runnable action;

        Timed(long atMs, int order, Runnable action) {
            this.atMs = atMs;
            this.order = order;
            this.action = action;
        }
    }

    /** Replays the normalized core calls at their recorded times, up to {@code cutMs}. */
    private Run replay(String passage, String variant, boolean releaseCosts, long setupMs,
            Mapping times, long untilMs, long cutMs,
            java.util.function.Function<Run, List<Timed>> appScript) throws Exception {

        Run run = new Run(passage, variant, releaseCosts);
        List<Timed> timeline = new ArrayList<>();
        Map<Integer, Long> stepTimes = new LinkedHashMap<>();
        int order = 0;
        List<String> lines;
        try (var input = getClass().getResourceAsStream("handover-core-" + passage + ".tsv")) {
            assertNotNull(input);
            lines = new String(input.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        }
        for (String line : lines) {
            String[] f = line.split("\t");
            if (f.length < 4) continue;
            int step = Integer.parseInt(f[1].trim());
            if (f[2].equals("STEP")) stepTimes.put(step, times.of(Long.parseLong(f[3])));
            if (step < -1 || !(f[2].equals("sink") || f[2].equals("media"))) continue;
            long at = step == -1 ? setupMs : stepTimes.get(step);
            if (at > cutMs) continue;
            timeline.add(new Timed(at, order++, () -> run.deliver(f)));
        }
        for (Timed added : appScript.apply(run)) if (added.atMs <= cutMs) timeline.add(added);
        timeline.sort(Comparator.comparingLong((Timed t) -> t.atMs).thenComparingInt(t -> t.order));
        run.note("BEGIN", passage + " " + variant);
        for (Timed next : timeline) {
            run.main.runUntil(next.atMs);
            next.action.run();
        }
        run.main.runUntil(untilMs);
        return run;
    }

    /** The first time at or after {@code fromMs} a line of {@code kind} contains {@code text}. */
    private static long first(Run run, long fromMs, String kind, String text) {
        for (String line : run.out) {
            String[] f = line.split("\t");
            long at = Long.parseLong(f[0].trim());
            if (at >= fromMs && f[1].equals(kind) && f[2].contains(text)) return at;
        }
        return -1;
    }

    /** What was in front at {@code atMs}, from the FRONT lines. */
    private static String frontAt(Run run, long atMs) {
        String front = "home";
        for (String line : run.out) {
            String[] f = line.split("\t");
            if (!f[1].equals("FRONT")) continue;
            if (Long.parseLong(f[0].trim()) > atMs) break;
            front = f[2].split(" ")[0];
        }
        return front;
    }

    /** How long the home was in front between {@code fromMs} and {@code toMs}. */
    private static long homeMs(Run run, long fromMs, long toMs) {
        long total = 0;
        String front = "home";
        long since = fromMs;
        for (String line : run.out) {
            String[] f = line.split("\t");
            if (!f[1].equals("FRONT")) continue;
            long at = Math.max(fromMs, Math.min(toMs, Long.parseLong(f[0].trim())));
            if (front.equals("home")) total += Math.max(0, at - since);
            front = f[2].split(" ")[0];
            since = at;
        }
        if (front.equals("home")) total += Math.max(0, toMs - since);
        return total;
    }

    private List<Timed> passageBReports(Run run) {
        return List.of(
                at(-19_000, 1, () -> run.players.report(location("item-1"), "loaded")),
                at(-18_900, 2, () -> run.players.report(location("item-1"), "first")),
                at(4_827, 3, () -> run.players.report(location("item-5"), "loaded")),
                at(5_095, 4, () -> run.players.report(location("item-5"), "first")),
                at(11_940, 5, () -> run.players.report(location("item-7"), "loaded")),
                at(12_417, 6, () -> run.players.report(location("item-7"), "first")));
    }

    @Test public void passageBReturnsMusicAfterOnlyTheWindowHandover() throws Exception {
        for (boolean releaseCosts : List.of(false, true)) {
            Run run = replay("B", "song-toggle", releaseCosts, -20_000, ms -> ms, 20_000,
                    Long.MAX_VALUE, this::passageBReports);
            assertEquals(run.out.toString(), 300, homeMs(run, 60, 9_000));
            for (long time : new long[] {1_378, 7_192, 15_042})
                assertEquals("front at " + time + ": " + run.out, "music", frontAt(run, time));
            assertEquals(4, run.players.count());
            assertEquals(-1, first(run, 1_378, "SCREEN", "FAILURE CARD"));
        }
    }

    @Test public void musicStillReturnsWhenNoFurtherVideoFollowsTheToggle() throws Exception {
        Run run = replay("B", "no-later-video", true, -20_000, ms -> ms, 14_000,
                1_500, this::passageBReports);
        assertEquals("music", frontAt(run, 1_500));
        assertEquals("music", run.front);
        assertEquals(2, run.players.count());
    }

    @Test public void passageCReplacesTheVideoWithItsSeekAndAudioChoice() {
        Run run = new Run("C", "replacement", true);
        run.main.runUntil(0);
        run.desk.onSessionOpened(TestSessions.of("Phone"));
        run.desk.onSoundOpened();
        run.desk.onTrackInfo(new TrackInfo("Previous song", "Artist", "Album"));
        run.desk.onTrackPlaybackState(tv.mooncast.receiver.airplay.TrackPlaybackState.PAUSED);
        run.main.runUntil(2_000);
        run.desk.onSoundClosed();
        run.main.runUntil(3_000);
        run.desk.onSessionCovered(true, 1);
        run.presenter.onPlay(video("first", "com.google.ios.youtube"), status -> {});
        run.main.runUntil(3_300);
        run.players.report(location("first"), "loaded");
        run.players.report(location("first"), "first");
        run.main.runUntil(11_604);
        run.presenter.onTakenBack();
        run.desk.onSessionUncovered(1);
        run.main.runUntil(11_637);
        run.desk.onSessionCovered(true, 2);
        run.presenter.onPlay(video("replacement", "com.google.ios.youtube"), status -> {});
        run.main.runUntil(11_648);
        run.presenter.onSeek(7.227726);
        run.main.runUntil(11_733);
        MediaSelection english = new MediaSelection(List.of(new MediaSelection.Group(
                MediaSelection.SOUND, false, MediaSelection.Option.of("en-US", "English"))));
        run.presenter.onSelection(english);
        run.main.runUntil(12_000);
        run.players.report(location("replacement"), "loaded");
        run.players.report(location("replacement"), "first");
        run.main.runUntil(12_200);
        assertEquals(2, run.players.count());
        assertEquals(english, run.players.choice(1));
        assertTrue(run.players.moves(1).toString(), run.players.moves(1).stream()
                .anyMatch(position -> Math.abs(position - 7_228) <= 1));
        assertEquals("media", frontAt(run, 12_200));
        assertEquals(-1, first(run, 11_604, "FRONT", "music"));
    }

    @Test public void passageFTheOtherAppKeepsFocusWithoutAnErrorCard() {
        Run run = new Run("F", "focus", true);
        run.main.runUntil(0);
        run.desk.onSessionOpened(TestSessions.of("Phone"));
        run.presenter.onPlay(video("clip", "com.google.ios.youtubemusic"), status -> {});
        run.main.runUntil(300);
        run.players.report(location("clip"), "loaded");
        run.players.report(location("clip"), "first");
        run.main.runUntil(5_000);
        run.home();
        run.main.runUntil(7_000);
        run.shared.onLost();
        run.main.runUntil(7_100);
        assertEquals("home", run.front);
        assertTrue(run.players.released(0));
        assertTrue(run.out.toString(), first(run, 7_000, "host", "playback taken") >= 0);
        assertEquals(-1, first(run, 0, "SCREEN", "FAILURE CARD"));
        assertFalse(run.desk.inSession());
    }

    private static PlaybackRequest video(String item, String client) {
        return new PlaybackRequest(location(item), 0, 0, 1,
                Map.of("uuid", item, "clientBundleID", client))
                .withSenderDevice("020000000001").withSenderSession("fixture-session");
    }

    private static Timed at(long ms, int order, Runnable action) {
        return new Timed(ms, 1_000_000 + order, action);
    }

    private void passageA(String variant, boolean releaseCosts) throws Exception {
        Run result = replay("A", variant, releaseCosts, -20_000,
                logMs -> logMs >= 3_000 ? logMs + 84_255 : logMs, 100_000, Long.MAX_VALUE,
                run -> List.of(
                        at(-19_000, 1, () -> run.players.report(location("item-1"), "loaded")),
                        at(-18_900, 2, () -> run.players.report(location("item-1"), "first")),
                        at(88_161, 3, () -> run.players.report(location("item-1"), "loaded")),
                        at(88_305, 4, () -> run.players.report(location("item-1"), "first"))));
        assertEquals("media", frontAt(result, 9_999));
        assertEquals("home", frontAt(result, 10_200));
        assertEquals("media", frontAt(result, 89_000));
        assertEquals(2, result.players.count());
    }

    private void passagesDandE(String variant, boolean releaseCosts) throws Exception {
        Run result = replay("DE", variant, releaseCosts, -1_000,
                logMs -> logMs >= 10_000 ? logMs + 299_032 : logMs >= 6_000 ? logMs + 18_499 : logMs,
                320_000, Long.MAX_VALUE,
                run -> List.of(
                        at(3_203, 1, () -> run.players.report(location("item-9"), "loaded")),
                        at(4_081, 2, () -> run.players.report(location("item-9"), "first")),
                        at(12_175, 3, run::home),
                        at(26_315, 4, () -> run.players.report(location("item-10"), "loaded")),
                        at(309_032, 5, () -> run.players.report(location("item-10"), "end"))));
        assertEquals(2, result.players.count());
        assertEquals("home", frontAt(result, 26_500));
        assertEquals("home", result.front);
        assertTrue(result.out.toString(), first(result, 12_175, "SCREEN", "SOUND CARD") >= 0);
        assertTrue(result.out.toString(), first(result, 309_032, "SCREEN", "MUSIC CARD") >= 0);
    }

    @Test public void passageA() throws Exception {
        passageA("tv", true);
        passageA("instant", false);
    }

    @Test public void passagesDandE() throws Exception {
        passagesDandE("tv", true);
        passagesDandE("instant", false);
    }
}
