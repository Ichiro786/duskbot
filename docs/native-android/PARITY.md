# dusk native for Android: parity with the phone app

Row numbers match the inventory in [README.md](README.md). **Done** means built on real workspace routes with no
stand-in data. **Partial** means part of the row is built and the rest is listed. **Not built** means nothing for that
row exists in the native app yet: there is no screen, button or menu entry for it, so nothing in the app is dead.

Verification column:

- **unit**: JVM tests.
- **interop**: `InteropTest` against a real harness, link service and companion.
- **emulator**: `JourneyTest` or `ComposerKeyboardTest` on the CI emulator, paired to the fixture.
- **CI build only**: compiled and linted, not yet exercised by a test.

| # | Feature | Status | What exists | What is missing | Verification |
|---|---|---|---|---|---|
| 1 | Pair by QR | Done | CameraX + ML Kit scanner; links, store QRs and sign-in QRs are told apart | | unit (scanned inputs), CI build only (camera) |
| 2 | Pair by typed code or link | Done | 12-character code with an optional server address; pasted links | | unit (HKDF vectors), interop |
| 3 | Pair errors | Done | Expired, used, unknown, mismatch, refused, limited, unreachable, relay unavailable, invalid, store QR, sign-in | | unit |
| 4 | App links | Partial | `duskbot://pair`, `duskbot://open?bot=&thread=`, shared `https://dusk.bot` links pasted or scanned | `https://dusk.bot` intent filters with autoVerify: `assetlinks.json` would have to list this app's signing key (a backend change) | unit (link parsing) |
| 5 | Several places | Done | Pair many, switch from home or settings, forget (tells the workspace first) | Renaming a place | emulator (pairing), CI build only (switch, forget) |
| 6 | Route racing, re-learning routes | Done | Companion, https and relay racing; routes re-learned on every connect; last-used route first | WebRTC transport | unit, interop |
| 7 | Unreachable, removed, offline | Partial | Card with reason, countdown and Try now, shown after 2.5 s offline; reconnects at once when the network changes or the app comes back to the foreground; removed state on 401 | Waking dusk clouds (`/api/cloud/wake`) | CI build only |
| 8 | Quiet resume, presence | Partial | Notices while backgrounded become notifications | Presence beats | CI build only |
| 9 | Account sign-in, cloud picker | Not built | | The account service is not live (`mobile-readiness.md`) | |
| 10 | AI data consent | Not built | | First-run consent screen | |
| 11 | Home | Partial | Every bot and room by recency in each style, with folders that open and close, needs-you, working and unread states and unread counts: a pinned carousel with bot and room counts (AMOLED), cookie pinned bots and segmented rows (Tonal), bare sprites on paper (Ink); long-press pin/unpin and mark read/unread | Drag reorder, pull to refresh, open on desktop | emulator |
| 12 | Search | Done | Every conversation through `/api/search`; a hit opens its conversation and highlights the message | Recent searches | emulator (search screen) |
| 13 | New bot | Done | Name, colour, body with a live preview | | CI build only |
| 14 | Chat | Partial | History with paging back, session labels, streaming, markdown (headings, lists, tasks, quotes, tables, code with highlighting and copy), tool steps folded into an expandable chip, stop, failed sends with retry and discard | Thinking blocks, digests, steer and queued messages | unit (markdown, timeline), emulator (history, send) |
| 15 | Conversations per bot | Done | Switcher sheet, new, rename, delete, open from search or profile | | CI build only |
| 16 | Rooms | Partial | Room transcript with speakers, send, stop | @mentions menu, member list | CI build only |
| 17 | Message actions | Partial | Copy, reply, edit and resend (own messages), share, read aloud; copy, read aloud, share and more under the newest reply | Pin, react, regenerate, report, select text, swipe to reply | emulator (reply actions) |
| 18 | Chat menu | Not built | | Find in chat, model picker, copy or share the chat | |
| 19 | Composer | Partial | Draft per conversation, dictation (RecognizerIntent), send, stop, reply and edit context | Slash commands, mentions, voice call | emulator (focus, keyboard, send) |
| 20 | Attach | Done | Photo Picker, camera (permission + FileProvider), files (SAF); 50 MB limit; per-file progress and errors; image previews | | emulator (picker opens and keeps the keyboard), CI build only (uploads) |
| 21 | Cards | Partial | Ask and approval cards: options, a free answer, dismiss, answered, expired and stopped states, through `/respond` or the card PATCH | Credential, sign-in, connector, setup, routine, webhook, model, skill, MCP, purchase and the other kinds show as plain messages | CI build only |
| 22 | Widgets and apps in messages | Not built | | Sandboxed WebView per card | |
| 23 | Viewers | Partial | Image viewer with pinch and double-tap zoom; code blocks scroll and copy; tables scroll | Full-screen code and table viewers | CI build only |
| 24 | Computer view, take control | Not built | | Needs its own protocol spec | |
| 25 | Routines | Done | List for all bots or one bot, on/off, run now | Next-run time | CI build only |
| 26 | Connectors | Not built | | | |
| 27 | Vault | Not built | | | |
| 28 | Notifications | Partial | Local notifications for workspace notices while the app is in the background; permission prompt from settings | FCM push while the app is closed: needs this package registered in the workspace's Firebase project | CI build only |
| 29 | Settings | Partial | Appearance (preset, System/Light/Dark/Black, Material You, 13 skins, text size, haptics, reduced motion), workspaces, routines, paired phones, notifications, about with licences | Language, advanced mode, feedback, help, privacy, terms, updates | unit (defaults), emulator (appearance) |
| 30 | Outbox while offline | Partial | Failed sends stay with Retry; `sendId` keeps resends idempotent | Queue that survives a restart and sends itself when back online | CI build only |
| 31 | Shortcuts, share, haptics, status bar | Partial | Share into the app (text), share a message out, haptics, edge to edge | App shortcuts | CI build only |
| 32 | APK self-update | Not built | | | |
| 33 | Bot profile | Done | Name, title, about, colour, body, pin, approval mode, conversations, routines | Soul, skills, memory | emulator (opens from the chat header) |

Native-only rows from the brief:

| Feature | Status | Verification |
|---|---|---|
| AMOLED Pixel default on a fresh install | Done | unit (`AppearanceTest`), emulator screenshots |
| Three presets from one architecture | Done | emulator screenshots of each preset |
| Every preset in every colour mode (System, Light, Dark, AMOLED Black) | Done: style and colours are separate settings | unit (`AppearanceTest`), emulator screenshots of Tonal in Light and Black and AMOLED Pixel in Light |
| Appearance persisted in DataStore, never reset on update | Done: only keys the person sets are written | unit (defaults) |
| Real backdrop blur | Done: Haze 1.6, RenderEffect on API 31+ | emulator screenshots |
| Keyboard and + fix | Done | emulator (`ComposerKeyboardTest`, `JourneyTest`) |
| Separate application id | Done: `bot.dusk.nativeapp` | CI build |
