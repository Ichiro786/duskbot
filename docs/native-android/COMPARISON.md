# dusk native for Android: emulator screenshots next to the concepts

The screenshots in `screenshots/` come from `JourneyTest` and `ComposerKeyboardTest` on the CI emulator (API 35,
Pixel 7, software rendering), paired to the throwaway fixture workspace. They show real data from that workspace:
its bots, and replies from the fixture's fake engine.

| Concept | Emulator | What matches | What differs |
|---|---|---|---|
| ![](concepts/d3-home-amoled.png) | ![](screenshots/01-home-amoled.png) | True black, "Your bots" heading, pinned carousel with tinted tiles and pixel sprites, chat rows, glass search bar | No profile button; "New bot" is a pill under the carousel; no "8 bots · 3 rooms" count or folder row; the fixture has fewer bots |
| ![](concepts/d6-chat-amoled.png) | ![](screenshots/02-chat-amoled.png) | Glass header with avatar, name and conversation, tonal bot bubbles on black, user bubbles in the accent, tool lines | Header actions are conversations and new conversation; no day separators |
| ![](concepts/f07-attach-picker.png) | ![](screenshots/03-chat-picker-amoled.png) | Photos, Camera and Files open in the window above the field, with the keyboard still up and the text and cursor kept | The concept's extra tools row (work until done, approvals) is not built |
| ![](concepts/d1-home-tonal.png) | ![](screenshots/07-home-tonal.png) | Pinned cards grid and a contained list | Shot in Black mode, so the ground stays black; Dark mode gives the tonal ground |
| ![](concepts/d2-home-ink.png) | ![](screenshots/09-home-ink.png) | Dense hairline list | Shot in Black mode rather than the concept's light paper |
| ![](concepts/d5-chat-ink.png) | ![](screenshots/10-chat-ink.png) | Flat bot text without bubbles, quiet user bubbles | Black mode as above |
| ![](concepts/f12-settings-theme.png) | ![](screenshots/06-appearance.png) | Preset cards, System/Light/Dark/Black, Material You, skins, text size, haptics, reduced motion | Layout is a single scrolling page |
| ![](concepts/f11-bot-profile.png) | ![](screenshots/11-profile.png) | Large avatar, name, Message/Pin/Routines, profile fields, colour and look pickers | No soul, skills or memory sections |
| ![](concepts/f09-pair-manual.png) | ![](screenshots/00-pair.png) | Pairing landing: scan, type a code, paste a link | |

The others are `04-chat-sent-amoled` (a message sent from the app and answered), `05-settings`, `08-chat-tonal`,
`10-composer-keyboard-picker` (the keyboard test on its own) and `12-search`.
