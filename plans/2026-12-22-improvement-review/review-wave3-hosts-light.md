# Review: hosts lane, wave 3 (D10): light reaching more units, or a laser wrongly dark

Read at `1bc37b01`, diff `c9fbfdb4..1bc37b01`. Probes: one scratch JVM (JDK 25.0.5, macOS), loopback sends only, no broadcast. OS and JDK sources: xnu `main`, Linux `master`, JDK `jdk-25-ga`.

**Verdict: LAND AFTER FIXES** (H1; H2 to H4 are text or optional).

No stream packet was found that still reaches more than one unit on a network the app or the OS can know about.

## Findings

### H1. should-fix: on a /31 link the other end is refused, on Windows and macOS
`src/laser_show/idn/host.clj:41-43`. *Ran* (the pure rule), *Read* (JDK and xnu).

- `ends-network?` skips /31 and /32, but the second arm refuses any address in the interface's `:broadcasts` that isn't the computer's own.
- The JDK reports a broadcast address for a /31: on Windows for every prefix (`windows/native/libnet/NetworkInterface.c:241`, address OR NOT mask), on macOS whatever the kernel holds (`unix/.../NetworkInterface.c:1707`), and xnu computes one for a /31 too (`bsd/netinet/in.c:1781`).
- So with this computer at `10.0.4.8/31`, the laser at `10.0.4.9` is refused when typed and at open:
  `(typed-refusal "10.0.4.9" [{:up? true :broadcasts ["10.0.4.9"] :networks [{:address "10.0.4.8" :prefix 31}]}])` gives `{:kind :broadcast …}`.
- Linux isn't affected: the kernel sets no broadcast address for a /31 (`devinet.c:1224`, `fib_frontend.c:1190`).
- `host_test.clj:25` says both ends of a /31 are allowed, but passes `nil` for the broadcast address, which Windows and macOS don't.

**Why it matters:** an honest unicast host goes dark, against the contract. A /31 to a laser is rare, so this isn't a blocker.

**Fix:** ignore a reported broadcast address that lies in one of the interface's own /31 or /32 networks. Give the /31 row of `directed-broadcast-test` its real broadcast address (`10.0.4.9`); it fails today.

**What stays on macOS:** the OS refuses both ends of a /31 while `SO_BROADCAST` is off (`in_broadcast`, `in.c:1857-1890`, exempts only /32). Read, not run. Turning the option on for that case would weaken the OS net, so say it in `docs/OUTPUT_DRIVERS.md` instead: use a /30 there.

### H2. nit: "`0.0.0.0` reaches this computer only" is not true on macOS
`as-built-w3-hosts.md`, "Considered and ruled out". *Ran*: with the driver's socket, `0.0.0.0` and `::` give `NoRouteToHostException`, and nothing arrives. It is safe either way: the laser is dark with an error. On Linux it is this computer (*Read*). Correct the sentence.

### H3. nit: a point-to-point link is treated as if it had a broadcast address
`host.clj:28-35`. *Read*. A VPN that reports `192.168.1.50/24` on a point-to-point interface makes `192.168.1.0` refused, though on a remote `192.168.0.0/23` that is a unit's address and the link has no broadcast. The interface data doesn't carry point-to-point, so the rule can't tell. A usual VPN (/32, as this machine's `utun7`) is fine. Very rare: a line in the contract is enough, or add `:point-to-point?` to `output/networks.clj`.

### H4. nit: a socket leaks if `.setBroadcast` throws
`driver.clj:112-119`. *Read*. `unicast-socket` runs before `open`'s `try`, and the open is retried every second. Practically never; moving `.setBroadcast` inside the `try` closes it.

## Checked, and right

| Path | Result |
|---|---|
| Every IDN send of a stream packet | Only `send-frame!` and `send-close-pair!` (`driver.clj:155,179,180`), both on the socket with `SO_BROADCAST` off. *Read* |
| Open, first frame | The checked `InetAddress` object is the one sent to: no second look-up. *Read* |
| After an error | `on-error` clears the address, the `[]` looks it up and checks it. A different address is always checked; the same one after 1 s. A refusal in recovery reaches `recover!`'s second catch, so the engine reopens. *Read* |
| A network joined with no error since | No look-up happens, so only the OS stops it. See `SO_BROADCAST` below. *Read* |
| Close pair | Goes to the last address a frame was sent to. A session with no frame sends none. If that address has since become a broadcast one, the OS refuses the pair as well. *Read* |
| Stop during a slow look-up | The late session is closed unsent. *Read* |
| Spellings | `010.000.000.255`, `10.255`, `10.0.255`, `167772415`, `::ffff:10.0.0.255`, `::ffff:0a00:00ff`, `4294967295`, `ff02::1%lo0`: refused typed and at open. Hex and octal forms, `[10.0.0.255]`, `…/24` and `…:7255` don't resolve. No odd text made `typed-refusal` throw. *Ran* |
| Text the OS parses but the typed check doesn't (`4294967296` gives `0.0.0.0`) | Checked at open, on the resolved address. *Ran* |
| `127.255.255.255`, `127.0.0.0`, `broadcasthost` | Refused at open. `127.0.0.1` and `localhost` are sent to. *Ran* |
| Overlapping networks | A /24 inside a /16: `10.0.0.255` is refused. Right, since the narrower route wins. A wide network's last address inside a narrower one of /30 or wider is that one's last too. *Ran*, *Read* |
| /32 VPN | Own address reported as broadcast (Windows): allowed. The peer is allowed. *Ran* |
| `x.x.x.255` or `x.x.x.0` inside a wider network, `169.254.x.255` | Allowed. *Read* |
| Interface down or unplugged at the check | Not counted, so accepted; the OS refuses once it is up. *Read* |
| `InetAddress/ofLiteral` | Needs JDK 22; CI and the release use 25. *Read* |
| Cost of the interface list | About 3 ms here, at open and at most once a second per failing laser, before the `[]`. Not timed on Windows. *Ran* |

**`SO_BROADCAST` off**
- **Linux:** `udp_sendmsg` returns `EACCES` for a broadcast route (`udp.c:1470`), looked up at each send, so a network joined later is covered. *Read*. A network's first address is unicast there since the kernel stopped adding its broadcast route: with an unreadable list it goes out as an ordinary unicast, not to everyone.
- **Windows:** Microsoft documents `WSAEACCES` for `sendto` to a broadcast address without the option. The JDK gives "Permission denied", and `words.clj` handles it as a `SocketException` too. *Read*; H1's manual step is still needed, since it is the only guard for a network joined later.

## Outside D10, as the lane says
- LSPS still accepts a broadcast host (`output/lsps.clj:127-131`) and sends lit frames to it. Several bridges listening on that port would each draw them. The owner's question covered IDN only: worth asking.
- The address check still sends one Hello scan request to a refused host. No stream packet, no light.
