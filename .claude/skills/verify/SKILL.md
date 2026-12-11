---
name: verify
description: Build, launch, and drive the BC wiki app headlessly to verify client changes end-to-end
---

# Verifying BC client changes end-to-end

## Build + launch

```bash
bb build-dev-client                       # shadow-cljs compile app -> resources/out
bb run-dev-server --port 4599 --directory "$SCRATCH/bedrock-copy"   # background
```

- Port 4545 is usually occupied by James's own dev server — always pick another port.
- Always run against a COPY of `bedrock/` (cp -r to scratch) — saves/reorders mutate the page files on disk.
- Server is up when `curl localhost:<port>/api/init` returns JSON.

## Drive headless Chrome via CDP

`/usr/bin/google-chrome --headless=new --remote-debugging-port=9333 --user-data-dir=$SCRATCH/profile --no-first-run about:blank`

Node >= 22 has global WebSocket; connect to the page target from `http://127.0.0.1:9333/json`. A reusable driver (`cdp.mjs` with send/eval/networkLog helpers) worked well; recreate it if not in scratch.

Gotchas that cost time:
- **React controlled inputs**: set value via the native `HTMLInputElement` value setter + dispatch `input` (bubbles) — plain `.value =` does not reach reagent's `:on-change`.
- **Icon buttons**: select with `[...document.querySelectorAll('button span')].find(s => s.textContent === 'edit')` — a bare `span` query matches the *wrapper* `span.button-container` (same textContent) whose `.click()` does nothing.
- **Editor is lazy-loaded** (`suspended-editor-component`): after clicking `edit`, poll for `.ace_editor` for several seconds. Drive Ace via `document.querySelector('.ace_editor').env.editor` (`setValue`, `focus`).
- **Ctrl+S / Ctrl+Shift+S**: use CDP `Input.dispatchKeyEvent` (`modifiers: 2` / `10`, `windowsVirtualKeyCode: 83`) — synthetic KeyboardEvent lacks `keyCode`.
- **To observe request cancellation** (switchMap processes): `Network.emulateNetworkConditions` with ~500ms latency so rapid UI actions overlap in flight; correlate `Network.requestWillBeSent` with `loadingFailed(canceled: true)` / `loadingFinished`.

More gotchas, from the presentation mode work:
- **Chrome under the nix shell**: start it with `env -u LD_LIBRARY_PATH /usr/bin/google-chrome ...`, or it fails on a GLIBC version error.
- **Git revisions**: the server offers them only when the wiki directory is in a git repository. Run `git init` and commit in the bedrock copy to test them.
- **History checks need a fresh profile**: a headless Chrome session keeps at most 50 history entries, and Back then gives wrong results. Delete the `--user-data-dir` and restart Chrome before a run that counts on the history.
- **`window.open` puts the first tab in the background**: `requestAnimationFrame` stops there, so Reagent no longer renders and the DOM goes stale while the app-db is correct. Run the checks that open a tab last.
- **Same-path navigation is not a load**: `Page.navigate` to a URL that differs only in its fragment is a fragment change in the same document. Go to `about:blank` first for a real load.
- **Real clicks for link handlers**: use `Input.dispatchMouseEvent` (pressed + released) on links in a slide; the handler reads `button` and the modifier keys.
- **Keys**: `Input.dispatchKeyEvent` with `autoRepeat: true` sends a repeat event. The deck ignores repeat for a slide change.
- **The app-db from the page** (dev build): `cljs.core.deref(wiki.bc.client.db)`.
- **CSS changes need the cache off**: a profile that has loaded the app keeps the old `main.css`. Send `Network.setCacheDisabled` (after `Network.enable`), or use a fresh profile.
- **A page file added behind a running server is not served**: the index is built at start. Add test pages to the bedrock copy first, then start the server.
- **Keyboard checks**: `Input.dispatchKeyEvent` with `type: 'keyDown'` and `text: '\r'` (Enter) or `' '` (Space) activates a focused button; `rawKeyDown` alone does not.

## Flows worth driving

- Load `/` — proves `client.cljs` process wiring didn't break startup (title "Bardigan Cay", HelloWorld renders).
- Autocomplete: type >= 3 chars into `.nav-input-text`, wait past the 300ms debounce; suggestions render in `.autocomplete-dropdown`.
- Search: click the `search` icon button; results prepend to the transcript view.
- Reorder: on `/pages/CardTypes`, click `expand_more`/`expand_less` divs in `.actions-container`.
- Save: `edit` button -> Ace -> Ctrl+S (silent) or Ctrl+Shift+S (reload); verify the page file in the bedrock copy.
- Presentation mode: the page menu (`.page-menu > button`, then the "Present" item) or a deck url (`/pages/CardTypes?view=deck#3`). Read `.deck-slide-number` and `.deck-trail`, `location`, `history.length`, and `history.state`. See `docs/presentation-mode-design.md` for the rules.

## Teardown

Kill Chrome (`pkill -f remote-debugging-port=9333`) and the server task; scratch bedrock copy is disposable.
