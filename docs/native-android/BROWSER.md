# The bot's browser on the phone: why it was blank, and what changed

## What people saw

In 0.2.0, opening a bot's computer from the chat showed a white band in the middle of a black screen. The header said
"You're in control", but nothing the person did changed anything.

## Root causes

Four separate faults combined into that picture:

1. **No page was ever opened.** A bot's browser that has not been used yet has one tab on `about:blank`. The desktop app
   opens a start page when someone starts driving. The phone did not, so every frame it received was an empty white
   page.
2. **A fixed desktop letterbox.** The phone asked for a 1280×800 viewport whatever its own shape. On a portrait phone
   that is a short, wide white strip with black above and below: the "band".
3. **Control was misread.** The live stream's control frame says `owned` and `controlling` for the viewer the stream
   belongs to. In "together" mode both are true while **nobody** holds the browser (`held` is false). The phone ignored
   `held`, so it showed "You're in control" without a hold, and the workspace dropped its input.
4. **No address or title.** With no URL or title shown, there was no way to tell that the page was `about:blank`.

## Fixes

| Fault | Fix | Where |
|---|---|---|
| 1 | Once this phone holds control and the browser has only blank tabs, it opens the start page, once per session | `BrowserSession.openStartPage`, `Browser.blankPage` |
| 2 | The viewport takes the phone's shape at a desktop width: width = max(panel, 1280), height = panel height × width ÷ panel width, capped at 2× the width. It follows rotation, full screen and the keyboard (250 ms debounce), and is never changed while someone else drives | `BrowserSession.fit`, `resize` |
| 3 | `You` only when `held && owned && controlling`. `Agent` when the bot holds it for this viewer, `AnotherViewer` when someone else does, `Unclaimed` otherwise. **Hand back** stays handed back (`wantsControl`) | `Browser.kt` control parse |
| 4 | A frosted top bar shows the page title and "You're in control · host". Tapping it edits the address in place: a typed host opens it, anything else searches | `Computer.kt` TopBar, `Browser.addressTarget` |

The view also gained:

- a long press that holds the mouse button and drags;
- swipes that scroll the page with momentum;
- two-finger zoom and pan, with a reset pill;
- a key row (Esc, Tab, arrows, Delete, Return);
- full screen and landscape;
- frosted menus and page dialogs;
- recovery after rotation, backgrounding and dropped streams.

Rotation no longer recreates the activity (`configChanges`).

## Typing on the page

Found on the CI emulator once the page showed:

- **Text arrived twice.** The hidden field the phone types into reset itself after every change. A keyboard that is
  composing a word, or a second delivery of the same change, then sent the same text again: Google's box read
  "pixel artpixel art". The field now keeps what the keyboard composes and sends only the difference
  (`typedEdit`), so a repeated delivery sends nothing.
- **Inputs could be queued out of order.** Each input was queued from its own coroutine. They are now queued at once,
  in the order they happen.
- **Titles a script sets later were not shown.** Chrome's `targetInfoChanged` follows the address, not the title, so a
  page that changed its title after a same-document navigation kept its old title in every live view, the desktop's
  too. The workspace now reads titles back shortly after each navigation and load while someone watches
  (`server/browser/service.ts`), and a page reports a changed title (`CdpPage.onTitle`).

Open: on the CI emulator, Return from the phone's key row has not opened Google's results. The text arrives once and
the phone shows no refusal, yet the address stays on Google's home page. The same keys sent through the workspace
(`InteropTest.typingReachesThePage`) do open the results, with their new title. The cause is not found yet.

## Verification

| What | How | Category |
|---|---|---|
| Control parsing, blank-page detection, typed addresses, viewport maths | `BrowserTest` | unit |
| Live stream against a real Chrome: frames arrive, resize to the phone's shape, release | `InteropTest.liveBrowser` (the fixture runs the bots' browser on Chrome for Testing) | end-to-end (CI and locally) |
| Typed text and Return open Google's results, whose title reaches the stream; a click follows example.com's link | `InteropTest.typingReachesThePage`, `aClickFollowsALink` against the fixture's Chrome | end-to-end (CI) |
| Start page and typing on the phone (the text arrives once); the address bar opens example.com | `JourneyTest.browser` on the CI emulator | end-to-end (CI emulator) |
| Return from the phone's key row | `JourneyTest.browser`: fails, see above | failing |
| Tapping a link, swipe scroll, pinch zoom, menu Back, hand back and take control, full screen, landscape, background and resume | `JourneyTest.browser`, screenshots 28–34: not reached while Return fails | not yet run |
| Bots with their own VM desktop | That viewer streams over a channel that is not ported. Those bots get a sheet that says so and offers their browser | not implemented |
