# As built: wave 2, inputs lane (1.9, 1.17)

## 1.9 · Contract: three new keys in settings.edn

Written before the code. Defaults shown; each is this computer's, never a show's.

```clojure
{:link {:auto-connect? true   ; connect to Carabiner at start
        :sync-enabled? false  ; Sync BPM from Link
        :beat-sync? true      ; Align beats with Link
        :latency-ms 0}        ; whole ms, -500 to 500
 :gamepad {:enabled? true}
 :keyboard {:enabled? true}}
```

- A change in Settings (or the toolbar's Link button, for `:sync-enabled?`) writes the live switch and the saved one, and so settings.edn.
- `app/load-settings` applies the saved values to the live switches before the app's state is made, so before the window, the gamepad poller and Link's auto-connect. `:auto-connect? false`: no `:link/connect` at start.
- **Bad values:** a latency that isn't a finite number is 0, one out of range is clamped. A switch that isn't true or false is its default. A key that isn't a map is its default.
- **Not saved:** Link on or off itself (`:link-enabled?`), the connection, the peers and Link's tempo. Link starts off, as before; Sync BPM then holds as soon as it is turned on.
- **Pinned by:** `settings-file-test/link-gamepad-and-keyboard-settings-contract-test`.
