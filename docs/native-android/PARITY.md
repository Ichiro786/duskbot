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
| 7 | Unreachable, removed, offline, asleep | Done | Card with reason, countdown and Try now; reconnects at once when the network changes or the app comes to the front; removed state on 401. A sleeping Cloud wakes with one held `POST /api/cloud/wake` when you send, tap Wake now, or open the app (a per-workspace setting), then reads with bounded backoff; states Waking, Starting, Reconnecting, Synchronizing; live only after the event stream's hello; limited and deleted Clouds say so; nothing polls ([WAKE.md](WAKE.md)). A workspace on the owner's own InstaBox machine is resumed through InstaBox's API with a key set up once (Settings → Workspaces → InstaBox wake), waits for `runtime.ready` and for dusk bot, one idempotent start per wake; a sanitized connection log can be copied or shared | | unit (`InstaBoxTest`), simulated (`WorkspaceWakeTest`, fake edge and fake InstaBox API), emulator (setup and log screens, shots 47–48); **awaiting real-world verification** against a real paid Cloud and a real suspended InstaBox machine |
| 8 | Quiet resume, presence | Partial | Notices while backgrounded become notifications | Presence beats | CI build only |
| 9 | Account sign-in, cloud picker | Partial | Sign in from Settings with Google in the browser (PKCE, state sealed in the vault, 15-minute limit), an 8-digit email code, or a code from the desktop; profile with photo, name and email; the account's own Clouds and whether they sleep; sign out with confirmation; the session kept in the vault and checked at launch; an owned Cloud is woken through the account service | Pairing a Cloud from the account's list (pairing still goes through a QR, code or link) | unit (`AccountTest` against a fake account service); CI build only (screens); not tried against the real dusk.bot service |
| 10 | AI data consent | Not built | | First-run consent screen | |
| 11 | Home | Partial | One header for all three styles with the account photo, workspace chip and New bot; pinned bots and rooms once (tiles), the rest in the saved order, in each style, with folders; needs-you, working and unread states; frosted hold menus for bots and rooms: pin, mark read, reorder, select, new room; reorder pinned or other chats by a long press on the row or a drag on its handle, with springs and haptics, kept per workspace on the phone and bot order saved with `PUT /api/bots/order`; multi-select with pin, read and new room; pinned bots as launcher shortcuts | Pull to refresh, open on desktop; room pins and room order stay on the phone (the workspace keeps none for rooms) | unit (`HomeLayoutTest`), emulator (pinned reorder, room pin, chats reorder) |
| 12 | Search | Done | Every conversation through `/api/search`; a hit opens its conversation and highlights the message | Recent searches | emulator (search screen) |
| 13 | New bot | Done | Name, colour, body with a live preview | | CI build only |
| 14 | Chat | Partial | History with paging back, session labels, streaming, markdown (headings, lists, tasks, quotes, tables, code with highlighting and copy), tool steps folded into an expandable chip, stop, failed sends with retry and discard | Thinking blocks, digests, steer and queued messages | unit (markdown, timeline), emulator (history, send) |
| 15 | Conversations per bot | Done | Switcher sheet, new, rename, delete, open from search or profile | | CI build only |
| 16 | Rooms | Partial | Transcript with speakers, send, stop; composite pixel avatar; new room with members and who answers (dusk picks, everyone, mentions, one lead); room sheet with members and mode (changeable from an admin phone); @mention suggestions sent as `mentions` ([ROOMS.md](ROOMS.md)) | Adding or removing members after creation, room bulletin, holds | unit (`RoomsTest`), emulator (create, mention, sheet); mode change untested (needs an admin phone) |
| 17 | Message actions | Done | Hold a message: it lifts over a blurred, dimmed screen with a reaction bar (👍 👎 ❤️ 😂 🎉 👀, the set the server accepts) and the phone app's actions in its order: reply, copy, select text, share, read aloud, regenerate, edit (own), delete from here down (with the same confirmation), pin or unpin, report (mail to hello@dusk.bot). Links, code, images and files in the message add open, copy, share and save. Swipe right to reply, with haptics. Reaction chips under bubbles toggle. Pinned message bar jumps to the message. Works in all three conversation styles | A hold menu on tool steps (a tap still opens their detail) | unit (`MessageActsTest`), emulator (hold menu, reaction) |
| 18 | Chat menu | Partial | Model and thinking level from the bot's profile; "Watch its computer"; share the whole conversation as text | Find in chat | emulator (model page) |
| 19 | Composer | Partial | Draft per conversation, dictation (RecognizerIntent), send, stop, reply and edit context, @mentions in rooms; a model chip opens a sheet to choose the model and reasoning level for the conversation | Slash commands, voice call | emulator (focus, keyboard, send, mention) |
| 20 | Attach | Done | Photo Picker, camera (permission + FileProvider), files (SAF); 50 MB limit; per-file progress and errors; image previews | | emulator (picker opens and keeps the keyboard), CI build only (uploads) |
| 21 | Cards | Partial | Ask and approval cards: options, a free answer, dismiss, answered, expired and stopped states, through `/respond` or the card PATCH | Credential, sign-in, connector, setup, routine, webhook, model, skill, MCP, purchase and the other kinds show as plain messages | CI build only |
| 22 | Widgets and apps in messages | Not built | | Sandboxed WebView per card | |
| 23 | Viewers | Partial | Image viewer with pinch and double-tap zoom; code blocks scroll and copy; tables scroll | Full-screen code and table viewers | CI build only |
| 24 | Computer view, take control | Partial | The bot's browser, live: the page at the phone's shape, start page when blank, title and host bar with in-place address, take control and hand back (explicit hold only), taps, long-press drag, momentum scroll, pinch zoom and pan, key row, typing, paste, clipboard, back, forward, reload, tabs, page dialogs, full screen, landscape, restart, stop the bot; reconnects after drops, rotation and backgrounding ([BROWSER.md](BROWSER.md)) | The desktop of a bot with its own computer (VM or cloud computer): a different channel, not ported; those bots get a sheet that says so and offers their browser | unit (`BrowserTest`), end-to-end (`InteropTest` and `JourneyTest.browser` against a real Chrome); Return from the key row failed to search on some emulator runs, cause open ([BROWSER.md](BROWSER.md)) |
| 25 | Routines | Done | List for all bots or one bot, on/off, run now | Next-run time | CI build only |
| 26 | Connectors | Not built | | | |
| 27 | Vault | Not built | | | |
| 28 | Notifications | Partial | Local notifications for workspace notices while the app is in the background; permission prompt from settings | FCM push while the app is closed: needs this package registered in the workspace's Firebase project | CI build only |
| 29 | Settings | Partial | Appearance as three separate choices (app theme: AMOLED Pixel, Tonal Expressive, Quiet Ink or System; home screen style; conversation style), each with a live preview, plus System/Light/Dark/Black, Material You, 13 skins, text size, haptics, reduced motion; workspaces, routines, paired phones, notifications, about with licences | Language, advanced mode, feedback, help, privacy, terms, updates | unit (defaults), emulator (appearance) |
| 30 | Outbox while offline | Done | Messages queue with their `sendId` in a Keystore-sealed file, survive restarts, go in order once the workspace is live, and once each across lost answers; refusals become Retry or Discard | | unit (`OutboxTest`), simulated (`WorkspaceWakeTest`) |
| 31 | Shortcuts, share, haptics, status bar | Done | Long-press launcher shortcuts for the pinned bots; share into the app (text), share a message out, haptics, edge to edge | | CI build only |
| 32 | APK self-update | Not built | | | |
| 33 | Bot profile | Done | Name, title, about, colour, body, pin, approval mode, conversations, routines; model and thinking level per engine (`/api/instances`); instructions with the server's size limit; memory notes to read, edit (with the hash the server checks, so a note the bot changed meanwhile is not overwritten) and delete; skills to read and switch on or off | Creating skills, connectors and the vault (rows 26 and 27); approval mode "edits" and "custom", which depend on the engine, show only when already set | emulator (each page opens and loads) |
| 33a | Providers | Partial | Settings → Providers lists every AI the workspace knows, grouped by what each still needs, and opens a page per provider with version, model count or why it isn't ready; installs one the workspace can install itself, with progress; signs in by pasted code (Claude) or device code; signs out; a real one-line check; refreshes models | API keys can't be added from the phone (they must be sealed for the workspace first); a browser sign-in that returns to the computer (ChatGPT) is finished there, and the screen says so | interop against an isolated workspace (`InteropTest.providers`), emulator (list, and a check from a provider's page, shots 50–51) |

Native-only rows from the brief:

| Feature | Status | Verification |
|---|---|---|
| AMOLED Pixel default on a fresh install | Done | unit (`AppearanceTest`), emulator screenshots |
| Three presets from one architecture | Done | emulator screenshots of each preset |
| App theme, home style and conversation style chosen separately | Done: three DataStore keys; the old single preset fills any key not yet set, so an update keeps the look | unit (`AppearanceTest`), emulator (Tonal home and Ink chat on the AMOLED theme) |
| Every preset in every colour mode (System, Light, Dark, AMOLED Black) | Done: style and colours are separate settings | unit (`AppearanceTest`), emulator screenshots of Tonal in Light and Black and AMOLED Pixel in Light |
| Appearance persisted in DataStore, never reset on update | Done: only keys the person sets are written | unit (defaults) |
| Real backdrop blur | Done: Haze 1.6, RenderEffect on API 31+ | emulator screenshots |
| Keyboard and + fix | Done | emulator (`ComposerKeyboardTest`, `JourneyTest`) |
| Separate application id | Done: `bot.dusk.nativeapp` | CI build |
| Installs over the previous release | Done: same committed signing key, version code from the CI run number | emulator (`UpgradeTest` installs the 0.4.0 APK, pairs it, upgrades in place) |
| Frosted menus and dialogs, no Material 2 dropdowns or alerts | Done: `GlassMenu`/`GlassDropdown`, `GlassDialog` | emulator screenshots 31, 35–37 |
