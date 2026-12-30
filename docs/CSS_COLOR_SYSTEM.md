# Colours, controls and shared classes

Every colour comes from `src/laser_show/css/theme.clj`. Pick one by what it's for, never by its look, and never write a hex value anywhere else.

## Colours

`theme.clj` has the values, in maps made from one another:

| Map | Holds |
|---|---|
| `base-colors` | the shared raw hex values. Use them only to make the others (a colour with one use has its hex in `semantic-colors`) |
| `semantic-colors` | names by purpose (`:text-primary`, `:accent-success`): what the UI uses |
| `computed-colors` | hover, active, disabled and drop-target variants, the button fills (`:primary-bg`, `:danger-bg`, `:warning-bg`) and the switched-on tint (`:on-bg`). Use these rather than lightening a colour yourself |
| `band-colors` | the status band's colours by tone, from the `:state-*` ones |
| `category-colors` | group depths, and the preset categories |

What the semantic names don't say:

- `:bg-primary`, `:bg-surface` and `:bg-elevated` (window, panel, dialog) are one colour, for a flat look.
- `:bg-panel` and `:border-panel` are for cards, tables and the timeline's panels; `:bg-raised` and `:border-raised` for the rows and devices on them.
- `:accent-success` is running or connected; `:accent-info` is information, help and connecting; `:selection-bg` is selected or active.
- `:canvas-*` and `:safety-*` are for the visual editors' and the safety editor's canvases, which draw them as `css.canvas`'s `ve-*` and `safety-*`.

### Using one

In a CSS module, destructure the theme's maps inside its `css/register`:

```clojure
(let [{:keys [bg-interactive bg-hover text-primary]} theme/semantic-colors]
  {".my-button"
   {:-fx-background-color bg-interactive
    :-fx-text-fill text-primary
    ":hover" {:-fx-background-color bg-hover}}})
```

In a view, call an accessor from `laser-show.css.core`, such as `(css/accent-success)`. For a colour with none, read the map (`(:accent-danger theme/semantic-colors)`) or add one beside the others.

On a canvas, use `laser-show.css.canvas`, which caches: `(cc/color (css/selection-bg) 0.5)`, or a token such as `cc/tl-playhead`. Never `Color/web` in a draw loop.

To derive a colour, `laser-show.css.colors` has `lighten`, `darken`, `desaturate`, `with-alpha` (each takes a hex colour and an amount from 0 to 1) and `parse-hex`.

### The literal count

`test/laser_show/css/colour_literals_test.clj` holds each file under `src/laser_show/views/` and `src/laser_show/css/` (but `theme.clj`) to its count of colour literals in `test-resources/colour-literal-baseline.edn`: hex, named (`white`, `Color/WHITE`) and numeric (`(Color/rgb 40 40 40)`, `rgba(0,0,0,0.5)`). A count only goes down: when a literal becomes a theme colour, set the file's count to the number the test prints, in the same commit. Colours that are data, such as the zone group palette, are on the test's `palettes` list.

## Controls and shared classes

The look comes from three programs: VS Code's tabs, Ableton's timeline and Photoshop's fields, dropdowns and menus. Use what is here before you write a class; a new screen usually needs none of its own.

`src/laser_show/css/controls.clj` styles JavaFX's own classes (`.button`, `.menu-button`, `.toggle-button`, `.split-menu-button`, `.radio-button`, `.separator`), so a control with no class looks right. **Keep the JavaFX class when you add one**: `["button" "primary"]`, never `["primary"]`, which drops its padding and states. `laser-show.css.controls-test` fails on one that does.

| Class | Use |
|---|---|
| `button primary` | the one main action of a window or card (blue) |
| `button danger`, `button warning` | removes something; stops something that runs |
| `button compact` | 20 px high, for toolbars and rows |
| `button large` | the main toolbar's 32 px buttons |
| `button quiet` | an icon or small command with no fill until the pointer is on it |
| `toggle-button`, `button on` | switched on: a blue tint with blue text |
| `tab-btn`, `tab-btn-active` | every tab bar |
| `text-input text-field`, `… compact` | every text field; a `dense` container makes all of its fields compact |
| `row`, `row selected`, `row plain` | an item in a list; selected is a blue tint with a bar at the left |
| `card` | a framed group of settings |
| `chip`, with `running`, `freewheel`, `warning` or `outline` | a small state label |
| `section-title`, `hint`, `field-label`, `label-secondary`, `header-primary` | text |
| `text-success`, `text-warning`, `text-danger`, `text-info`, `text-muted`, `text-secondary` | text of the default size in a theme colour |

- **Green means running or connected**, never a button. Close is a plain button.
- **Corners:** 2 px for controls and rows, 4 px for cards and pads, round for chips, none for tabs and panels.
- **Classes, not inline styles.** An inline `:style` is for data (a vibe's or group's colour, a computed size). `test-resources/inline-style-baseline.edn` holds each view file's count.
- **Window sizes:** a button whose text must not be cut off takes `:min-width :use-pref-size`. After a change of size or padding, take the gallery at small and large windows: `clj -M:<platform>:dev:test-ui-headless:ui-gallery debug-output/sizes 1000x640 1024x700 1366x740 1920x1050 2560x1400`; each folder's index.md lists what is cut off.
