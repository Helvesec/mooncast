package tv.mooncast.receiver.media;

/** Selects a player's engine with its caption board and the sender's current track choices. */
interface PlayerEngines {
    PlatformPlayer.Factory of(Trial asked, CaptionBoard captions, SenderTracks chosen);
}
