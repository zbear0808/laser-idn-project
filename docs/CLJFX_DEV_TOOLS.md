# cljfx dev tools

[cljfx/dev](https://github.com/cljfx/dev) looks up types and props, checks descriptions, and adds component stacks to render errors. It comes with the `:dev` alias, so production builds don't have it.

## At the REPL (`:dev`)

`dev/user.clj` wraps them:

| Call | Gives |
|---|---|
| `(help)` | every cljfx type |
| `(help :label)`, `(help :label :graphic)` | a type's props; one prop's value |
| `(help-ui)` | the same in a searchable window |
| `(explain-desc desc)` | what is wrong with a description, or `Success!` |

## While the app renders (`:dev-validate`)

```sh
clj -M:<platform>:dev:dev-validate:laser-show:repl
```

Every description is checked, a render error names the cljfx component stack, and **F12** opens the component inspector. To inspect the live JavaFX nodes instead, use the [plorer skill](../.agents/skills/plorer/SKILL.md).

- Each render pass gets several times slower (about 4.5× in plans/2026-12-09-timeline-ui/editor-fps-findings.md@21f122b7), so `:dev` alone leaves it off and says so in the log. Don't measure performance or caches with it on. CI's dev-mode steps run with it.
- [`app/create-app`](../src/laser_show/app.clj) adds [`laser-show.dev-renderer/middleware`](../dev/laser_show/dev_renderer.clj) to the renderer when `dev-config/validate-renders?` is true. If it can't be loaded, one warning is logged and rendering goes on without it.
- `dev_renderer.clj` also replaces the cljfx.dev specs that reject what cljfx 1.10.6 renders: `ext-many` children with `:fx/key`, and string collections as `:style-class` on menu items and split menu buttons. After a cljfx/dev upgrade, drop a correction and run `laser-show.renderer-wiring-test`, which pins both sides.
- If you change the wiring, keep the [context-aware rendering and the single dispatcher](CLJFX_STATE_MANAGEMENT.md#reactive-state-in-this-app), and check what reaches the renderer: the startup message alone doesn't show that the inspector is active.

## CSS hot reload

`(watch-styles!)` after `(start)`, then evaluate a style's `(def …)` form: the next render uses the new stylesheet. `(reload-styles!)` reloads them all, as after changing a colour other styles derive from.
