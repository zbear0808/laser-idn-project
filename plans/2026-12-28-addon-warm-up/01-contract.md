# `:open-dry`: the contract

`:open-dry (fn [config ctx] session)`, an optional key of the driver map. It opens a session like `:open`'s that **reaches no device**. The app streams made-up frames to it at launch, so the JVM has compiled the driver's send path before a show needs it.

## Rules

- **D-1. Nothing leaves this machine.** No packet to an address that isn't loopback, no DNS lookup, no web request, no scan, no USB device opened, claimed or listed, no native library loaded only for this. **The frames are lit:** a byte that reached a laser would make light nobody asked for.
- **D-2. The address is withheld.** `config` is the projector's, without its `:host` and `:string` fields (so no address, serial, USB path or key file), or `{}`. A missing one must not make it throw, and must never mean "the first one found". If one arrives anyway, ignore it.
- **D-3. The session is a real one.** The driver's own `:session-info`, `:buffer-state`, `:send-frame!`, `:on-error`, `:status` and `:close!` run on it unchanged, with no "is this dry?" test on the per-frame path.
- **D-4. As much of the real path as it can.** The encoder, encryption, pacing, locks and the same socket classes, over loopback where the wire is a socket: a stub in place of the socket teaches the JVM the wrong class, and it throws code away at the first real send. Only what D-1 forbids is replaced.
- **D-5. Cheap and bounded.** It returns within 1 s, honours `(:cancelled? ctx)`, and several may be open at once. `:close!` ends its threads and sockets within 500 ms, the loopback receiver's too.
- **D-6. Apart from the real ones.** It shares no mutable state with a real session, may run beside one, and logs nothing at INFO or above on success.
- **D-7. A failure is harmless.** It may throw; the app logs it and goes on without it. It must not leave anything open.

## Example

| Call | Result |
|---|---|
| `(open-dry {} {:id :warm-up :scan-rate 30000 :fps 60 :cancelled? (constantly false)})` | a session |
| `(send-frame! session lit-frame ctx)` | the same `{:transfers :duration-us}` as on a real session |
| `(open-dry {:host "192.168.1.20"} ctx)` | a session on loopback; nothing sent to 192.168.1.20 |

## Tests (each add-on)

1. A dry session takes a few hundred frames (dark, red, green, pure blue, mixed; 1 to the frame limit points; `[]` too) through the driver's public fns, and gives the results a real session on the add-on's fake device gives.
2. With an unreachable or bogus `:host` (or USB path) in the config, it still opens, and the real `:open`'s connect, lookup, list and web-API fns are never called (redefine them to throw).
3. The loopback receiver's address is loopback, checked on the socket.
4. `:close!` leaves none of its threads alive and its sockets closed; twice is fine.
5. It opens with `{}`.
