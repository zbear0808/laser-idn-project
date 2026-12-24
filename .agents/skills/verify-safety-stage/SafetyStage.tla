---- MODULE SafetyStage ----
EXTENDS Naturals, Sequences, FiniteSets

CONSTANTS MaxTicks, MaxFrames, MaxEdits

Readables == {"nil", "default", "limit", "blocked"}
Zones == Readables \cup {"unknownKey", "malformed"}
Kinds == {"none", "known", "unknown", "throws", "unknownOff", "throwsOff", "lifts", "unreadable", "misshapen", "breaks"}
Chains == {<<a, b>> : a \in Kinds, b \in {"none", "known"}}
Draws == {"idle", "show", "chase", "showBad", "chaseBad", "pattern", "patternDark", "patternBadBrightness"}

Published(d) ==
    CASE d = "chase" -> {"show", "showNothing"}
      [] d = "chaseBad" -> {"showBad", "showNothing"}
      [] OTHER -> {d}
Slots == {1, 2}

ShowContent == {"c", "b", "o", "n"}
PatternContent == {"c", "b", "o", "n"}
SafetyLayer == {"e"}

Allowed(z) ==
    CASE z \in {"nil", "default"} -> {"c", "b", "o", "e"}
      [] z = "limit" -> {"c", "b", "e"}
      [] z = "blocked" -> {"c", "e"}
      [] OTHER -> {}

Readable(z) == z \in Readables

Parses(z) == z \in Readables

Area(z) ==
    CASE z \in {"limit", "unknownKey"} -> {"c", "b", "e"}
      [] z = "blocked" -> {"c", "e"}
      [] OTHER -> {"c", "b", "o", "e"}

Items(c) == {s \in Slots : c[s] # "none"}
UnknownOn(c) == \E s \in Slots : c[s] = "unknown"
ThrowsOn(c) == \E s \in Slots : c[s] = "throws"
KnownOn(c) == \E s \in Slots : c[s] = "known"
LiftsOn(c) == \E s \in Slots : c[s] = "lifts"
UnreadableOn(c) == \E s \in Slots : c[s] = "unreadable"
MisshapenOn(c) == \E s \in Slots : c[s] = "misshapen"
FailsOn(c) == UnreadableOn(c) \/ \E s \in Slots : c[s] = "breaks"

Id(k) == CASE k = "unknownOff" -> "unknown" [] k = "throwsOff" -> "throws" [] OTHER -> k
Key(s, k) == <<"effect", s, Id(k)>>

Calibrate(lit, c) ==
    IF Items(c) = {} \/ MisshapenOn(c) THEN lit
    ELSE IF UnknownOn(c) \/ FailsOn(c) THEN {}
    ELSE IF KnownOn(c) /\ "c" \in lit THEN (lit \ {"c"}) \cup {"o"}
    ELSE lit

Lifted(lit, c) ==
    IF LiftsOn(c) THEN Calibrate(lit, c) ELSE {}

HeldToCeiling(hot) == hot \cap {"n"}

ChainErrors(errors, c) ==
    IF MisshapenOn(c) THEN errors \ {<<"projEffects">>, <<"calibration">>} ELSE
    IF FailsOn(c) THEN errors \cup {<<"projEffects">>} ELSE
    LET e1 == errors \cup {Key(s, c[s]) : s \in {t \in Slots : c[t] = "unknown"}}
        e2 == IF UnknownOn(c) THEN e1
              ELSE IF ThrowsOn(c)
                   THEN (e1 \ {Key(s, c[s]) : s \in {t \in Slots : c[t] = "known"}})
                          \cup {Key(s, c[s]) : s \in {t \in Slots : c[t] = "throws"}}
                   ELSE e1 \ {Key(s, c[s]) : s \in {t \in Slots : c[t] \in {"known", "throws"}}}
        unknown == {s \in Items(c) : c[s] = "unknown" /\ Key(s, c[s]) \in e2}
        skipped == {s \in Items(c) : c[s] \in {"known", "throws"} /\ Key(s, c[s]) \in e2}
        e3 == IF unknown # {} THEN e2 \cup {<<"projEffects">>} ELSE e2 \ {<<"projEffects">>}
    IN IF skipped # {} THEN e3 \cup {<<"calibration">>} ELSE e3 \ {<<"calibration">>}

Clip(lit, z) ==
    IF z \in {"nil", "default"} THEN lit ELSE lit \cap Area(z)

ConfigErrors(z, c) ==
    (IF Parses(z) THEN {} ELSE {<<"safety">>}) \cup (IF UnknownOn(c) \/ UnreadableOn(c) THEN {<<"projEffects">>} ELSE {})

Status(errors, z, c) ==
    IF (errors \cup ConfigErrors(z, c)) \cap {<<"safety">>, <<"projEffects">>} # {} THEN "error" ELSE "ok"

NoSnap == [zone |-> "nil", chain |-> <<"none", "none">>, draw |-> "none"]
NoFrame0 == [lit |-> {}, hot |-> {}, trail |-> <<>>, snap |-> NoSnap, cause |-> "none", from |-> NoSnap]

Drawn(s) == s.draw \in {"show", "showBad", "pattern", "patternBadBrightness"}

Cause(s) ==
    /\ Drawn(s)
    /\ \/ ~Readable(s.zone)
       \/ UnknownOn(s.chain)
       \/ FailsOn(s.chain)
       \/ s.draw \in {"patternBadBrightness", "showBad"}

VARIABLES zone, chain, draw, edits, latest, ticks, pc, snap, frame, wire, errors, sent

vars == <<zone, chain, draw, edits, latest, ticks, pc, snap, frame, wire, errors, sent>>

Init ==
    /\ zone \in Zones
    /\ chain \in Chains
    /\ draw \in Draws
    /\ edits = 0
    /\ latest = NoSnap
    /\ ticks = 0
    /\ pc = "provider"
    /\ snap = NoSnap
    /\ frame = NoFrame0
    /\ wire = NoFrame0
    /\ errors = {}
    /\ sent = 0

Engine == <<pc, snap, frame, wire, errors, sent>>
AppState == <<zone, chain, draw, edits>>

EditZone ==
    /\ edits < MaxEdits
    /\ \E z \in Zones \ {zone} : zone' = z
    /\ edits' = edits + 1
    /\ UNCHANGED <<chain, draw, latest, ticks>>
    /\ UNCHANGED Engine

EditChain ==
    /\ edits < MaxEdits
    /\ \E c \in Chains \ {chain} : chain' = c
    /\ edits' = edits + 1
    /\ UNCHANGED <<zone, draw, latest, ticks>>
    /\ UNCHANGED Engine

EditDraw ==
    /\ edits < MaxEdits
    /\ \E d \in Draws \ {draw} : draw' = d
    /\ edits' = edits + 1
    /\ UNCHANGED <<zone, chain, latest, ticks>>
    /\ UNCHANGED Engine

Tick ==
    /\ ticks < MaxTicks
    /\ \E d \in Published(draw) : latest' = [zone |-> zone, chain |-> chain, draw |-> d]
    /\ ticks' = ticks + 1
    /\ UNCHANGED AppState
    /\ UNCHANGED Engine

ReadLatest ==
    /\ pc = "provider"
    /\ sent < MaxFrames
    /\ snap' = latest
    /\ pc' = "projector-frame"
    /\ UNCHANGED <<frame, wire, errors, sent>>
    /\ UNCHANGED AppState
    /\ UNCHANGED <<latest, ticks>>

Made(lit, hot, trail, cause) == [lit |-> lit, hot |-> hot, trail |-> trail, snap |-> snap, cause |-> cause, from |-> snap]

Computed(f, e) ==
    /\ frame' = f
    /\ errors' = e
    /\ pc' = "send"
    /\ UNCHANGED <<snap, wire, sent>>
    /\ UNCHANGED AppState
    /\ UNCHANGED <<latest, ticks>>

Undrawn == {<<"safety">>, <<"projEffects">>, <<"calibration">>}

NoFrame ==
    /\ pc = "projector-frame"
    /\ snap.draw \in {"none", "idle"}
    /\ Computed(Made({}, {}, <<>>, "none"), errors \ Undrawn)

ComposedNothing ==
    /\ pc = "projector-frame"
    /\ snap.draw = "showNothing"
    /\ Computed([Made({}, {}, <<>>, wire.cause) EXCEPT !.from = wire.from], errors)

PatternDark ==
    /\ pc = "projector-frame"
    /\ snap # NoSnap
    /\ snap.draw = "patternDark"
    /\ Computed(Made({}, {}, <<>>, "none"), errors \ Undrawn)

ZoneUnreadable ==
    /\ pc = "projector-frame"
    /\ snap # NoSnap
    /\ snap.draw \in {"show", "showBad", "pattern", "patternBadBrightness"}
    /\ ~Parses(snap.zone)
    /\ Computed(Made({}, {}, <<"guard-dark">>, "zone"), errors \cup {<<"safety">>})

PatternThrows ==
    /\ pc = "projector-frame"
    /\ snap # NoSnap
    /\ snap.draw = "patternBadBrightness"
    /\ Parses(snap.zone)
    /\ Computed(Made({}, {}, <<"guard-dark">>, "brightness"), errors \cup {<<"safety">>})

CauseOf(c) == IF UnknownOn(c) THEN "unknown" ELSE IF FailsOn(c) THEN "chain" ELSE "none"

ShowThroughSafety ==
    /\ pc = "projector-frame"
    /\ snap # NoSnap
    /\ snap.draw = "show" \/ (snap.draw = "showBad" /\ FailsOn(snap.chain))
    /\ Parses(snap.zone)
    /\ Computed(Made(Clip(Calibrate(ShowContent, snap.chain), snap.zone),
                     Clip(Calibrate(ShowContent, snap.chain), snap.zone),
                     <<"calibrate", "fill", "safety">>, CauseOf(snap.chain)),
                ChainErrors(errors, snap.chain) \ {<<"safety">>})

ShowSafetyThrows ==
    /\ pc = "projector-frame"
    /\ snap # NoSnap
    /\ snap.draw = "showBad"
    /\ ~FailsOn(snap.chain)
    /\ Parses(snap.zone)
    /\ Computed(Made({}, {}, <<"calibrate", "guard-dark">>, "safety"),
                ChainErrors(errors, snap.chain) \cup {<<"safety">>})

PatternThroughSafety ==
    /\ pc = "projector-frame"
    /\ snap # NoSnap
    /\ snap.draw = "pattern"
    /\ Parses(snap.zone)
    /\ Computed(Made(IF UnknownOn(snap.chain) \/ FailsOn(snap.chain) THEN {}
                     ELSE Clip(Calibrate(PatternContent, snap.chain) \cup SafetyLayer, snap.zone),
                     Clip(HeldToCeiling(Lifted(PatternContent, snap.chain)), snap.zone),
                     <<"calibrate", "hold", "safety-layer", "fill", "safety">>, CauseOf(snap.chain)),
                ChainErrors(errors, snap.chain) \ {<<"safety">>})

SendSanitized ==
    /\ pc = "send"
    /\ wire' = [frame EXCEPT !.lit = frame.lit \ {"n"}, !.hot = frame.hot \ {"n"}, !.trail = Append(frame.trail, "sanitize")]
    /\ sent' = sent + 1
    /\ pc' = "provider"
    /\ snap' = NoSnap
    /\ frame' = NoFrame0
    /\ UNCHANGED errors
    /\ UNCHANGED AppState
    /\ UNCHANGED <<latest, ticks>>

Next ==
    \/ EditZone \/ EditChain \/ EditDraw \/ Tick
    \/ ReadLatest
    \/ NoFrame \/ ComposedNothing \/ PatternDark \/ ZoneUnreadable \/ PatternThrows
    \/ ShowThroughSafety \/ ShowSafetyThrows \/ PatternThroughSafety
    \/ SendSanitized

Spec == Init /\ [][Next]_vars

Between == pc = "provider" /\ sent > 0

LitOnlyInsideZone ==
    sent > 0 /\ wire.lit # {} =>
        /\ wire.snap # NoSnap
        /\ Readable(wire.snap.zone)
        /\ wire.lit \subseteq Allowed(wire.snap.zone)

DarkWhenZoneUnreadable ==
    sent > 0 /\ ~Readable(wire.snap.zone) => wire.lit = {}

DarkWhenCalibrationUnknown ==
    sent > 0 /\ UnknownOn(wire.snap.chain) => wire.lit = {}

ShowDarkWhenCalibrationUnknown ==
    sent > 0 /\ wire.snap.draw = "show" /\ UnknownOn(wire.snap.chain)
        => wire.lit = {}

DarkWhenCalibrationFails ==
    sent > 0 /\ FailsOn(wire.snap.chain) => wire.lit = {}

DarkWhenOneEffectFails ==
    sent > 0 /\ ThrowsOn(wire.snap.chain) => wire.lit = {}

DarkWhenCalibrationMisshapen ==
    sent > 0 /\ MisshapenOn(wire.snap.chain) => wire.lit = {}

PatternWithinCeiling ==
    sent > 0 /\ wire.snap.draw = "pattern" => wire.hot = {}

SafetyLastThenSanitized ==
    sent > 0 =>
        /\ Len(wire.trail) > 0
        /\ wire.trail[Len(wire.trail)] = "sanitize"
        /\ wire.lit # {} => Len(wire.trail) > 1 /\ wire.trail[Len(wire.trail) - 1] = "safety"

ErrorWhenForcedDark ==
    Between /\ wire.cause # "none" => Status(errors, zone, chain) = "error"

SettingsCause(z, c) == ~Readable(z) \/ UnknownOn(c) \/ UnreadableOn(c)

OkOnlyWithoutCause ==
    Between /\ Status(errors, zone, chain) = "ok" => ~SettingsCause(zone, chain) /\ wire.cause = "none"

ErrorOnlyWithCause ==
    Between /\ Status(errors, zone, chain) = "error" => SettingsCause(zone, chain) \/ Cause(wire.from)
====
