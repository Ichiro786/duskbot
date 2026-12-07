# Waking a sleeping Cloud from the native app

A dusk Cloud (the "InstaBox" VM) goes to sleep when nobody uses it, so its owner pays nothing while it idles. The phone
has to get it back without the person thinking about it. It must also never keep the machine awake, and never say
"connected" before the workspace can take a message.

## What the edge does, and what that rules out

A Cloud home sits behind a public edge. While the home sleeps, the edge answers in its place:

| Answer | Means | Phone reads it as |
|---|---|---|
| `503`, `x-dusk-cloud-power: asleep` | Asleep, nobody is waking it | `Power.Asleep` |
| `503`, `x-dusk-cloud-power: waking` (or a bare `Retry-After`) | The machine is starting | `Power.Waking(retryAfter)` |
| `429`, plain text "woken too often" | Wake limit reached for this hour | `Power.Limited(retryAfter)` |
| `410`, `x-dusk-cloud-power: gone` | The Cloud was deleted | `Power.Gone` |
| `5xx` provider pause page | The provider paused the sandbox | `Power.Waking(5 s)` |

A read (`GET`) never wakes the machine. A credentialed `POST` does, and the edge holds that request until the home
answers, for up to about 25 seconds. So pinging a sleeping VM wakes nothing. Polling would cost reads and could still
leave the machine asleep, and a keep-alive would cost the owner money. The phone does none of these.

The older edge header, `x-omb-cloud-power`, is still read.

## The phone's side

`protocol/CloudPower.kt` reads those answers (`Power.of`) from every refusal (`Reply.refusal()` → `HttpError.power`).
`Connector.connect` reports the power word ahead of any other route error, so one dead LAN route can't hide
"asleep".

`CloudWake.untilReady(open, wake, stage)` brings a home up:

1. One wake request: `POST /api/cloud/wake {"intent":"click"}`, with a 40 s timeout to cover the edge's hold. It goes
   only to the public edge (`Connector.wake`): first the address whose refusal carried the edge's power word, then the
   paired origin, then any other HTTPS route. A LAN address, the relay and the home's own tunnel are never asked,
   because nothing there can start a paused machine. A wake that got no answer at all is sent again on the next try.
2. Reads with bounded backoff (2, 4, 8, 15 and 30 s) while the machine starts. It wakes again only if a read finds the
   home asleep, which is what a wake that never took leaves behind.
3. It stops at once on `Limited` (shows when the Cloud can wake again), `Gone` or `401`.
4. It gives up after the last try, and the workspace falls back to its normal offline backoff.

`Workspace` (the app's connection loop) decides **when** to wake:

| Trigger | Wakes a sleeping Cloud? |
|---|---|
| The person sends a message | Yes, always |
| The person taps **Wake now** | Yes |
| The app launches or comes to the foreground | Only with **Wake when you open dusk bot** on (per workspace, on by default) |
| The network comes back or changes while the app is open | Same as foreground |
| The app comes to the front while the workspace shows Offline | Same as foreground: the next try may wake it |
| The app is in the background | Never |
| The Cloud falls asleep while the app stays open | No. It shows "asleep" and waits for one of the above. A "power off" event from the workspace skips the offline backoff and goes straight to asleep |

A Cloud found asleep with no reason to wake shows **Asleep** and sends nothing more, with no timer. Wake attempts are
deduplicated: there is one connection loop per workspace, and a wake held by the edge is never asked again.

## Why 0.3.0 did not wake a Cloud in daily use

The wake went to the first route in the connection order: a LAN route if the home had one, else the route that worked
last. A phone learns the home's routes after it connects, and a Cloud home can list its link agent's own tunnel as well
as the edge. Once the phone had used one of those, every wake went there. A paused home answers nothing on them, so the
wake failed without the edge's word. The phone never sent it again and gave up after its tries. Opening the app from
Offline then only read again, and the edge never wakes a home for a read. The tests had one route, so they passed.

0.4.0 sends the wake to the edge only, sends a wake that never arrived again, and lets opening the app from Offline
wake the Cloud too.

## Waking through the dusk account

A machine the provider paused through its API does not start on a visit to its address, so an edge wake alone can
miss it. When this phone is signed in to the dusk account that owns the Cloud (Settings, Account), the wake also goes to
the account service: `POST /api/cloud/desktop/wake {intent:"click"}` with the account's bearer token, plus
`paused: true` when the edge answered with the provider's pause page. The service powers the Cloud on from the
control plane, and with `paused` it first reconciles a machine the provider paused while the service still read it as
running. The phone then sends the edge wake too and reads with the same bounded backoff.

- The account's Clouds come from `GET /api/cloud/desktop/session`. Only Clouds the account owns, outside a team and
  managed by dusk, count. A workspace matches one by its origin or one of its HTTPS routes.
- When no route answers at all and the account says the Cloud sleeps, the phone shows Asleep instead of Offline, and
  wakes it on open if the workspace's setting allows.
- Signing out stops this. Pairing is not affected either way.

## States the person sees

Shown in the connection banner and the home dot:

| State | Banner | Dot |
|---|---|---|
| `Connecting` | Reconnecting… (after 2.5 s) | tertiary |
| `Waking(Waking)` | Waking workspace… | tertiary |
| `Waking(Starting)` | Starting services… | tertiary |
| `Syncing` | Synchronizing… (after 2.5 s) | tertiary |
| `Online` | (hidden) | green |
| `Asleep` | *Cloud* is asleep · Wakes when you message, plus **Wake now** | outline |
| `Limited` | *Cloud* was woken too often · It can wake again in … | outline |
| `Offline` | the reason, a countdown and **Try now** | error |
| `Removed` / `Gone` | This phone was removed / *Cloud* was deleted | error |

`Online` is set only when `/api/events` has answered with its `hello` frame, not when the snapshot arrives
(`Syncing`). So the app never says it is connected before the workspace's services are up.

## Conversations and messages while it sleeps

- **Kept conversations.** A few seconds after the conversations last change, and only once the workspace itself sent
  them, they are written to `noBackupFilesDir/places/<sha256(placeId)>/snapshot.bin`. Each conversation keeps its last
  60 messages. The file is sealed with AES-256-GCM under an Android Keystore key (`dusk.places.v1`) that never leaves
  the device. On launch they are shown before the first connection, so a sleeping Cloud still shows its chats.
- **Outbox.** A message is shown at once and queued with its `sendId` in `outbox.bin`, sealed the same way. The queue
  is sent in order once the workspace says hello. A send whose answer was lost stays at the front and goes again with
  the same `sendId`, which the workspace answers with the message it already took. So each message arrives once, across
  lost answers, sleeps and app restarts. A 4xx that a retry would get again marks the message failed (Retry or
  Discard). Timeouts, throttles, the edge's sleep words and 401s stay queued.
- Forgetting a workspace erases its kept conversations, its queue and its wake setting.

Several workspaces each have their own files, setting and loop. Only the active workspace connects.

## Verification

| What | How | Category |
|---|---|---|
| Edge answers → `Power` | `CloudPowerTest.readsTheEdgesAnswers`, `refusalsCarryTheEdgesWord` | unit |
| One wake, reads while starting, bounded, refusals end it | `CloudPowerTest` (fake clock) | unit |
| Wake against an HTTP edge that holds the POST and refuses reads while asleep | `CloudPowerTest.wakesASleepingHomeThroughItsEdge` (in-process fake edge) | simulated |
| Asleep stays asleep with no further requests; a send wakes it once; the message goes once; live only after hello | `WorkspaceWakeTest` (app module, socket fake Cloud) | simulated |
| Kept chats shown before the wake; a queued message from last time goes once across a lost answer | `WorkspaceWakeTest` | simulated |
| Open-to-wake follows the per-workspace setting | `WorkspaceWakeTest` | simulated |
| Outbox order, dedupe, refusals, encoding, old files | `OutboxTest`, `RoomsTest` | unit |
| A wake goes to the edge even when a dead LAN route and a dead tunnel are tried first; a wake that never arrived is sent again | `CloudPowerTest.theWakeGoesToTheEdgeWhateverRouteWorkedLast`, `aWakeIsNeverSentToALanAddressOrTheRelay`, `aWakeThatNeverArrivedIsSentAgain` (each fails on 0.3.0's routing) | simulated |
| The account service wakes an owned Cloud, with `paused` for a provider-paused machine; only owned, non-team, managed Clouds count | `AccountTest.theSessionListsOnlyTheAccountsOwnCloudsAndWakesThem` (fake account service) | simulated |
| A machine the provider paused wakes through the account; a Cloud the account says sleeps shows Asleep when no route answers | `WorkspaceWakeTest.aMachineTheProviderPausedWakesThroughTheAccount`, `aCloudTheAccountSaysSleepsShowsAsleepWhenNoRouteAnswers` | simulated |
| Against a real sleeping Cloud or a suspended InstaBox | not run: it needs a paid Cloud and the owner's account, neither of which was available or approved | untested |

## Credit

The sleep-and-wake experience follows the approach of Codync (Apache License 2.0, © 2026 Po Kai Lee). Its relay wakes
a provider VM when a message arrives, and its client says "Sleeping · wakes when you message" and "Waking the
computer…". No Codync code is included. dusk's wake runs on dusk's own edge contract, described above. For 0.4.0, Codync's
site could not be reached from the build environment, so the 0.4.0 changes rest on dusk's own edge and account service
code, not on a new reading of Codync.
