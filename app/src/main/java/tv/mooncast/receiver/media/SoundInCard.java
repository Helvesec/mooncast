package tv.mooncast.receiver.media;

import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.media.MediaScreens.Content;

/**
 * Where what plays from its address shows as it turns out to be a sound without pictures,
 * or to have pictures after all. A sound plays in its card over what is in front, without
 * its screen, which goes ({@link Content#SOUND}); it waits for no screen any more. Without
 * a card its screen says that a sound plays. Pictures after all take the card away and ask
 * for a screen again, which has its time to come.
 *
 * <p>A play request opens its screen while the address loads, unless the screen of the
 * music or mirroring already covers the launcher. Only the player can say
 * whether it contains pictures: a sound discovered afterwards moves to its card where
 * {@link SoundPlace} allows one. The home screen of the app and the music screen keep
 * sounds on their own screen instead.
 *
 * <p>The card, while one is laid ({@link MediaPresenter.Host#laySoundCard}), is told what
 * is laid over the sound when that changed, and taken away once. One card of the app on
 * screen at a time: while the card of a code or of a failure is up, the card of the sound
 * waits under it, the sound playing on, and is laid again once it went ({@link #otherCard});
 * the screen of a sound lets the card in its middle go meanwhile.
 * Used from the main thread only.
 */
final class SoundInCard {
    private final MediaPresenter.Host host;
    private final MediaScreens<MediaPresenter.Screen> screens;
    /** The time a screen asked for has to come, after which what plays is given up. */
    private final ScreenWait screenTime;
    private final ReceiverLog log;
    /** The card laid, or null. */
    private SoundCard card;
    /** The sound shows in its card: laid, or waiting under another card of the app. */
    private boolean inCard;
    /** Another card of the app is up: see {@link #otherCard}. */
    private boolean otherCardUp;
    /** What the card was last told; null when it was told nothing yet. */
    private Overlay said;
    /** What the card is to say now, kept while it waits under another card. */
    private Overlay latest;
    /** The screen waits for pictures over music or mirroring, or for a departure to end. */
    private boolean screenHeld;
    /** A request made before a departure may have been dropped by Android. */
    private boolean retryScreen;
    /** The home screen of the app is in front: see {@link #homeInFront}. */
    private boolean appHomeInFront;
    /** The screen of the music of a session is in front: see {@link #musicInFront}. */
    private boolean musicInFront;
    /** The sound belongs on its screen, where no card was to be laid: see {@link #turned}. */
    private boolean screenChosen;
    /** What {@link #screenChosen} was for what played last: see {@link #screenKept}. */
    private boolean chosenBefore;
    /** The viewer is leaving the screen of the music: see {@link #musicLeaving}. */
    private boolean musicLeaving;
    /** What plays was let play for its sound meanwhile: see {@link #heardMeanwhile}. */
    private boolean heardMeanwhile;
    /** Preparation has already decided whether this sound belongs in a card. */
    private boolean preparedSeen;
    private boolean clipCard;

    SoundInCard(MediaPresenter.Host host, MediaScreens<MediaPresenter.Screen> screens,
            ScreenWait screenTime, ReceiverLog log) {
        this.host = host;
        this.screens = screens;
        this.screenTime = screenTime;
        this.log = log;
    }

    /**
     * Opens the loading screen at the play request, unless music or mirroring keeps its
     * screen until the player knows what the address contains. A replacement during an
     * announced departure stays held until the viewer returns. A sound cannot be identified
     * from its request; loading decides it in {@link #turned}.
     *
     * @param mirrorUnder the session keeps its screen of pictures under what will play
     */
    void screenWanted(boolean mirrorUnder) {
        screenChosen = place() == SoundPlace.SCREEN;
        if (musicInFront || musicLeaving || mirrorUnder) {
            screens.expect(Content.VIDEO);
            screenHeld = true;
            return;
        }
        askScreen();
    }

    /**
     * Lets go of the screen held back for what plays, which is to ask for none from now on:
     * true when one was held ({@link VideoShow#musicLeft}).
     */
    boolean letHeldScreenGo() {
        if (!screenHeld) return false;
        screenHeld = false;
        return true;
    }

    /**
     * What the player knows changed: a screen held back is asked for once it found pictures,
     * unless the viewer is leaving the screen of the music ({@link #musicLeaving}).
     *
     * @return true when the screen so asked for was held over the screen of the music
     */
    boolean playerChanged(LinkPlayer source) {
        return !clipCard && askHeldScreen(source.hasPictures());
    }

    /**
     * The viewer is leaving the screen of the music over the clip of its track, with Home, or
     * no longer. Android says it as the key is pressed, and stops that screen 0.45 to 0.5 s
     * later only ({@link VideoShow#musicLeft}): the pictures found in between asked for the
     * screen of the clip, which opened in front of where the viewer went, or, without the
     * permission to display over other apps, never came, and the clip ended 15 s later, its
     * sender told of a failure. The screen held stays held meanwhile; the
     * screen of the music in front again, it is asked for if the player knows by now what it
     * shows. What plays does not wait for that screen to be heard ({@link #heardMeanwhile}).
     *
     * @param source the player of what plays, or null
     * @return true when a screen held over the screen of the music is asked for now
     */
    boolean musicLeaving(boolean leaving, LinkPlayer source) {
        musicLeaving = leaving;
        // Android may leave a requested window pending while a device panel covers music.
        if (leaving && source != null && musicInFront && screens.attached() == null) {
            retryScreen |= !screenHeld;
            screenHeld = true;
            screenTime.end();
        }
        if (!leaving) heardMeanwhile = false;
        return !leaving && source != null && askHeldScreen(knows(source));
    }

    /**
     * Whether what plays, its screen held while the viewer is leaving the screen of the music
     * ({@link #musicLeaving}), is to play for its sound now, without a screen: true once its
     * player knows what it shows, and only the first time it is asked. Android may stop the
     * screen of the music seconds later, or not at all under a panel of the television that
     * covers it: the clip stayed silent on "loading" meanwhile, 12 to 30 s under the panel of
     * the settings. Whether its
     * screen comes is still to be known: asked for when the screen of the music is in front
     * again, never once the viewer left it.
     */
    boolean heardMeanwhile(LinkPlayer source) {
        if (!screenHeld || !musicLeaving || heardMeanwhile || !knows(source)) return false;
        heardMeanwhile = true;
        return true;
    }

    /**
     * Whether what plays plays for its sound meanwhile ({@link #heardMeanwhile}): the viewer
     * still leaving the screen of the music, its screen still held. It is heard without a
     * screen nor a card, as the clip heard alone is ({@link VideoShow#heardAlone}); the
     * departure over, or its screen asked for, it is not.
     */
    boolean playsMeanwhile() {
        return heardMeanwhile && screenHeld && musicLeaving;
    }

    /** Whether the player of what plays knows what it shows: pictures, or a sound alone. */
    private static boolean knows(LinkPlayer source) {
        return source.hasPictures() || source.soundOnly();
    }

    /** Asks for the screen held back when {@code known}: true when held over the music. */
    private boolean askHeldScreen(boolean known) {
        if (!screenHeld || musicLeaving || !known) return false;
        askScreen();
        return musicInFront;
    }

    /** A known sound needs no loading window while its sender's start hold runs out. */
    void preparedSound(LinkPlayer source) {
        if (clipCard) return;
        if (!preparedSeen && !inCard && source.preparedSoundOnly()
                && !screenChosen && place() == SoundPlace.CARD) {
            turned(source, true);
        } else if (inCard && source.hasPictures()) {
            turned(source, false);
        }
        if (source.preparedSoundOnly()) preparedSeen = true;
    }

    /**
     * What {@code source} plays turned out to be a sound without pictures, or to have
     * pictures after all. A sound whose screen was chosen over a scene stays on it: over the
     * home screen of the app, that screen stops the home screen, which says it is no longer
     * in front, and the sound laid its card in place of its screen, the home screen came back
     * under the card, then took it to the screen again.
     *
     * @return false when the screen that is up is to say it: no card was laid or lifted
     */
    boolean turned(LinkPlayer source, boolean soundOnly) {
        if (clipCard) return true;
        if (soundOnly && inCard) return true;
        if (soundOnly && !preparedSeen && !screenChosen && place() == SoundPlace.CARD && lay()) {
            log.info("Player: the sound plays in its card, without its screen");
            screenHeld = false;
            screenTime.end();
            source.shownElsewhere(true);
            screens.show(Content.SOUND);
            return true;
        }
        if (!soundOnly && lift()) {
            source.shownElsewhere(false);
            askScreen();
            return true;
        }
        // No card: the screen of the sound says it, once it is up.
        if (screenHeld && !musicLeaving) askScreen();
        return false;
    }

    /** Asks for a screen for what plays, and gives it its time to come from now. */
    private void askScreen() {
        screenHeld = false;
        boolean ask = screens.show(Content.VIDEO);
        if (ask || retryScreen) host.openMediaScreen();
        retryScreen = false;
        screenTime.end();
        screenTime.begin();
    }

    /**
     * The home screen of the app came in front, or went. A sound in its card there would
     * lie over its words: the card goes, and the sound asks for its screen, the scene of
     * MoonCast with the card in its middle. A screen held back
     * is asked for at once. A sound already on its screen stays there when the home screen
     * goes, as its screen came in front of it.
     *
     * @param source the player of what plays, or null
     */
    void homeInFront(boolean inFront, LinkPlayer source) {
        appHomeInFront = inFront;
        if (inFront) sceneInFront("the home screen of the app", source, true);
    }

    /**
     * The screen of the music of a session came in front, attached and seen, or is no longer
     * seen: as the home screen of the app, see {@link #homeInFront}. The card of a sound lay
     * on its large card for the whole sound. The screen of the sound covers it as that of a
     * video does, and it is in front again after the sound.
     *
     * @param source the player of what plays, or null
     */
    void musicInFront(boolean inFront, LinkPlayer source) {
        musicInFront = inFront;
        if (inFront) sceneInFront("the screen of the music", source, false);
    }

    /**
     * A scene of MoonCast, {@code which}, came in front: no card of a sound lies over it.
     *
     * @param asksHeldScreen a screen held back for the pictures of what plays is asked for
     *        now; the screen of the music waits for the end of its announced departure
     *        ({@link #musicLeaving}) before asking again
     */
    private void sceneInFront(String which, LinkPlayer source, boolean asksHeldScreen) {
        if (source == null || clipCard) return;
        if (lift()) {
            log.info("Player: " + which + " is in front: the sound leaves its card for its"
                    + " screen");
            source.shownElsewhere(false);
            askScreen();
        } else if (screenHeld && asksHeldScreen) {
            askScreen();
        }
    }

    /** Whether the home screen of the app, or the screen of the music, is in front. */
    boolean sceneInFront() { return appHomeInFront || musicInFront; }

    private SoundPlace place() {
        return SoundPlace.of(host.mayLaySoundCards(), appHomeInFront, musicInFront);
    }

    /**
     * The sound shows in its card from now; its card is laid now, unless another card of the
     * app is up. False when none can be laid.
     */
    private boolean lay() {
        lift();
        inCard = otherCardUp || layCard();
        if (inCard) host.onSoundCardShowing(true);
        return inCard;
    }

    /** Lays the card, saying at once what plays; false when none can be laid. */
    private boolean layCard() {
        card = host.laySoundCard();
        if (card == null) return false;
        if (clipCard) card.forMusicClip(this::takeCard);
        if (latest != null) say(latest);
        return true;
    }

    /**
     * The card of a code or of a failure is up, or none is any more: one card at a time. The
     * card of the sound goes meanwhile, the sound playing on without a screen, and is laid
     * again after it. It lay over the veil and the sentence of the code. A card refused as
     * it comes back, the permission taken
     * meanwhile, leaves the screen of the sound to say it. The screen that is up is told,
     * whatever it shows: the card of a code lay over the large card in the middle of the
     * screen of a sound.
     *
     * @param source the player of what plays, or null
     */
    void otherCard(boolean up, LinkPlayer source) {
        if (otherCardUp == up) return;
        otherCardUp = up;
        MediaPresenter.Screen shown = screens.attached();
        if (shown != null) shown.onOtherCard(up);
        if (!inCard) return;
        if (up) {
            log.info("Player: another card of the app is up: the card of the sound goes under it");
            takeCard();
        } else if (!layCard()) {
            if (source != null && !clipCard) {
                inCard = false;
                source.shownElsewhere(false);
                askScreen();
            }
            host.onSoundCardShowing(false);
        }
    }

    /** A screen is up: one that attaches under another card of the app is told at once. */
    void screenUp(MediaPresenter.Screen shown) {
        retryScreen = false;
        screenHeld = false;
        heardMeanwhile = false;
        if (otherCardUp) shown.onOtherCard(true);
    }

    /**
     * The device paused the sound as it goes to sleep. A video so paused ends with its
     * screen; a sound in its card has none, and ends at once, as when its viewer leaves,
     * its sender told. It stayed paused for ever, its card laid and its sender reading a
     * pause, while the log said that it ends.
     *
     * @return true when what plays is to end now
     */
    boolean endsAsleep() {
        if (!inCard) return false;
        log.info("Player: the sound in its card was paused by the device as it goes to sleep:"
                + " it ends");
        return true;
    }

    /** Keep the same card and remote while the following track is awaited. */
    void betweenClips() { pauseBetweenClips(false); }

    void pauseBetweenClips(boolean paused) {
        if (latest != null) say(latest.waitingForClip(paused));
    }

    /** Player reports must not reclassify a following clip before its card is laid. */
    void clipFollows() {
        clipCard = true;
        awaitingClip = latest != null;
        if (awaitingClip && !inCard) latest = latest.waitingForClip(false);
    }

    private boolean awaitingClip;

    /** Keep the previous timeline while loading, but let pause and resume show at once. */
    void sayClip(Overlay now, boolean prepared) {
        if (awaitingClip && !prepared) {
            if (latest.paused != now.paused) say(latest.waitingForClip(now.paused));
            return;
        }
        awaitingClip = false;
        say(now);
    }

    /** A direct music clip uses the same card, without reclassifying its video track. */
    void clipHeardAlone() {
        clipCard = true;
        screenHeld = false;
        screenTime.end();
        if (!inCard) lay();
    }

    /** The card goes when its screen is recalled; pictures wait for the new surface. */
    void clipSeen() { clipCard = false; lift(); }

    /** Whether the sound shows in its card, laid or waiting under another card of the app. */
    boolean inCard() { return inCard; }

    /** Tells the card what is laid over the sound, when that changed. */
    void say(Overlay now) {
        latest = now;
        if (card == null || now.equals(said)) return;
        said = now;
        card.show(now);
    }

    /**
     * What plays replaces what played on the screen that is up, which it keeps: a screen
     * chosen for the sound before is the place of this one as well. A second sound handed
     * over while the first was on its screen laid its card, the screen went, the home screen
     * of the app came back under the card, then took it to the screen again.
     */
    void screenKept() {
        screenChosen = chosenBefore;
    }

    /** What played is over: its card goes, and no screen is held back for it. */
    boolean over() {
        awaitingClip = false;
        // A replacement still needs the window request interrupted by this departure.
        if (!musicLeaving) retryScreen = false;
        screenHeld = false;
        heardMeanwhile = false;
        chosenBefore = screenChosen;
        screenChosen = false;
        preparedSeen = false;
        clipCard = false;
        return lift();
    }

    /** The sound no longer shows in its card, which is taken away; false when it did not. */
    boolean lift() {
        if (!inCard) return false;
        inCard = false;
        takeCard();
        host.onSoundCardShowing(false);
        return true;
    }

    /** Takes the card laid away, if one is. */
    private void takeCard() {
        if (card == null) return;
        SoundCard lifted = card;
        card = null;
        said = null;
        lifted.lift();
    }
}
