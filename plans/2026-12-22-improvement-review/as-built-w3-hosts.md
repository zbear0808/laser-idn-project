# As built: hosts lane, wave 3 (D10, 04 #5, M3 step 2)

## The contract

An IDN laser is sent to one unit's own address. `10.0.0.176/24` is this computer's network in the examples.

| Host | Typed | At open, and at each later look-up |
|---|---|---|
| `10.0.0.5`, `127.0.0.1`, `::1`, `fe80::1`, `localhost`, `truss.local` | stored | sent to |
| `255.255.255.255`, `4294967295`, `::ffff:255.255.255.255` | refused | refused: limited broadcast |
| `10.0.0.255`, `10.0.0.0` (the old form) | refused when the newest interface list the app has read holds that network | refused: directed broadcast |
| `224.0.0.1`, `239.255.0.1`, `ff02::1` | refused | refused: multicast |
| a name that resolves to one of those | stored: a handler looks no name up | refused |
| `192.168.7.255`, on no network of this computer | stored | sent to: only that network's router knows what it is |
| an interface list that can't be read | limited and multicast refused | limited and multicast refused; the OS refuses the rest |

- **Refused, typed:** the old host stays (Add Manual adds nothing), and a notice says why.
- **Refused, at open:** no packet goes out, the laser's status is an error with a sentence, and the open is tried again every `REOPEN_MS`.
- **Rig files, a show's rig copy, a paste and a scan** keep the host as it came. The open refuses it.
