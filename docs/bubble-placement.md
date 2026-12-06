# Bubble placement contract

The launcher selected as Android's HOME app can suggest where MoonCast places its music
bubble on the launcher's screen. With version 1 the overlay uses the ordinary bubble.
Version 2 also lets the launcher choose the AirPlay card with MoonCast's glass and shadow.
Version 3 lets the launcher draw the card's frame itself. Without a valid suggestion the
ordinary bubble stays in its usual bottom-left corner.

## Trust and lifetime

This is a cooperative contract with the selected launcher. MoonCast checks the Binder
caller's UID, that the named package belongs to it, and that this package is the selected
HOME app. It checks the selection again before applying a request. Other applications,
including other installed launchers, cannot use the endpoint.

While a preference exists and a bubble is shown, MoonCast also rechecks the selected HOME
every 500 ms. It revalidates a retained preference when the next bubble appears. There is
no idle polling without a preference or while no bubble is shown.

The launcher must request its area from `onResume`, withdraw it from `onPause`, and withdraw
again when destroying that activity. Use a separate `new Binder()` as an activity-lifetime
token, and reuse it for that activity's requests and withdrawals. A new activity uses a new
token. This token is not a window token or an assertion that a window is focused. Its death
ends the request if the process dies; activity destruction alone does not kill it.

Android 11 does not let an ordinary application verify that another application's activity
is visible without additional access. Being the selected HOME app does not prove visibility.
Consequently, a selected launcher that deliberately sends requests from the background can
violate this contract. MoonCast does not claim to prevent that misuse. When its existing
accessibility service reports another application's window, MoonCast can revoke a current
request; this observation is not used to authorize callers and does not replace `onPause`.
A window event alone does not prove visibility: an event from a background application can
also revoke the area.
MoonCast windows and temporary System UI panels, such as the volume panel, do not revoke it.
There is no new permission, accessibility capability, or viewer setting for this feature.

The area is temporary, is not saved to disk, and does not reopen a hidden bubble. Withdrawing
it, changing the selected launcher, or losing the caller process restores the default place.
The area remains across session endings and removal of individual bubbles, so a launcher
that stays resumed need not request it again for the next bubble. Destruction of the endpoint
after its last client unbinds also revokes it. A revoked request is never restored automatically;
the visible launcher must send a fresh request.
A withdrawal applies only to the matching UID, package and token. An old activity cannot
withdraw a newer activity's request.

## Coordinates and fit

Send four integers in this order: `left`, `top`, `right`, `bottom`. They are fractions of the
physical screen multiplied by **10000**, measured from its top-left corner, independent of
layout direction and density. For example, `(500, 1500, 6000, 8500)` is the area from 5% to
60% of the screen width and 15% to 85% of its height.

All coordinates must be within `0..10000`, with `left < right` and `top < bottom`. MoonCast
rounds pixel edges inward. The ordinary bubble uses the area's top-left corner when the
whole measured glass fits at its ordinary size and the viewer's font scale. Leave room
for the tallest bubble layout at the viewer's font scale. A track change can move the
bubble back to its default corner when the area becomes too small.

An AirPlay card request can span up to 80% of the screen width and 80% of its height, with
a total area of at most half the screen. The service checks these limits on the four
integers before queueing the request. An oversized card request returns **0** and leaves
the previous preference in effect. Ordinary bubble requests keep their original fit rules.

The AirPlay card fills an allowed frame as long as inward rounding leaves at least one
pixel in each dimension. An empty pixel frame uses the ordinary bubble at its default
corner. The card uses a note when the stream has no artwork and shows the times when they
are known. Its header, artwork, playback mark and progress follow the receiver's layout
direction. The existing remote playback controls apply to both forms. When a request is
withdrawn or revoked, the overlay returns to the ordinary bubble. Malformed requests
leave the previous valid request in effect.

Both forms pass touches through to the app underneath while using a launcher placement
and while returning to the default corner. The ordinary bubble at its default position
keeps its own touch controls.

Ordinary bubble moves use the existing 250 ms ease-out movement and respect Android's
animation duration setting. An AirPlay card takes its new position and dimensions in the
same window update. The glass and its separate shadow follow the same bounds.

For a launcher-drawn frame, MoonCast draws the same AirPlay card content and leaves the
frame transparent. The launcher supplies the tint, border, blur and shadow it wants.
The window keeps passing touches through and its contents keep the same opacity. The
launcher can restore MoonCast's glass and shadow in the same rectangle with a new card
request with frame owner `0`, or with a V2 card request. Withdrawing the placement brings
back the ordinary bubble with its glass and shadow in the default corner.

## Frame lifetime for streamed AirPlay music

An accepted placement reserves an area across successive music sessions. For the card of
streamed AirPlay music, a launcher drawing the frame must also follow the active Android
media session for package `tv.mooncast.receiver`, tag `MoonCast music`, using its
existing authorized `MediaSessionManager` access. The placement endpoint grants no access
to media sessions.

Show the frame only while the launcher is resumed, that card's media session is active
and a V3 area with frame owner `1` is confirmed applied. Keep the frame hidden while the
request is queued. Remove it if that area is withdrawn, revoked, or rounds to an empty
rectangle, even while the media session is active. If the launcher cannot confirm the
applied area, use MoonCast's frame (owner `0` or V2). V3 reports queueing and provides no
notification of application or revocation.
Subscribe to `addOnActiveSessionsChangedListener` while resumed and examine the current
list immediately. Attach a controller callback to each matching session, including a
new session that appears while HOME stays in front.
Keep the frame through `STATE_PAUSED` while the area remains applied, including a closed
audio stream with a retained paused track. A pause keeps the card and its media session
available for Play. Empty or changed metadata, missing artwork and the end of an individual
audio stream do not signal that the card has gone.

When the session disappears from the active-session list or its controller reports
`onSessionDestroyed()`, remove the frame. MoonCast removes its V3 overlay windows before
releasing that media session in the same main-thread task. Callbacks arrive
asynchronously in the launcher process. Register the controller callback and recheck the
active-session list when resuming or reconnecting, so a missed callback cannot leave a
stale frame. The session used by media played from an address is a separate session.

Removing the visual frame at music end leaves the placement preference in force. A
launcher that remains resumed can keep the same Binder request for the next card. Its
ordinary `onPause` and `onDestroy` withdrawals still apply.

## Binder interface

Bind explicitly to:

```java
new ComponentName("tv.mooncast.receiver", "tv.mooncast.receiver.BubblePlacementService")
```

Applications targeting Android 11 or later should declare package visibility:

```xml
<queries>
    <package android:name="tv.mooncast.receiver" />
</queries>
```

All versions use the descriptor `tv.mooncast.receiver.bubble.IPlacementV1`. Transaction
**1** requests an area. Transaction **2** withdraws it. Both are synchronous Binder
transactions (`flags = 0`). Their reply describes the queue state. The receiver determines
overlay visibility and fit when it processes the request.

| Order | Parcel field | Value |
|---|---|---|
| 1 | `writeInterfaceToken` | `tv.mooncast.receiver.bubble.IPlacementV1` |
| 2 | `writeInt` | Contract version `1`, `2` or `3` |
| 3 | `writeString` | Calling application's package name, at most 200 characters |
| 4 | `writeStrongBinder` | Non-null activity-lifetime token |
| 5–8, request only | `writeInt` | Left, top, right, bottom in `0..10000` |
| 9, version 2 or 3 request only | `writeInt` | `0` ordinary bubble, `1` AirPlay card |
| 10, version 3 request only | `writeInt` | `0` MoonCast frame, `1` launcher frame (AirPlay card only) |

Read the reply with `readException()`, followed by `readInt()`: **1** means queued and **0**
means ignored. Unknown versions, trailing fields, malformed fields, file descriptors and
parcels larger than **1024 bytes** are refused. Other shape and frame owner values are
also refused.
No Bundle or caller-supplied Parcelable is decoded. Unknown transaction codes are not
handled. A launcher that supports older MoonCast builds can retry with V2 and then V1
while its activity is resumed, allowing the same spacing as for other requests. Follow
the [frame lifetime rules](#frame-lifetime-for-streamed-airplay-music) when drawing the frame.
Withdrawal may use any supported version and always carries the activity's same token.

Placement updates are limited to one accepted request every **250 ms**, at most four per
second. Excess requests are ignored, not buffered for later movement. Only one request can
wait for the main thread. Withdrawals are not rate limited; they must match the current or
pending token. If an update is ignored, a launcher may retry after 250 ms only while its
activity remains resumed. Do not retry a withdrawal with another token.

## Launcher example

The standalone [fixture client](../bench/bubble-placement/src/main/java/tv/mooncast/bench/bubble/PlacementClient.java)
shows the complete Parcel exchange without depending on receiver classes. The lifecycle
below assumes a bound service and an ordered worker for those short Binder calls:

```java
private final IBinder activityLifetime = new Binder();
private boolean resumed;

@Override protected void onResume() {
    super.onResume();
    resumed = true;
    if (service != null) sendArea(500, 1500, 6000, 8500);
}

// In ServiceConnection.onServiceConnected, after saving its IBinder:
// if (resumed) sendArea(500, 1500, 6000, 8500);

@Override protected void onPause() {
    resumed = false;
    withdrawArea(); // Transaction 2, with this activity's same token.
    super.onPause();
}
```

Bind while the activity exists, keep requests and withdrawals in order, then withdraw and
unbind in `onDestroy`. Recheck that the activity is still resumed before an asynchronous
placement call starts. Do not pass a package name supplied by another application. The
launcher remains responsible for only making requests for its own visible screen.

See the [emulator fixture](../bench/bubble-placement/README.md) for manual testing, including
the explicit background-misuse case. Its APK is separate from MoonCast and has no release
variant.
