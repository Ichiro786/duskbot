# dusk native for Android: emulator screenshots next to the concepts

The screenshots in `screenshots/` come from `JourneyTest` and `ComposerKeyboardTest` on the CI emulator (API 35,
Pixel 7, software rendering), paired to the throwaway fixture workspace. They show real data from that workspace:
its bots, and replies from the fixture's fake engine.

| Concept | Emulator | What matches | What differs |
|---|---|---|---|
| ![](concepts/d3-home-amoled.png) | ![](screenshots/01-home-amoled.png) | True black, "Your bots" heading, pinned carousel with tinted tiles and pixel sprites, chat rows, glass search bar | No profile button; "New bot" is a pill under the carousel; no "8 bots · 3 rooms" count or folder row; the fixture has fewer bots |
| ![](concepts/d6-chat-amoled.png) | ![](screenshots/02-chat-amoled.png) | Glass header with avatar, name and conversation, tonal bot bubbles on black, user bubbles in the accent, session label, tool steps folded into a chip, copy/read aloud/share/more under the newest reply | Header actions are conversations and new conversation |
| ![](concepts/f07-attach-picker.png) | ![](screenshots/03-chat-picker-amoled.png) | Photos, Camera and Files open in the window above the field, with the keyboard still up and the text and cursor kept | The concept's extra tools row (work until done, approvals) is not built |
| ![](concepts/d1-home-tonal.png) | ![](screenshots/07-home-tonal.png) | "Chats" title, settings and + buttons around a workspace chip with its connection dot, cookie-shaped pinned bots with unread and working marks, segmented rows for bots and rooms by recency, Needs you chips, typing previews, unread counts, section folders that open and close, search pill | The concept's account button is the settings button; the fixture has no sections, rooms or waiting bots, so those don't appear in the shot |
| ![](concepts/d4-chat-tonal.png) | ![](screenshots/08-chat-tonal.png) | Flat app bar with avatar, name, conversation switcher and overflow menu; unbubbled bot replies; user bubbles in the primary colour; session label; tool steps chip; actions under the newest reply | No computer-view button (computer view is not built); no regenerate or report actions |
| Tonal in AMOLED Black | ![](screenshots/13-home-tonal-black.png) ![](screenshots/14-chat-tonal-black.png) | The same layout on true black: every style works in every colour mode | |
| AMOLED Pixel in Light | ![](screenshots/15-home-amoled-light.png) ![](screenshots/16-chat-amoled-light.png) | The carousel layout on a light ground | |
| ![](concepts/d2-home-ink.png) | ![](screenshots/09-home-ink.png) | Dense hairline list | Shot in Black mode rather than the concept's light paper; Light mode gives the paper |
| ![](concepts/d5-chat-ink.png) | ![](screenshots/10-chat-ink.png) | Flat bot text without bubbles, quiet user bubbles | Black mode as above |
| ![](concepts/f12-settings-theme.png) | ![](screenshots/06-appearance.png) | Preset cards, System/Light/Dark/Black, Material You, skins, text size, haptics, reduced motion | Layout is a single scrolling page |
| ![](concepts/f11-bot-profile.png) | ![](screenshots/11-profile.png) | Large avatar, name, Message/Pin/Routines, profile fields, colour and look pickers | No soul, skills or memory sections |
| ![](concepts/f09-pair-manual.png) | ![](screenshots/00-pair.png) | Pairing landing: scan, type a code, paste a link | |

The others are `04-chat-sent-amoled` (a message sent from the app and answered), `05-settings`,
`10-composer-keyboard-picker` (the keyboard test on its own) and `12-search`.
