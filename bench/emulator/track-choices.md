# Sender audio and subtitle choices

Use an emulator with MoonCast running and the usual forwarded receiver ports.
Hold the emulator bench lock. Run `player-media.sh` to generate the media, then serve its output with
`media_server.py` as for `player-trial.sh`. Run:

```sh
bench/emulator/track-choices.sh http://MEDIA_HOST:8673/sound/choices.m3u8
```

Optional sender arguments, such as `--identity FILE`, follow the URL. This order
starts with French audio (880 Hz), enables English subtitles at 3 seconds, changes
audio to English (440 Hz) at 8 seconds, changes subtitles to French at 13 seconds,
and turns subtitles off at 18 seconds. Each choice uses `selectedMediaArray`.
The initial choice is sent once; each later change is repeated three times, as
the sender does. The video and its position continue.
Open the HUD after each choice: audio and subtitles must describe the tracks that
actually play. Captions name their language and the current second.

The harness tests prove the protocol order and the media3 adapter tests prove the
selection parameters and HUD reports. Actual decoding and audible changes require
this native check; the JVM tests do not prove them.

## Television remote choices

The generated `sound/choices-ladder.m3u8` adds three video heights to the same two
audio languages and two subtitle tracks. Its video and audio cover 60 seconds,
with four-second segments; the separate 90-second adaptation ladder is unchanged.
To leave the choices to the remote first:

```sh
bench/emulator/play.sh play http://MEDIA_HOST:8673/sound/choices-ladder.m3u8 --as-iphone --media-type streaming --for 60
```

Open the full HUD. Down from Play or the progress bar visits Quality, Audio and
Subtitles. OK opens that list; Up/Down highlight, OK applies, Back cancels.
A filled circle marks the current selection. An open list keeps the HUD visible.
The list scrolls with large system fonts. Try Auto, each height, both audio
languages, captions and Off, while playing and paused. Position and pause must
stay unchanged. Then run `track-choices.sh` with this same URL to check that an
explicit sender choice replaces the corresponding remote choice. Automatic
sender choices leave remote choices intact.

Preferences last through successive videos from the same connected sender:
audio and captions by language, video by height or the closest lower supported
height. If no equivalent exists the sender/default selection applies until an
equivalent is offered again. Disconnecting the sender resets the preferences.
No local choices are added to AirPlay responses. In the recorded audio-change
sequence the sender queries `selectedMediaArray`, then sends its explicit choice;
the existing protocol reply remains unchanged.
