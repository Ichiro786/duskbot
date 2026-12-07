# dusk native for Android: changes

## 0.4.3

### Glass and surfaces

- Glass is now drawn from one set of tokens per style and per surface (floating bars, headers, sheets and menus), so
  AMOLED Pixel, Tonal Expressive and Quiet Ink each keep their own character in every combination of theme, home
  layout and conversation style.
- The home search bar is translucent in every style. In Tonal it was an opaque grey block; in dark modes it is now a
  black-tinted glass with real blur that lets the list show through, with a hairline edge. Each home style has its own
  height, icon and shadow.
- Tonal and Ink conversations get a frosted header once messages scroll under it: Tonal fades out at a soft edge, Ink
  adds a hairline. Pixel keeps its rounded frosted header.
- The composer, model chip, reaction bar, message menu and pinned bar follow the conversation style rather than the
  app theme. The + button morphs its shape and colour when the attachment picker opens; the send button fades between
  its states.

### Motion

- A streaming reply no longer re-parses its whole Markdown every frame: finished blocks are kept and only the open
  block is parsed again.
- A new message no longer makes the list slip when you are at the bottom; it stays pinned.
- Bubbles no longer measure their position every frame; it is read only when you hold a message.
- Press feedback and selection colours animate without recomposing the screen.

## 0.4.2

### Chat

- A reply's entrance and word-by-word reveal now play once, when it arrives. Before, a recent reply played again every
  time it scrolled back into view, and history loaded after a reconnect could play too.
  - Cause: whether to animate was decided inside each list row, whose state is dropped when the row scrolls away.
  - Now the chat decides once per message: only messages that arrive live after the last one shown, and within the
    last minute, animate.
- Lighter scrolling, for less heat:
  - only the newest message animates its size;
  - the frosted glass blurs a downscaled copy of what is behind it (Haze's automatic input scale);
  - no row replays its reveal, which re-parsed its text on every frame.
- **Model and reasoning from the composer**: a chip above the composer shows the bot's model and reasoning level and
  opens a frosted sheet:
  - the reasoning levels the model offers;
  - every engine's models, with unavailable ones greyed and the reason shown.
  A choice is saved on the workspace for the conversation.

### Providers (Settings → Providers)

- Laid out like the rest of Settings: a summary of how many are ready, then every AI the workspace knows, grouped
  as Ready, Needs sign-in, Not installed, API key and Unavailable. Each row shows its version and model count, or why it
  isn't ready.
- Each provider opens its own page: its status, version, models and account, and its actions as rows. From there you
  can:
  - install it, when the workspace can install it itself, with progress;
  - sign in by pasting a code (Claude) or with a device code;
  - sign out;
  - send a real one-line check;
  - refresh its models.
- Not here yet:
  - **API keys.** A key must be sealed for the workspace before it leaves a device, and the phone can't seal one yet,
    so the screen sends you to the computer and links the provider's key page.
  - **Browser sign-ins that return to the computer** (ChatGPT) finish on the computer, and the screen says so.

## 0.4.1

A reliability hotfix: a workspace on your own free InstaBox machine now wakes by itself. The UI and everything else are
as in 0.4.0.

### Installing over 0.4.0

- Same application ID and signing key, and a higher version code, so it installs in place. Pairings, chats, drafts and
  queued messages are kept. The vault gains one optional field per workspace (the InstaBox link); an older vault reads
  as before.

### Your own InstaBox machine wakes

- Root cause ([WAKE.md](WAKE.md), "Why 0.4.0 still did not wake a workspace on a free InstaBox machine"):
  - InstaBox suspends an idle machine, and then nothing on it answers.
  - Only InstaBox's API starts it again, with a key from the owner's InstaBox workspace, and nothing in dusk held one.
  - 0.4.0's wake reached only Clouds dusk manages, so this workspace showed Offline and backed off for good.
- **One-time setup**, as Codync does it (Settings → Workspaces → InstaBox wake):
  - create a key on InstaBox with `machines:read` and `machines:write`, paste it, and confirm the machine (picked by
    the workspace's address, or the only one);
  - the key is sealed in the vault and shown only as `ibk_…` plus its last four characters;
  - Replace and Remove are on the same screen.
- **Waking:**
  - Opening the app, coming back to it, sending a message or tapping Wake now resumes a suspended machine (or starts a
    stopped one) through InstaBox's API.
  - The phone waits until InstaBox reports it ready and dusk bot answers, then connects. The existing banner shows
    Waking workspace… and Starting services….
  - One idempotency key per wake, so concurrent triggers and retries make one start.
  - A key problem (expired, rejected, missing scope, free hours used up) is said once, and InstaBox is not asked
    again until the key is replaced.
  - Nothing polls and nothing keeps the machine awake.
- **Connection log** (Settings → Workspaces → Connection log): the steps, InstaBox states, answers and timings for the
  workspace in use, with keys, tokens and addresses removed. Copy or share it.
- **Not verified against a real suspended InstaBox machine.** This session's network refuses `api.instabox.sh`.
  Tested against a fake InstaBox API and a fake workspace (`InstaBoxTest`, `WorkspaceWakeTest`) and on the CI
  emulator (setup screen and log, shots 47 and 48). Steps to check it on your machine are in
  [WAKE.md](WAKE.md#checking-it-on-a-real-free-instabox-machine).

### Outside the app (main CI)

- Server tests on Windows: a recorded video's last byte is now sent after its file is closed
  (`server/page-files.ts`), and the host lazy-claim end-to-end test scales its waits for slower hosts.
- Renderer smoke tests: the computer panel test waits for the waking screen that opening the panel now shows, and the
  presets import test waits for the dialog's file input.

## 0.4.0

### Installing over 0.3.0

- Same application ID and signing key, and a higher version code (the CI run number), so it installs in place.
  Pairings, appearance and drafts are kept where 0.3.0 kept them. CI installs the 0.3.0 APK people have, pairs it, installs this build
  over it and checks the pairing still opens the workspace (`UpgradeTest`, shot 46).
- The vault gains two optional fields (the account and a pending browser sign-in); an older vault reads as before.
  A vault that exists but cannot be opened is never overwritten any more: the app says it couldn't save instead.

### Sleeping Clouds wake (InstaBox)

- Root cause found and fixed ([WAKE.md](WAKE.md), "Why 0.3.0 did not wake a Cloud in daily use"). The wake went to the
  first route the phone tried: often a LAN address, the relay or the home's own tunnel, none of which can start a
  paused machine. A wake that never arrived was not sent again, and opening the app while offline only read.
- Now:
  - the wake goes to the public edge, then the workspace's origin, then the other HTTPS routes, never a LAN address
    or the relay;
  - a wake that did not arrive is sent again;
  - opening the app, coming back to it, switching workspace or sending a message all wake a sleeping Cloud.
- When this phone is signed in to the dusk account that owns the Cloud, it also asks the account service to wake it.
  That reaches a machine the provider paused, which a visit to its address does not wake.
- Not verified against a real suspended InstaBox: that needs a paid machine and your account. Simulated end to end
  with a fake edge and a fake account service (`CloudPowerTest`, `WorkspaceWakeTest`, `AccountTest`).

### Account

- Sign in to your dusk account from Settings: Google in the browser (PKCE, with a state sealed on the phone), an
  8-digit email code, or a code from dusk bot on your computer.
- Your photo replaces the generic icon on the home screen, in all three styles.
- The session is kept in the vault and checked at launch. Only the service saying it ended signs you out.
- Sign out keeps your paired workspaces and their chats.

### Home

- One shared header row for all three styles. The account button, workspace chip and New bot keep 10 dp between
  them. The chip slides in only when there is something to choose or say. New bot drops its word before it would
  touch the chip.
- Workspaces can carry a name on this phone only (Settings, Workspaces, the pencil). The workspace itself is not
  renamed.
- Reordering:
  - Hold a pinned bot or room, or a chat, then choose Reorder. Each row lifts with a long press anywhere on it or at
    once by its handle; the others spring aside, and haptics mark each step.
  - Talkback users get Move up and Move down.
  - The order is kept per workspace on this phone. Bot order is also saved to the workspace, as before.
- Rooms can be pinned and unpinned from their own hold menu or the selection bar. A pinned room shows with the
  pinned bots and nowhere else.
- Hold a room for its menu: pin, mark read, reorder, select.

### More

- The launcher icon is the official dusk bot icon, eyes included, with the themed (monochrome) layer.
- Share a whole conversation from the chat menu.
- Long-press the app icon for the pinned bots of the workspace in front.
- The browser's address bar gives its address to accessibility services.
- The browser's address and title follow a link or a search started in the page. They stayed on the page before,
  because the workspace's tab list lags behind its address event ([BROWSER.md](BROWSER.md)).

## 0.3.0

### Installing over 0.2.0

- Installs over 0.2.0 in place, with the same signing key and a higher version code. Pairings, settings and drafts
  carry over. CI installs the actual 0.2.0 APK, pairs it, installs this build over it and checks the pairing still
  opens the workspace (`UpgradeTest`).
- Nothing stored is migrated. The new files (kept conversations and the outbox) start empty and fill as the app runs.

### The bot's browser

- It shows the page. 0.2.0 showed a white band and claimed "You're in control" while nobody held the browser. The root
  cause is in [BROWSER.md](BROWSER.md).
- The page takes the phone's shape at a desktop width, and follows rotation, full screen, landscape and the keyboard.
- A frosted bar shows the title and host. Tap it to type an address or a search.
- Gestures:
  - long press to drag;
  - swipe to scroll with momentum;
  - two fingers to zoom and pan.
- A key row has Esc, Tab, arrows, Delete and Return. Delete and Return stay in view; the other keys scroll.
- Typing sends each change once, so a word no longer arrives twice.
- "You're in control" appears only when this phone holds the browser. **Hand back** stays handed back.
- The workspace now shows titles a page sets after it loads, in every live view (a server change, backward
  compatible).
- Known issues: Return from the key row did not search on some CI emulator runs, and a tab can keep a blank or stale
  title. Both are in [BROWSER.md](BROWSER.md).

### Sleeping Clouds

- A Cloud that has gone to sleep wakes when you send a message, when you tap **Wake now**, or when you open the app.
  Opening the app wakes it only with **Wake when you open dusk bot** on, which you can set per workspace in Settings →
  Workspaces.
- The banner says what is happening: Waking workspace…, Starting services…, Reconnecting…, Synchronizing…. A workspace
  is shown as connected only once its event stream is live.
- Nothing polls a sleeping Cloud or keeps it awake. If it falls asleep while the app is open, it stays asleep until you
  need it.
- Your last conversations are kept on the phone, sealed with a key in the Android Keystore. They show while the Cloud
  wakes.
- Messages you send while it sleeps, or while you are offline, wait in a sealed queue and go once, in order, even if
  the app restarts or an answer is lost on the way.
- Details are in [WAKE.md](WAKE.md).

### Rooms and the home list

- A pinned bot is no longer listed twice.
- Other bots follow the fleet's saved order, and rooms come after them.
- **Reorder pinned:** drag pinned bots into place. The order is saved for the desktop and other phones too.
- **Select:** hold a chat to pick several, then pin, mark as read, or make a room from them.
- **New room:** pick its bots and choose who answers. The choices are dusk picks, everyone, only who you @mention, or
  one lead.
- In a room, `@` suggests its members, and the people you mention are sent with the message.
- A room's avatar tiles its members' pixel faces.
- Tap a room's header to see its members and who answers.
- Details are in [ROOMS.md](ROOMS.md).

### Menus and dialogs

- Every menu is the frosted glass menu, and every confirmation is the frosted glass dialog, with blur behind it on
  Android 12 and later. No Material 2 dropdown or alert dialog is left.

### Limitations

- Waking has been tested against a fake edge that behaves like dusk's, not against a real paid Cloud.
- Changing a room's mode needs a phone paired with admin rights. The CI phone is not, so only the read-only sheet has
  run there.
- The desktop of a bot with its own VM is still not ported. Its browser is.

## 0.2.0

### Installing over the last build

- Every CI build is signed with the same key (`apps/android-native/app/debug.keystore`) and numbered by the CI run, so
  each APK installs over the one before it and keeps chats, pairings and settings.
- Builds made before that key was committed were each signed with a throwaway key on the CI machine. That key is gone,
  so Android will not update one of those installs in place: it has to be uninstalled once. Every build since then
  updates in place.
- Appearance settings carry over. The old single style fills the new theme, home and conversation choices until you
  change them, and nothing stored is rewritten.

### Appearance

- Three separate choices, each with a live preview: the app theme (AMOLED Pixel, the default, Tonal Expressive, Quiet
  Ink or System), the home screen style and the conversation style. Changing one leaves the others alone.
- The selected card springs and shows a check. Motion stops when reduced motion is on.
- In AMOLED Pixel with a monochrome skin, your bubbles are a dark grey instead of a near-white block.

### Messages

- Holding a message lifts it over a blurred, dimmed screen, with a reaction bar and a frosted action card:
  - Reply, Copy, Select text, Share, Read aloud, Regenerate, Edit, Delete from here down, Pin or Unpin, and Report.
  - Links, code, images and files in the message add their own actions.
- Reactions show as chips under the bubble, and a tap toggles one.
- Swipe a message to the right to reply. The arrow arms with a tap of haptics.
- A pinned message sits under the header. Tap it to jump to the message, or unpin it.
- All of this works in the three conversation styles.

### The bot's computer

- A monitor button in the chat header opens the bot's browser, live. It also has a green dot while the bot works.
- You can:
  - take control, hand it back, tap, scroll, zoom and type;
  - paste, use the address bar, go back, forward or reload;
  - switch tabs, answer page dialogs, restart the browser and stop the bot.
- It reconnects by itself and says why when it can't.
- Bots with their own desktop (a VM or cloud computer) open a sheet that explains the phone shows their browser, not
  the desktop.

### Agent settings

- The profile has an Agent section with:
  - the model and thinking level, from the engines the workspace has;
  - instructions, within the workspace's size limit;
  - memory notes to read, edit and delete;
  - skills to read and switch on or off;
  - routines.
- A refusal from the workspace, such as a setting only its owner may change, shows as a message instead of failing
  silently.

### Limitations

See [PARITY.md](PARITY.md) for the full list. The ones that touch this release:

- The desktop view of a bot with its own computer is not ported. Its browser is.
- The live browser has been tested against the protocol's events and on the emulator up to the workspace's "Install the
  browser first" answer. The CI fixture has no browser installed, so live frames, taking control and typing have not
  yet run against a real browser.
- Tool steps have no hold menu; tapping one still opens its detail.
- Approval modes "edits" and "custom" depend on the engine. They appear only when a bot already uses one.
- Creating skills, connectors and the vault are not built.
