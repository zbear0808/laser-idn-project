# Cue groups: contract

The saved keys this plan adds, and the pins committed before each phase changes behaviour.

## 1. A cue's group override (P1)

`content.edn`, a cue in `[:chains :cue-chains]`. Absent means "worked out" (§7.1 of the plan). Any keyword not in `vibes.groups/groups` reads as absent.

```clojure
{#uuid "63756500-0000-0000-0000-000000000002"
 {:name "Ring in Ring"
  :group :lines            ; NEW, optional: the user filed this ring under Lines
  :items [...]}}
```

Copy, paste, a cue file (`state.cell-file`) and Duplicate carry it, since they copy the cue map whole.

## 2. A group vibe (P2)

`project-metadata.edn`, `[:config :vibes :library id]`. A vibe with `:group` saves no slots: `fill` writes them on read. `:hit`'s and `:accent`'s `:select`, `:mode` and `:beats`, and `:allow-audience?`, are the vibe's own and saved as today.

```clojure
{:vibe-3 {:id :vibe-3 :name "Rings" :color "#E67E22" :allow-audience? false
          :group :rings                                   ; NEW
          :hit {:select :shuffle :mode :decay :beats 1.0} ; no :cells
          :accent {:select :shuffle :mode :decay :beats 2.0}}}
```

A filled vibe (what `library/vibe` returns) has `:from-group :rings` in place of `:group`, so it can't be filled twice. It is never saved.

`:vibe/make-editable` turns it into today's vibe: `:group` gone, `:hit :cells`, `:accent :cells`, `:flash`, `:bed nil` and `:fx` written from the filled picks.

## 3. Pins

- Before P1: `vibes.groups-test/cue-group-test` asserts the §7.1 table on `resources/default-show` as it is at 48f07a97 (its rows are the groups).
- Before P2: `library-test/fill-is-identical-without-group-test` on the default show's three hand vibes, and `engine-test`'s existing hand-vibe tests, stay green unchanged. P2 changes `default-show-round-trips-test`'s fixture by re-exporting the default show (`default_show/export!`) in the same commit as the new vibes.
