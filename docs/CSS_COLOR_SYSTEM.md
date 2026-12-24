# CSS Color System Documentation

This document describes the color system for the laser-show application UI.

## Overview

The color system provides a single source of truth for all colors used in the application, with computed state variants (hover, active, disabled) and semantic naming for better maintainability. The values live in `src/laser_show/css/theme.clj`; this document names the keys and what they are for.

## Design Principles

1. **Minimal palette** - Use as few distinct colors as possible while maintaining visual hierarchy
2. **Semantic naming** - Colors are named by their purpose, not their appearance
3. **Computed variants** - State changes (hover, active) are computed from base colors
4. **No hardcoded hex values** - All CSS modules use theme references

## Architecture

The color system is organized in tiers, all in `theme.clj`:

```
base-colors       raw hex values, the only place colors are defined
      ↓
semantic-colors   meaningful names mapped to base colors
      ↓           (bg-primary, text-primary, accent-success, ...)
computed-colors   derived state variants
                  (accent-success-hover, drop-target-glow, ...)

category-colors   the four category colors, by depth and by preset category
```

## Files

| File | Purpose |
|------|---------|
| `src/laser_show/css/colors.clj` | Color manipulation utilities (lighten, darken, with-alpha, desaturate) |
| `src/laser_show/css/theme.clj` | Color definitions (base, semantic, computed, category) and the base stylesheet |
| `src/laser_show/css/core.clj` | Accessor functions and stylesheet aggregation (`all-stylesheet-urls`) |
| `src/laser_show/css/controls.clj` | Buttons and the other shared controls |
| `src/laser_show/css/canvas.clj` | Cached JavaFX `Color`s and `Font`s for canvas drawing |

## Color Reference

### Base Colors (`theme/base-colors`)

| Key | Purpose |
|-----|---------|
| `:bg-base` | Main background (darkest) |
| `:interactive` | Buttons, inputs, cell content |
| `:border` | Borders, separators |
| `:hover` | Hover states |
| `:text-muted` | Muted and secondary text |
| `:green` | Success: running, connected |
| `:blue` | Selection, active state, info |
| `:orange` | Warning |
| `:red` | Danger, error |
| `:cat-blue`, `:cat-purple`, `:cat-green`, `:cat-brown` | Category colors |

### Semantic Colors (`theme/semantic-colors`)

| Key | Base color | Purpose |
|-----|------------|---------|
| `:bg-primary` | `:bg-base` | Root/window background (darkest) |
| `:bg-surface` | `:bg-base` | Panel backgrounds (the same, for a flat look) |
| `:bg-elevated` | `:bg-base` | Dialogs (the same, for a flat look) |
| `:bg-panel`, `:border-panel` | `:panel`, `:panel-line` | Cards, tables, the timeline's panels, and the lines between them |
| `:bg-raised`, `:border-raised` | `:raised`, `:raised-line` | Rows, devices, and their edges |
| `:bg-interactive` | `:interactive` | Buttons, inputs (default state) |
| `:bg-hover` | `:hover` | Hover state |
| `:bg-active` | `:border` | Active/pressed state |
| `:text-primary` | its own value | Main text, headings |
| `:text-secondary` | its own value | Secondary text |
| `:text-muted` | `:text-muted` | Hints, disabled text |
| `:border-subtle` | `:interactive` | Subtle borders |
| `:border-default` | `:border` | Standard borders |
| `:accent-success` | `:green` | Running, connected |
| `:accent-info` | `:blue` | Information, help, connecting |
| `:accent-warning` | `:orange` | Warnings, attention needed |
| `:accent-danger` | `:red` | Destructive actions, errors |
| `:selection-bg` | `:blue` | Selected items, active state |
| `:canvas-*`, `:keyframe-*`, `:safety-*` | their own values, or a base one | The visual editors', the keyframe timeline's and the safety editor's canvases, which draw them as `css.canvas`'s `ve-*`, `kf-*` and `safety-*` |

### Computed Colors (`theme/computed-colors`)

| Keys | Derived from |
|------|--------------|
| `:bg-interactive-hover`, `:bg-interactive-active` | `:bg-interactive`, lighter and darker |
| `:accent-success-hover`, `:accent-success-active` | `:accent-success` |
| `:accent-danger-hover`, `:accent-danger-active` | `:accent-danger` |
| `:selection-hover`, `:selection-focus` | `:selection-bg`, lighter |
| `:primary-bg`, `:primary-hover`, `:danger-bg`, `:danger-hover`, `:warning-bg`, `:warning-hover` | the button variants: `:selection-bg`, `:accent-danger` and `:accent-warning`, darker |
| `:on-bg`, `:on-bg-hover`, `:on-text` | selected and switched on: `:selection-bg`, with alpha for the fills |
| `:drop-target-bg`, `:drop-target-border`, `:drop-target-glow` | `:blue` (the glow with alpha) |
| `:text-disabled-muted`, `:bg-disabled` | `:text-muted` with alpha; `:interactive` desaturated |
| `:cell-content`, `:cell-content-hover` | `:border` |

### Category Colors (`theme/category-colors`)

| Key | Base color |
|-----|------------|
| `:depth-0`, `:geometric` | `:cat-blue` |
| `:depth-1`, `:wave` | `:cat-purple` |
| `:depth-2`, `:beam` | `:cat-green` |
| `:depth-3`, `:abstract` | `:cat-brown` |

## Usage

### In CSS Modules

A CSS module (`src/laser_show/css/*.clj`, with `[laser-show.css.theme :as theme]`) destructures the theme's maps inside its `css/register`:

```clojure
(let [{:keys [bg-interactive bg-hover text-primary]} theme/semantic-colors]
  {".my-button"
   {:-fx-background-color bg-interactive
    :-fx-text-fill text-primary

    ":hover"
    {:-fx-background-color bg-hover}}})
```

### In View Components (Inline Styles)

```clojure
(ns laser-show.views.example
  (:require [laser-show.css.core :as css]))

(defn my-component [{:keys [status]}]
  {:fx/type :label
   :text "Status"
   :style (str "-fx-text-fill: "
               (if (= status :success)
                 (css/accent-success)
                 (css/red))
               ";")})
```

### For Canvas/Graphics (JavaFX Color objects)

Canvas code uses `laser-show.css.canvas` instead of calling `Color/web` while it draws:

```clojure
(require '[laser-show.css.canvas :as cc]
         '[laser-show.css.core :as css])

(.setFill gc (cc/color (css/bg-primary)))           ; a cached Color
(.setStroke gc (cc/color (css/selection-bg) 0.5))   ; with alpha
(.setStroke gc cc/tl-playhead)                      ; a timeline token
(.setStroke gc cc/ve-grid)                          ; a visual editor's grid
```

## Accessor Functions (`laser-show.css.core`)

| Function | Returns |
|----------|---------|
| `(css/bg-primary)` | Root/window background (darkest) |
| `(css/bg-surface)` | Panel backgrounds |
| `(css/bg-elevated)` | Elevated surfaces (cards, dialogs) |
| `(css/text-primary)` | Primary text |
| `(css/text-secondary)` | Secondary text |
| `(css/text-muted)` | Muted/hint text |
| `(css/border-default)` | Default border |
| `(css/accent-success)` | Success (green) |
| `(css/accent-warning)` | Warning (orange) |
| `(css/selection-bg)` | Selected item background |
| `(css/green)`, `(css/blue)`, `(css/orange)`, `(css/red)` | The base accent colors |
| `(css/border)` | The base border and hover-state color |

For a color with no accessor, read it from the theme's maps, e.g. `(:accent-danger theme/semantic-colors)` or `(:depth-0 theme/category-colors)`, or add an accessor next to the others.

## Controls and shared classes

The look comes from three programs: VS Code's tabs, Ableton's timeline and Photoshop's fields, dropdowns and menus. Use what is here before you write a class; a new screen usually needs none of its own.

`src/laser_show/css/controls.clj` styles JavaFX's own classes (`.button`, `.menu-button`, `.toggle-button`, `.split-menu-button`, `.radio-button`, `.split-pane`, `.separator`), so a control with no class looks right. **Keep the JavaFX class when you add one**: `["button" "primary"]`, never `["primary"]`, which drops its padding and states. `laser-show.css.controls-test` fails on one that does.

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
- **An inline `:style` is for data** (a vibe's or group's colour, a computed size). `test-resources/inline-style-baseline.edn` holds each view file's count.
- **Window sizes:** a button whose text must not be cut off takes `:min-width :use-pref-size`. After a change of size or padding, take the gallery at small and large windows: `clj -M:<platform>:dev:test-ui-headless:ui-gallery debug-output/sizes 1000x640 1024x700 1366x740 1920x1050 2560x1400`; each folder's index.md lists what is cut off.

## Color Utility Functions

The `laser-show.css.colors` namespace provides pure functions for color manipulation:

```clojure
(require '[laser-show.css.colors :as colors])

(colors/lighten "#4CAF50" 0.1)     ; 10% lighter
(colors/darken "#4CAF50" 0.1)      ; 10% darker
(colors/with-alpha "#4CAF50" 0.5)  ; 50% opacity, as #RRGGBBAA
(colors/desaturate "#4CAF50" 0.5)  ; half as saturated, for disabled states
(colors/parse-hex "#4CAF50")       ; => {:r 76 :g 175 :b 80 :a 255}
```

## Best Practices

1. **Never use hardcoded hex values** - Always use accessor functions from `css/core.clj` or theme references in CSS modules. A test holds each file under `src/laser_show/views/` and `src/laser_show/css/` (but `theme.clj`) to its count of colour literals, in `test-resources/colour-literal-baseline.edn`: hex colours, named ones (`white`, `Color/WHITE`) and colours made of numbers (`(Color/rgb 40 40 40)`, `rgba(0,0,0,0.5)`). The test (`test/laser_show/css/colour_literals_test.clj`) says what counts. A count only goes down: when a literal becomes a theme colour, set the file's count to the number the test prints, in the same commit. A new colour goes in `theme.clj`. Colours that are data, such as the zone group palette, are on the test's `palettes` list

2. **Use semantic names** - Prefer `accent-success` over `green` for clarity

3. **Computed variants** - Use `accent-success-hover` instead of manually lightening

4. **CSS Classes over inline styles** - When possible, use CSS classes defined in the CSS modules

5. **Canvas drawing** - Use `laser-show.css.canvas`: `(cc/color (css/bg-primary))`, not `Color/web` in the draw loop
