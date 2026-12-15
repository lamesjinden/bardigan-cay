# Workspace Card Isolation — Research Record

Status: research only (2026-12-14). No decision is made and no code is
changed. The "Recommendation" section is a proposal.

## Question

A Workspace card renders its result directly into the DOM of the page. Can
the result break the host page? If it can, must BC render the result in an
iframe?

The question came up during the design of a `view/mermaid` component for
the Workspace sandbox.

## Trust model

BC is a single-user system. BC assumes that the user wrote all content, so
the content is trusted. The risk in this record is an accident, not an
attack.

One planned feature weakens this assumption. See
[Agent-written content](#agent-written-content).

## How a Workspace card runs today

The facts below come from `src/client/wiki/bc/views/workspace_card.cljs`.

- SCI evaluates the code on the main thread, in the JavaScript realm of the
  page.
- The sandbox maps `js` to `js/globalThis` with `:allow :all`
  (`base-sci-opts`). Workspace code can reach `js/document`,
  `js/localStorage`, and `js/location`.
- With `:eval-on-load true`, the `workspace` function evaluates the code
  when Reagent creates the component. The evaluation is synchronous.
- `eval-string` catches an exception that the evaluation throws. It does
  not catch an exception that a returned component throws later, during
  render.
- The `[:output ...]` element holds the result. A string that starts with
  `<` goes to a `dangerouslySetInnerHTML` div. A `[:div ...]` vector goes
  to Reagent as hiccup. A function goes to Reagent as a component.
- `util/get-element-by-id` searches only below the root element of the
  card.
- No cleanup hook runs for Workspace code when the card unmounts or when
  the user evaluates the code again.
- `error-boundary` in `src/client/wiki/bc/views/card_list.cljs` wraps each
  card.

## Findings

| Failure | Possible today? | Notes |
|---|---|---|
| A result component throws during render | Contained | The card error boundary catches the error. The boundary replaces the whole card, so the editor disappears with the result. |
| CSS leaks out of the result | Yes | A `<style>` element in an HTML string, or a `[:style ...]` hiccup node, applies to the whole page. |
| Host CSS changes the result | Yes | The rules in `main.css` apply to all result markup. |
| The result covers the page | Yes | `position: fixed` or a high `z-index` can hide the BC interface. |
| Code changes the host DOM or state | Yes | The code has full access to `globalThis`. |
| Code leaves timers or listeners behind | Yes | Nothing stops them when the card unmounts or evaluates again. |
| Code never returns | Yes | A loop freezes the tab, because SCI runs on the main thread. |

The last failure is the most severe. With `:eval-on-load true`, the page
freezes each time it opens. The user cannot reach the editor and must
correct the markdown file on disk.

## Options

### Option 1: same-origin iframe

Reagent renders the result into the document of an iframe that has no
`sandbox` attribute.

- Isolates CSS in both directions.
- Stops overlay problems, because the result cannot draw outside the
  iframe.
- Does not isolate JavaScript. The code reaches the host through
  `js/parent`.
- Does not stop a freeze. SCI stays on the main thread.

Costs:

- BC must copy the theme CSS into the iframe and keep it in sync with the
  theme of the page.
- The iframe needs automatic height.
- Plotly and Mermaid measure text in a document. They must target the
  document of the iframe.

### Option 2: sandboxed iframe

The iframe has `sandbox="allow-scripts"`, which gives it an opaque origin.

- Isolates the DOM, storage, and cookies of the host.
- Isolates CSS in both directions.
- Some browsers run this type of iframe in a different process. This
  research did not confirm that a freeze stays inside the iframe.

Costs:

- SCI, Reagent, Plotly, and Mermaid must load inside the iframe as a second
  bundle.
- `cb/update-card` and the `http` namespace must go through `postMessage`.
  An opaque origin sends no cookies and is subject to CORS.
- The theme and height costs of Option 1 also apply.
- This is a rewrite of the Workspace card.

### Option 3: shadow DOM

The result renders into a shadow root on the `[:output ...]` element.

- Isolates CSS in both directions. A `<style>` element in the result stays
  in the shadow root, and the rules of `main.css` do not enter.
- Inherited properties and CSS custom properties pass through. The theme
  can thus continue to apply.
- The result stays in the same document. React, Plotly, and Mermaid
  continue to work, and there is no height problem.
- Does not isolate JavaScript and does not stop a freeze.
- Does not stop a `position: fixed` overlay.

This research did not build a prototype of Option 3. A prototype must
confirm React event handling and Plotly behavior inside a shadow root.

### Option 4: specific fixes without a container

Each fix handles one failure from the findings.

- **Result error boundary.** Put a second error boundary around the result
  only. The editor then stays usable when the result fails.
- **Escape hatch for `:eval-on-load`.** For example, a URL parameter that
  disables automatic evaluation. The user can then open a page that
  freezes and correct the code.
- **Cleanup hook.** Let Workspace code register a function that BC calls
  when the card unmounts or evaluates again.

### Not examined: Web Worker

A Web Worker moves the evaluation off the main thread, so the host can stop
a loop. A Web Worker has no DOM, and Workspace code returns hiccup and
components that hold functions. This research did not examine how to
divide evaluation from render.

## Comparison

| Failure | Same-origin iframe | Sandboxed iframe | Shadow DOM | Specific fixes |
|---|---|---|---|---|
| Render error removes the editor | No | No | No | Yes |
| CSS leak, both directions | Yes | Yes | Yes | No |
| Overlay covers the page | Yes | Yes | No | No |
| Code changes the host | No | Yes | No | No |
| Timers and listeners stay | No | Partly | No | Yes |
| Frozen page | No | Not confirmed | No | Yes, for `:eval-on-load` |

"Yes" means that the option handles the failure. For the sandboxed iframe,
timers stop when BC removes the iframe, but not when the code evaluates
again in the same iframe.

## Recommendation

Under the current trust model, do not use an iframe. Use Option 3 together
with Option 4:

1. Render the result into a shadow root.
2. Add an error boundary around the result.
3. Add an escape hatch for `:eval-on-load`.
4. Optionally, add a cleanup hook.

These changes handle each accident in the findings except the overlay and
a change to the host by the code. Those two need an author who writes such
code on purpose.

The sandboxed iframe is the only option that isolates the host from the
code. Its cost is too high while the user writes all content.

## Agent-written content

The external edit design lets agents write the markdown files directly. A
Workspace card that an agent writes, with `:eval-on-load true`, runs with
full access to the page when the user opens it. The content is then not
only the content of the user.

If that design goes ahead, examine this record again. Two responses are
possible:

- Use the sandboxed iframe (Option 2).
- Do not evaluate a card automatically when the user did not write it.

## Effect on `view/mermaid`

Isolation does not block the `view/mermaid` component. The component must
render into its own container element, and must not search the document
for its targets. It then works the same in the page, in a shadow root, and
in an iframe.

## Open questions

- Does a sandboxed iframe keep a freeze away from the host tab in the
  browsers that the user runs?
- Do React events and Plotly work correctly inside a shadow root?
- Which form does the `:eval-on-load` escape hatch take: a URL parameter, a
  user setting, or a time limit?
- Does the trust model change when agents write files?
