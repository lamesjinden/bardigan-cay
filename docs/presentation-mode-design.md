# Presentation Mode — Design

Status: built on the branch `presentation-mode` (2026-12-05 to 2026-12-08).
Phases 1, 2, and 3 are complete. Phase 4 is an outline only.

"Current behavior" and "Architecture" describe the app as it is. "Decisions"
records why it is so. Editor and navigation behavior follow the
[discard and page-load contract](#discard-and-page-load-contract).

## Goal

Presentation mode is a view of a page. It shows the cards of the page as a
sequence of slides, one card at a time.

The view copies the look of a slideshow framework such as reveal.js, but it
takes no dependency on one. It stays true to BardiganCay: a slide is a
card, rendered as the card renders in the page view.

A presenter can follow a wiki link in a slide. The presentation stays
active on the linked page, and the presenter can return to the slide that
held the link. Research found no note tool that does this.

## Current behavior

### Entry

A presentation starts in one of three ways.

| Entry | Start |
|---|---|
| "Present" in the page menu | Slide 1 |
| "Present from this card" in the card gutter | The slide of that card |
| A deck URL, such as `/pages/CardTypes?view=deck#3` | The slide that the URL names |

- Presentation mode is available on a live page with one slide or more.
  It is not available on a snapshot page (`?rev=`) or in a mode other than
  the page view.
- If a card editor has unsaved text at entry, the confirmation dialog of
  navigation shows. The presentation starts only after the user confirms.
- No hotkey starts presentation mode.

### Slides

1. The slides are the user cards of the page, in page order.
2. Transcluded cards are slides, in their position in the page.
3. System cards, such as the backlinks, are not slides.
4. Blank cards are not slides. The card list hides the same cards.
5. A card that is collapsed in the page view shows in full as a slide.

### Layout

The UX is minimal. The viewport shows a dark backdrop, one card, and two
small texts in the lower corners.

```
┌──────────────────────────────────────────────────────────┐
│░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░│
│░░░░░░░░┌────────────────────────────────────────┐░░░░░░░░│
│░░░░░░░░│  card content, rendered as in          │░░░░░░░░│
│░░░░░░░░│  the page view                         │░░░░░░░░│
│░░░░░░░░│                                        │░░░░░░░░│
│░░░░░░░░└────────────────────────────────────────┘░░░░░░░░│
│░3 / 12░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░░CardTypes░░│
└──────────────────────────────────────────────────────────┘
```

- **Backdrop.** A dark background covers the viewport. It is darker than
  the card surface in each theme.
- **Chrome.** The nav bar, the page header, and the page controls are
  hidden. The view has no bars, no progress line, and no buttons.
- **Slide.** The slide is the card surface with the rendered card. It has
  no card shell, no gutter, and no collapse control. Text alignment and
  all content styles are the same as in the page view.
- **Size.** The slide is larger than a card in the page view, and it grows
  with the viewport width. It takes 75% of the width of a window wider
  than 1200 pixels. The view has no fixed canvas.
- **Minimum height.** A slide is at least as tall as a 16:9 frame for its
  width, or as tall as the stage if that is smaller. A card with little
  content thus shows in a frame of one constant size, and it never causes
  a scroll. Its content sits at the top of the frame.
- **Tall cards.** A card taller than the stage starts at the top, and the
  stage scrolls. Each new slide starts at the top.
- **Wide content.** A wide table or a long code line scrolls inside the
  card, as in the page view.
- **Slide number.** The lower left corner shows `3 / 12`. The number
  before the slash is bold on the last slide of a deck.
- **Trail.** The lower right corner shows the name of the page. In a
  nested deck, the pages of the levels below follow, the nearest first:
  `WorkspaceExample ‹ CardTypes`. A long trail shows the three nearest
  pages and then a `…`.
- **Themes.** The slide uses the theme colors of the page view.
- **Transitions.** None. The slide changes at once.

### Keys

| Key | Action |
|---|---|
| `→` | Next slide |
| `←` | Previous slide |
| `Space`, `PageDown` | Scroll down one screen. At the bottom of the card, go to the next slide. |
| `Shift+Space`, `PageUp` | Scroll up one screen. At the top of the card, go to the previous slide. |
| `↓`, `↑` | Scroll the card by a small step |
| `Home`, `End` | First slide, last slide |
| `F` | Toggle fullscreen |
| `Backspace` | Return to the slide that held the link to this deck. Nothing at the first level. |
| `Esc` | Leave presentation mode |

1. The sequence does not wrap. Next on the last slide does nothing, also
   in a nested deck.
2. A held key repeats a scroll, but it does not repeat a slide change. A
   held `Space` scrolls to the bottom of a tall card and stops there.
3. The mouse wheel only scrolls.
4. The deck ignores a key when `Ctrl`, `Alt`, or `Meta` is held, and when
   the focus is in an editable target, such as the editor of a workspace
   card.
5. The hotkeys of the nav bar (`Ctrl+\``, `/`) do nothing in presentation
   mode.
6. In fullscreen, the browser takes the first `Esc` to leave fullscreen.
   The second `Esc` leaves presentation mode.
7. A presenter remote sends `PageDown` and `PageUp`, so it reads through a
   tall card and then moves to the next slide.

### Links in a slide

Only a wiki link is an action of the deck.

| Link | Action |
|---|---|
| A wiki link to another page (`[[Page]]`, `[[Page#card]]`) | A new level: the deck of that page, at the card that the link names, or at slide 1 |
| A wiki link to a card of the page that shows (`[[#card]]`, or the page by name) | The same level: go to that slide |
| A node of a network diagram | As a wiki link to that page |
| Each other link | A new browser tab. The presentation stays. The link shows a `↗` mark. |
| `Ctrl`+click or a middle click on each link | The browser opens the link itself |

- The full page is the deck of a new level. The presenter can go to the
  slides before and after the slide where the link lands.
- A link to a page with no slides ends the presentation at that page, in
  the page view.
- A link back to a page of an earlier level starts a new level. Loops are
  normal on the web.

### Levels

A presentation is a chain of decks. Each followed link to another page
adds one level.

```
level 1: CardTypes         slides 1 -> 2 -> 3
                                           | link in slide 3
level 2: WorkspaceExample                  +-> slides 1 -> 2
```

- A level is one deck: the slides of one page.
- The origin of a level is the slide that held the link.
- `Backspace` returns to the origin of the current level.
- A URL holds only the page and the slide. A shared URL opens as a first
  level deck.

### Exit

- `Esc` shows the page view of the current page, with the card of the
  current slide in view. This holds at each level: `Esc` in a nested deck
  shows the nested page.
- The URL of the page view has no fragment after `Esc`.
- Presentation mode also ends when the user goes Back past the first deck
  entry, and when a link leads to a page with no slides.

### URLs and card addresses

```
/pages/CardTypes                              page view
/pages/CardTypes#3                            page view, at card 3
/pages/CardTypes?view=deck#3                  deck, at slide 3
/pages/CardTypes?view=deck#bardigan-cay-todo  deck, at the card with that id
```

- **The fragment is a card address, and nothing else.** It has the same
  form and the same meaning in each view.
- **The view is a query parameter.** `view=deck` selects the deck. No
  parameter, or an unknown value, selects the page view.

| Fragment | Meaning |
|---|---|
| Only digits (`#3`) | A position: the third card of the page. 1 is the first card. |
| Other text (`#bardigan-cay-todo`) | An identity: the card with that `:card/id`. |

- A position counts the slides: the user cards, with blank cards removed.
- A position is not an identity. A reorder of the cards changes what it
  opens. An author who needs a link that lasts declares a `:card/id`.
- A `:card/id` of only digits is not addressable by id.
- Of two cards with the same `:card/id`, the address opens the first.
- A position past the end opens the last card.
- The hash of a card never shows in a URL.
- The deck writes only positions, so a walk through the deck shows `#1`,
  `#2`, `#3`. A fragment that already names the current slide stays as it
  is, so a link by id keeps its form until the slide changes.
- A deck URL with no fragment means slide 1, and the deck then writes
  `#1`.

### Fragments in the page view

The app renders the cards from script, so the browser cannot go to a
fragment itself. The app does it, and follows what a browser does for a
static page.

1. A load with a fragment goes to that card.
2. A fragment change in the same page does not load the page again. It
   goes to the card and makes a history entry.
3. A fragment with no match does nothing. The page stays at the top.
4. The page view never writes the fragment while the user scrolls.
5. Back or Forward to an entry of the same page restores the scroll
   position that the page had when the app left the entry. The page view
   goes to the fragment card only for a new location.
6. The same rules hold in a snapshot. A fragment change in a snapshot
   does not load the revision again.

### Wiki links to a card

| Form | Meaning |
|---|---|
| `[[Page]]` | A page |
| `[[Page#card-id]]`, `[[Page#3]]` | A card on another page |
| `[[#card-id]]`, `[[#3]]` | A card on the page that shows the link |
| `[[Page#card-id\|text]]`, `[[#3\|text]]` | The same, with link text |

- The default link text is the text in the brackets. `[[#todo]]` shows as
  `#todo`.
- A link to a card on the same page has a dotted underline, in both views.
  It moves in the page, and a wiki link to a page leaves the page.
- `[[#card]]` is relative to the page that shows it. In a transcluded
  card, it points at the host page. A card that others transclude must use
  `[[Page#card]]`.
- A link to a card that does not exist is not a broken link. The page
  opens at the top.
- The link index and the TiddlyWiki export use only the page part of a
  link. In the export, a link with a card keeps its text and names the
  page, and a same-page link becomes its text.

### History

One rule covers each action in presentation mode.

- **Each action in the deck is a step forward in the history.** A slide
  change, a link to another page, `Backspace`, and `Esc` each add one
  entry.
- **Only the Back button of the browser goes back**, and it returns to the
  place that the user left. Forward returns to the place that the user
  came back from.

| Action | History | URL after the action |
|---|---|---|
| "Present", "Present from this card" | Push | The deck URL of the page, at the start slide |
| Next, Previous, Home, End | Push | The deck URL, at the new slide |
| A wiki link to another page | Push | The deck URL of that page |
| `Backspace` | Push | The deck URL of the origin slide |
| `Esc` | Push | The page view URL, with no fragment |
| Reload in the deck | None | The same slide, with the same trail |
| A fragment edit in the address bar | Push, by the browser | The new card |

- Back from the first deck entry returns to the page view at the scroll
  position that it had when the presentation started.
- Back or Forward into the deck with unsaved card text shows the
  confirmation dialog. If the user cancels, the page view stays as it is,
  and that entry becomes a page view entry of the page that shows. This
  also holds when the entry names a different page.
- The latest navigation wins. Back to another page, then Forward before
  that page arrives, cancels the page request. Entering Transcript, Jobs,
  or a presentation also cancels a pending page load once entry is
  approved. Declining the view change leaves the load running.
- The transcript and the jobs view end presentation mode, also for a jump
  in the history from a deck to one of them.
- Browsers limit the rate of history calls. If a call fails, the slide
  still changes, and the next entry is correct.

### Page menu

- The tool bar of a live page has two buttons: Edit, which is the main
  action of the page, and a "more" button with three vertical dots.
- The "more" button opens the page menu. Its items are "Revisions" and
  "Present".
- "Revisions" opens the revision list, and a second selection closes it.
  It shows only when the wiki has git revisions.
- "Present" is disabled when the page has no slides.
- The menu closes after an action, on a click outside it, and on a second
  click on its button. It does not close on `Esc`.
- The keyboard reaches each item with `Tab` and selects it with `Enter` or
  `Space`. Each item is a button, and "Present" has the disabled state
  when it is not available. The focus returns to the "more" button when
  an item closes the menu. The app menu works the same way.
- A snapshot page keeps its three buttons: Revisions, Page source, and
  Back to the current page.
- `Esc` does not close the revision list.

### Card gutter

The open gutter of a card is one row.

```
[ Send to another page          > ]  [ to top | to bottom ]  [ present ]  [ info ]
```

- The input sends the card to another page.
- "Move to the top" and "move to the bottom" are one button group.
- The present button starts presentation mode at the slide of the card. A
  transcluded card presents the page that shows it, not its source page.
- The info button shows the card details as its tooltip: id, source,
  render, the source page of a transcluded card, and the hash. A click
  copies the hash of the card.
- A card with no actions (a system card, or a card on a snapshot page) has
  only the info button.

## Architecture

### Names

The code uses the token `deck` for presentation mode: the namespaces, the
state key, and the CSS classes. The user-visible name is "Present" in the
menus and "presentation mode" in the documents.

### Namespaces

| Namespace | Content |
|---|---|
| `wiki.bc.deck` | The deck state: the slide sequence, the index, the trail. It has no history code. |
| `wiki.bc.address` | Pure functions for card addresses: parse a fragment, find the card, write the fragment. |
| `wiki.bc.location` | Keeps the app in step with the view and the fragment of the URL. It owns the `popstate` listener and each deck action that makes a history entry. |
| `wiki.bc.navigation` | Page loads and the history primitives, as before, with URL helpers for the view and the fragment. |
| `wiki.bc.views.deck` | The stage, the slide, the two status texts, the key listener, and the click handler for links. |
| `wiki.bc.views.page-menu` | The menu of page actions. |
| `wiki.bc.common` | The pattern and the parser for wiki links, shared by the client and the server. |

All client namespaces are in the `:main` module.

`location` requires `navigation` and `deck`. `navigation` does not know
the deck, because `revision` requires `navigation`, and `deck` requires
`revision`.

### State

The top-level `db` has one key for presentation mode, `:deck`. It is `nil`
when presentation mode is off.

```clojure
{:index 2                               ; zero-based position in the slides
 :trail [{:page "CardTypes"             ; the origin slide of each level,
          :fragment "3"}]}              ; the first level first
```

`:deck` is not a value of `:mode`, because a page load sets `:mode` to
`:viewing`. A page load also sets `:deck` to `nil`. The app then applies
the URL, which starts the deck again if the URL selects it.

### History state

The URL is the source of truth. `history.state` adds only two things.

- A page entry stores `scroll-y` when a presentation starts. Returning
  to that entry consumes the saved value. If the same page is still
  loaded, the app restores the offset after the card list renders.
  Later returns use the position the browser saved on departure.
- `deck-trail`, on a deck entry: the trail of that deck. It survives a
  reload.

The browser makes an entry without state for a fragment change. The app
then adds the state. In the page view, this tells a new location from a
return to a seen entry. In the deck, the new entry gets the trail of the
deck that shows.

When a page link loads successfully, the app records the destination
before scrolling to the top. This lets the browser save the outgoing
entry at the position the reader actually left.

### Applying a location

- The `popstate` listener reads the location. If the page or the revision
  differs from the loaded page, the app fetches the page and then applies
  the view and the card. If they are the same, the app fetches nothing.
  This holds for the live page and for a snapshot.
- Each history traversal supersedes the previous navigation. If the user
  traverses again while the discard dialog is open, the view
  process reports `:canceled` to the older request and withdraws its
  dialog. The latest destination asks for its own confirmation if edits
  are still pending. Declining that request reports `:declined` and
  rewrites the current entry to name the page that stays.
- The view process takes the response of the page request it owns. It
  handles queued browser events before installing that response. A newer
  traversal cancels the older request even if transport has finished.
- Each navigation has a channel for deferred effects. After-render and
  animation-frame callbacks submit their scroll there when ready. The
  process retires the channel on supersession and drops any scroll
  already selected for the old navigation.
- The position of a slide is its identity, not the hash of its card: two
  cards with the same content are two slides. The key of a slide in the
  deck holds the position, and each item of the card list has a
  `data-card-position` attribute, which the page view uses to find the
  card of a slide.
- A page load takes a hook that runs at once after the page is in the app
  db, before the app renders. A link, the pop, and Back across pages use
  it to start the deck in the same step as the load. The deck view thus
  stays mounted, and fullscreen stays on.
- A link and the pop use one function, `<show-level!`: load a page and show
  its deck at a slide, with a trail. A link adds the current slide to the
  trail, and the pop takes the last slide off it.

### Slide rendering

```clojure
[:div.deck {:style {"--deck-zoom" zoom}}
 [:div.deck-stage
  [:div.deck-frame
   [:div.card.deck-slide {:key card-key}
    [error-boundary
     [card->component db card]]]]]
 [:div.deck-slide-number ...]
 [:div.deck-trail ...]]
```

- `card->component` and `error-boundary` come from `views/card_list.cljs`.
  Each card type thus renders in a slide with no special code.
- The React key is the card key, so a slide change mounts a new component.
- The card list is not mounted in presentation mode, so a card never has
  two mounted copies. The nav bar stays mounted and hidden, so its local
  state survives.
- A click listener on the slide, in the capture phase, takes each click on
  a link before a card component can act on it.

### Content size

- The view computes one factor, `--deck-zoom`, from the viewport width:
  the width divided by 1200, limited to the range 1 to 3.
- The slide has a width of 900 CSS pixels at most, and `transform:
  scale()` with the factor makes it larger.
- A transform does not change the layout size. The frame around the slide
  gets the scaled size: CSS sets the width, and a `ResizeObserver` on the
  slide sets the height. The frame has `margin: auto`, which centers a
  short slide and keeps the top of a tall slide reachable.
- The stage is a CSS size container. The minimum height of the slide uses
  the `cqw` and `cqh` units of the stage.
- Ace computes a wrong pointer position under a transform unless its
  `hasCssTransforms` option is on. A `MutationObserver` on the slide sets
  the option on each Ace editor that appears in the slide.

### Icons

Release builds cut the icon font down to the icons in
`build/font-subset/icons.txt`. An icon that is not in the list shows as
its name in a release build. This work added `slideshow`, `more_vert`,
`info`, and `refresh`.

## Decisions

Each entry names what was decided and what was dropped.

### Layout

- **No scaled canvas.** Frameworks such as reveal.js draw each slide on a
  fixed canvas and cut content that does not fit. Cards have any length,
  so the stage scrolls. Gamma is the nearest model.
- **A transform, not the `zoom` property.** `zoom` is simpler, but Plotly
  showed no hover label under it, and Ace put the cursor three lines below
  the click. A larger root font size was tried too: sizes in pixels did
  not grow with it.
- **The content at the top of the frame.** The vertical center was tried.
  The first line then moved between a short card and a tall card, and the
  cards are documents, not one-line slides.
- **The page name always shows.** Phase 1 had no page name on screen, and
  the first trail showed only in a nested deck.
- **Bold for the last slide.** An end mark `∎` was tried. It did not say
  what it was for.
- **The trail at the right, nearest page first.** The first trail was next
  to the slide number, in the order of the path.
- **No temporary text.** An answer in the status to Next on the last slide
  was proposed and rejected.

### URLs

- **The view and the position are separate.** The first proposal was
  `?slide=3`. It joined the two, so the page view had no card address.
- **The fragment is a pure anchor.** `#/3?view=deck` was considered. It
  keeps the view off the wire, but the fragment is then a small URL: it
  needs a custom parser, and a plain same-page link removes the view. The
  cost of the chosen form is that the server receives `view=deck` on a
  full load and ignores it.
- **A position for a card with no id.** A hash and a slug from the heading
  look like an identity and break on an edit. A position promises only
  what it can keep.
- **The deck writes only positions.** The first build wrote the
  `:card/id` for a card that has one, and the forms mixed.
- **No real `id` attributes on cards.** The browser scroll works in one
  case of four, and an id from user text can equal an app id.

### History

- **Each slide change is an entry.** The first build replaced the entry,
  so that Back left the deck in one step. It was rejected: Back and
  Forward must work as on each other site.
- **One key press is one entry.** A first build put the changes of a fast
  burst into one entry. The app now ignores key repeat for a slide change.
- **`Esc` and `Backspace` are steps forward.** Both first went back in the
  history by a counted number of entries. After `Esc` or a pop, Back then
  did not return to the slide that the user left. The cost of the current
  rule: after a long talk, the user presses Back many times to leave the
  page.
- **`Esc` leaves, `Backspace` pops.** `Esc` as the pop was the first
  design. A presenter in a nested deck then had no way to leave at that
  place.
- **`Backspace` does nothing at the first level.** An exit there was
  discussed. One press too many would leave the presentation in front of
  an audience.
- **"Present" starts at slide 1, and `Esc` clears the fragment.** A first
  rule kept the fragment, so the URL acted as "present from here". After
  `Esc` at slide 2 and a scroll, "Present" started at slide 2. The card
  action is the correct home for that behavior.

### Links

- **Only wiki links are deck actions.** A first build decided by the URL
  of a link, so a plain Markdown link to a wiki page started a level. The
  page view lets the browser follow such a link, and the deck went further
  than that.
- **Card links are part of the wiki link.** `[[Page#card]]` was built
  before the deck behaviors, because they depend on it.
- **No source link on a transcluded slide.**
- **No rule for loops.**

### Menus and the gutter

- **"Present" is a page action.** It moved from the global menu to the
  page menu.
- **The card details are a tooltip.** Three layouts of a details row were
  tried and dropped. The first info button drew its own popup and showed a
  check mark after the copy; both were dropped for the browser tooltip.
- **The info button copies the hash.** The old click copied the full code
  for a transclusion.
- **`Esc` does not close the revision list.** It closed on each `Esc`
  before, also when the deck or an editor took the key.

### Fixes to existing behavior

- The link index took the full text in the brackets as the page name, so
  `[[Page|text]]` gave a wrong backlink and a wrong broken link. It also
  used a wider pattern than the renderer, so it recorded a link for text
  that does not render as one, such as a nested vector in Clojure code.
  The index now uses the matcher of the renderer.
- The root component made a new theme reaction on each render and never
  disposed it. Presentation mode made the root render on each change of
  the app db, so the watches on the app db grew without limit. The root
  now reads its values through cursors and makes the reaction one time.
- `push-state` compared only the state to find a duplicate entry. The
  state does not hold the fragment, so a link from `/pages/P#3` to
  `/pages/P` made no entry. It now compares the URL too.
- A declined Back to a different page left the URL of the refused entry
  in the address bar.
- Two cards with the same content had the same React key in the card
  list.
- The keyboard could not open the app menu or reach its items.
- The history state held the page name as the URL encodes it. Back to the
  first entry of a page with a space in its name loaded a wrong page.
- A long detail value ran into the next column of the card gutter in a
  narrow window. The details row is gone.
- Each system card had the same React key, because the key was the
  function `clojure.core/key` and not a value. The key is now the page
  name and the id of the system card.

## Verification

Each step was verified in headless Chrome against a copy of the example
wiki, with test pages for the deck, the links, and the levels. The client
and server test suites pass.

Unit tests cover the deck state, the card addresses, the wiki link
renderer, the link index, the export, and the confirmation process.
A client regression test delivers a late page response after a history
traversal to Transcript or Jobs and checks that the selected view stays.

Not covered:

- **Automated end-to-end history tests.** The Back and Forward checks in Chrome
  ran from scripts outside the repository.
- **Firefox and Safari.** The parts with the most risk are fullscreen with
  `Esc`, the history calls, and the scale of the slide.
- **A full release build.** Only the font subset script ran.
- **`view=deck` on a snapshot page.** The rule has a unit test.
- **The native tooltip** of the info button, which a headless browser does
  not draw.

Two facts for a later browser test:

- A headless Chrome session holds 50 history entries at most. A long
  session then gives wrong results for Back. Use a new profile.
- After `window.open`, the first tab is in the background, and the app no
  longer renders. Run the checks that open a tab last.

A review of the finished branch gave eleven issues, numbered 1 to 11 in
the issue tracker of the repository. Each one is fixed, and each fix was
verified in headless Chrome or by a unit test. The commit of a fix names
its issue.

## Discard and page-load contract

The view process coordinates editor sessions, discard decisions, and
navigation. A page-load process handles the HTTP request.
For example, Back can replace a card editor's Esc request while its dialog
is open. The answer then belongs to the current destination. [Issue #15](https://gitea.internal/james/bardigan-cay/issues/15)

### Ownership

- **The view process** receives editor changes and navigation intents on
  one channel. Its loop owns the dirty draft versions, the pending
  decision, and the page awaiting installation. Each mounted editor has
  its own session ID.
  Two cards with identical content can have independent drafts. Their
  content hash still identifies the card for storage operations. Full-page
  and card editors report changes, saves, and closure directly. A new edit
  gives the draft a new version, even when it was already dirty.
  The browser unload warning observes whether any session is dirty.
- **The page-load process** owns the active page GET. It can start a
  request, abort it when another fetch replaces it, or cancel it while
  staying available for a later fetch. Reuse the shared switching request
  process with this cancel-without-replacement operation. Page callers
  distinguish a superseded load (`:canceled`) from a failed load
  (`:failed`). Other request streams retain their existing result convention.
- **The caller** supplies the destination and the action to apply to the
  editor, app-db, or history. The view process runs the action in the same
  turn as the final permission check. It gives queued browser input
  priority over a delivered page, a dialog answer, or a ready effect.
  Deferred history repairs and scrolls run only while the process owns
  the navigation that scheduled them.

### Permission and action order

A caller asks about one editor session or all sessions its action would
discard. The process approves a clean scope without opening a dialog. A newer request
withdraws the older question before presenting its own. A traversal that
can proceed locally also withdraws an obsolete question.

| Answer | Caller behavior |
|---|---|
| `:ok` | May perform this action with the drafts covered by the decision. A draft stays dirty until it is saved or actually discarded. |
| `:declined` | Keep the editors and their text. If the browser already traversed, the caller that still owns that entry restores the URL of the visible page. |
| `:canceled` | Release the obsolete caller. Only the current action may change the view or history. |

| Action | Sequence |
|---|---|
| Page link or traversal that requires a fetch | Supersede the previous load, obtain permission for all affected sessions, then fetch. Check ownership and permission again at installation. |
| Esc in the full-page editor | Use the page reload sequence. On failure the editor retains its draft and a retry asks again. |
| Esc in a card editor | Obtain permission for that session and close just that editor on approval. |
| Select Edit page, Transcript, Jobs, or Present | Obtain permission for the affected editors. On acceptance, recheck availability, supersede the pending load, and enter the view. |
| Back or Forward to a view that unmounts editors without a fetch | Supersede the previous navigation as soon as the browser traverses. Obtain permission for the affected editors before switching views. |
| Same-page fragment traversal that keeps the editors mounted | Supersede obsolete work and apply the fragment locally. |
| Reorder a card | Apply the order and preserve drafts in the surviving card editors. Emit the card-editor discard notification only when committing an authorized discard, including a same-page reload that reuses card components. |

A response may arrive while a later view change awaits permission. Hold
the result until that decision. Accepting the view change supersedes the
load. Declining leaves the load eligible to finish, but the original
permission covers only the drafts as they stood when it was granted.
If installation would discard a new or subsequently edited draft, preserve
it. Only a still-current destination may ask for fresh permission before
installing the response.

### Acceptance checks

1. Exercise dirty full-page Esc, card Esc, and Edit page with both answers.
   Clean full-page Esc exits directly. After a failed reload, the draft
   survives and the next Esc asks once.
2. Press Back with the Esc or Edit dialog open. Count native `showModal`
   and `close` calls. Withdraw the obsolete dialog. Show a replacement only
   if the current action needs an answer, and let one answer decide it.
3. Edit two identical cards and discard one. Following a page link must
   still ask about the remaining draft. Reorder a different card and
   verify that the draft stays open with its text intact. Approve a
   same-page reload and verify that the next page link proceeds directly.
4. Hold a page response, dirty a card, open Transcript, and decline. On
   release the draft survives. Also cover an already-delivered response
   superseded by Forward and a same-page fragment move with an open editor.

Each successful page installation increments `:page-load` in app-db. A
surviving card shell closes an editor opened on the previous load. A
reorder preserves the load number and the surviving editors.

The client starts `wiki.bc.view.view-process` once. Editors and views send
events through `wiki.bc.events.view`. The view process delegates the page
GET to `wiki.bc.navigation.page-load-process` and holds a delivered
response while a competing view decision is pending.

## Open items

Accepted limits:

- A click in an iframe embed moves the keyboard focus into the iframe. The
  hotkeys stop until the user clicks outside it.
- After `Esc`, each card returns to its configured expand or collapse
  state, because the card list mounts again.
- The deck has no touch interface.
- Nothing on screen says that `Backspace` pops a level, or what the info
  button copies.
- The info tooltip shows the position number as "id", not a declared
  `:card/id`.
- The wiki help pages `CardBar` and `TransclusionExample` describe a click
  on the hash in the gutter, which is no longer on screen. No help page
  covers presentation mode or the card links. A change to a help card
  changes its hash, and that breaks a transclusion by hash.

Not built:

- Presentation mode on a snapshot page.
- A "copy link" action for a card.
- Heading anchors as a third kind of address.
- A list of links to cards that do not exist.

Phase 4 candidates, in no order:

- Card configuration: skip a card, merge a card with the one before it,
  speaker notes, custom slide rendering.
- An overview grid, go-to, blackout, fragments.
- A speaker view in a second window.
- Transitions, with respect for `prefers-reduced-motion`.
- Print and PDF.

## Research summary

- **Keys.** All slideshow frameworks use `→`/`←`, `Space`/`Shift+Space`, and
  `PageDown`/`PageUp`. Most add `Home`/`End`, `F`, and `Esc`.
- **Tall content.** Most frameworks cut it. The loss-free options are scroll
  inside the slide (Quarto `.scrollable`, Jupyter RISE, Gamma) and a scroll
  view of the full deck (reveal.js 5).
- **Nearest model.** Gamma: a card has no fixed size, `←`/`→` change the
  card, and `↑`/`↓` scroll. Gamma users complain when one input must scroll
  and also change the card.
- **Links.** Notion and Obsidian Slides Extended turn links off in
  presentation mode. Links are broken in Obsidian core Slides.
- **History.** Most frameworks push one history entry for each slide. Marp
  and reveal.js with `hash: true` replace the entry.
- **Start and exit.** Tools that start at the current unit and return focus
  to it on exit get no complaints (RISE, Roam, Notion).
