# Integration ritual (T7)

**Status:** Draft (WIP: evidence gathered, prototype next)   **Last verified against:** `6cc63379` (master)

## Evidence so far (WIP notes)
- 294 `git merge` calls in 44 sessions (243 in top-level integrator sessions); 188 `--no-ff`; 26 merges of master into a branch. 33 first-parent merges landed on master since 11-11, 16 since 11-28.
- dup_defs.py: 31 runs (ses_df53eba97ffe, ses_df310d92bffe, 11-23..11-26), 0 hits. kondo catches the one real collision (triggers_test `note`, merge 2a859196): arity errors at the old config, `:redefined-var` error since b20ddeda (12-01).
- `fin-*` logs: one session (ses_dcc0dcce2ffe, 12-02): kondo 11 s, reflection 8 s, unit 168 s, 3 dev-mode steps 72 s, integration 2 s, walk200 646 s, UI cut off by the owner ("let's just merge our changes since we checked locally").
- Failed master pushes: 4 of 84; `$M:refs/heads/master` read by zsh as the `:r` modifier (ses_ded66f44fffe 11-25), `git merge -F -` (2×, 12-04, ses_dc59d6c3fffe, ses_dc0d00f93ffe).
- Red push runs on master: 18 of 44 recent; 5 integration landings since 11-25 went red on CI, 3 Linux/Windows only.
