# First light: contract

**For:** `00-plan.md` (Tier 2, path rule 2: IDN-Hello requests). Last verified against 2779e7f0.

The app has no users (AGENTS.md § No Users Yet), and this plan changes no saved file and no add-on API, so the alpha's file and API versions don't apply. What binds is IDN-Hello itself (`docs/IDN-Hello-2022-03-27-draft.pdf`) and the oracles: `laser-show.idn.reference-test`, `test-resources/idn-reference/` and idn-mock-receiver at its pinned commit (`deps.edn:105`). None of them is edited, so no commit carries `Oracle-change:`. No safety-stage file is touched, so no commit carries `Safety-reviewed:`.

## 1. The bytes

Every datagram this plan sends is one that the app already sends today, built by `hello/create-packet-header` (`idn/hello.clj:29`):

| Datagram | Octets | To | Today | After |
|---|---|---|---|---|
| scan request (IDN-Hello §4.1.1) | `10 00 00 01` | port 7255 | `255.255.255.255` only (`hello.clj:230`) | FL1: each distinct address of `[broadcast-address & broadcast-addresses]`, once per scan |
| service map request (§4.2) | `12 00 00 01` | a unit that answered, port 7255 | each unit, after the scan (`hello.clj:255-292`) | unchanged |
| scan request, unicast (§4.1: "can be sent as … unicast … for reachability checks") | `10 00 00 01` | one projector's `host:port` | never | FL2: at a check |
| service map request | `12 00 00 01` | the address that answered the check, its `:port` | never | FL2: after an answer |

- No IDN-RT byte changes. The engine's socket, sequence counter and close pair are untouched, since a check uses its own socket.
- A check sends at most two datagrams and listens for at most 2 × `CHECK_TIMEOUT_MS` (1000 ms).
- Header: command, then flags/client group 0, then sequence 1, as the scan uses today (`hello.clj:230`, `:262`).

## 2. The pin, committed before FL1

`laser-show.idn.hello-test/scan-requests-as-before-test`, recorded on today's code (a redefined `hello/send-packet` collects `[host port hex]`, as `hello_test.clj:162-169` redefines its neighbours):

```clojure
(hello/discover-devices "255.255.255.255" 100)
;; sent => [["255.255.255.255" 7255 "10000001"]]
```

After FL1 it stays green for one address. Its sibling `every-address-gets-one-scan-request-test` pins the new list:

```clojure
(hello/discover-devices ["255.255.255.255" "192.168.1.255" "192.168.1.255" "10.0.0.255"] 100)
;; sent => [["255.255.255.255" 7255 "10000001"] ["192.168.1.255" 7255 "10000001"] ["10.0.0.255" 7255 "10000001"]]
```

If tech-debt/07 P1's golden (`test/laser_show/idn/hello_golden.edn`) lands first, these become entries of its `:requests` instead, recorded the same way.

FL2's pin: `hello-test/check-sends-only-hello-requests-test`.

```clojure
(hello/check-unit "127.0.0.1" 7300 50)   ; a redefined receive answers the scan, then the map
;; sent => [["127.0.0.1" 7300 "10000001"] ["127.0.0.1" 7300 "12000001"]]
(hello/check-unit "127.0.0.1" 7300 50)   ; nothing answers
;; sent => [["127.0.0.1" 7300 "10000001"]]   result {:state :silent …}
```

Then `check-unit-answers-test` runs it against idn-mock-receiver on loopback, with no redefinitions: its unit name and services come back.

## 3. The seam with honest-status P4 (`:reply`)

honest-status reserves `:reply` in a projector's status for IDN reachability (its §7.5, decision 10) and treats nil as today. Until the IDN-RT acknowledge plan writes it from inside the engine, P4's `laser-tiles` reads FL2's `subs/projector-reach` and maps it:

| `[:rig-ui :reach id] :state` | `:reply` P4 gets | Tile |
|---|---|---|
| nil, `:checking` | nil | as today |
| `:answering` | `{:state :answering}` | "Answering" in the tooltip |
| `:silent` | `{:state :silent}` | "No answer" (attention) |
| `:failed` | `{:state :silent}` | "No answer", with FL3's sentence in the tooltip |

P4's `:age-ms` is the IDN-RT plan's, and a check has none. P4 words a reply without `:age-ms` as "didn't answer at <the check's time>". Whichever of FL2 and P4 lands second adds the mapping in `laser-tiles`.

## 4. What stays as it is

- `[:projector-ui :broadcast-address]` and its default (`state/domains.clj:306`).
- The scan's deadline and warnings (`output/discovery.clj:136-169`): IDN still answers within `TIMEOUT_MS`.
- The driver map, `laser-show-addon.edn`, `:discover`'s options (`docs/OUTPUT_DRIVERS.md:54`): add-ons already get `:broadcast-addresses`.
- `persistent-state-mapping` and `rig.edn`: `[:rig-ui :reach]` is session state.
