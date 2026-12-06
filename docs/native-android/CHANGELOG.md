# dusk native for Android: changes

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
