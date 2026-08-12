# Plan: Sigstore release-pipeline hardening (all risquanter publishers)

Status: all decisions locked. 1A, 3A, 4B, 5 = remove fake + add SLSA to all
three, 6A, 7B, 9 = signed tags + enforced commit signing. Decision 2 was
reversed after deeper analysis — producer-side GPG verification is dropped — and
Decision 8 (where the verify key lives) is moot as a result. A deep security
review (2026-08-12) surfaced additional findings — see "Security review
findings". The workflow edits for Decisions 1A, 3, 4B, 5/7B, 6A, 9 and
Finding 1 are applied in all three repositories' working trees (uncommitted);
each repo's test suite is green, except metalog's `-Psign` signing tier, which
needs the org GPG secret and is not runnable locally. The maintainer-only items
(branch protection requiring signed commits, org-secret scoping) are not yet
done. This one document covers all three publishing repositories; it lives here
in hdr-rng.

## Plain-language background

When any of these projects publishes a build to Maven Central (the public place
Java and Scala libraries are downloaded from), it attaches proof of where the
build came from, so that downstream projects can refuse anything that is not
genuinely ours. Two kinds of proof are attached to every file:

- A **Sigstore bundle** (a file ending in `.sigstore.json`): modern proof that
  records *which* GitHub workflow, in *which* repository, on *which* branch,
  produced and signed the file — using a short-lived certificate instead of a
  long-lived secret key.
- A **GPG signature** (a file ending in `.asc`): older-style proof made with a
  long-lived key. Maven Central requires it.

The **certificate identity** is the text string inside the Sigstore bundle that
names the source. For hdr-rng it is:

```
https://github.com/risquanter/hdr-rng/.github/workflows/ci-build.yml@refs/heads/main
```

**register** is the downstream project that uses these libraries. Before it
trusts a new version, it checks that identity string exactly. If our signing
ever changes what that string says, register stops accepting the release. So
these repositories are the start of the trust chain: what their CI signs is
what register accepts.

## Scope: the three repositories

| Repository | Language / build tool | Publishes | Note |
|---|---|---|---|
| **hdr-rng** | Scala / sbt | `hdr-rng` (JVM `_3` + Scala.js `_sjs1_3`) | this repo |
| **vague-quantifier-logic** | Scala / sbt | `vql-engine` (JVM `_3` + Scala.js `_sjs1_3`) | depends on hdr-rng; also a producer |
| **metalog-distribution** | Java / Maven | `metalog-distribution` | different build tool and signing shape |

Verified facts that shape this plan:

- **The two Scala pipelines are the same pipeline.** `ci-build.yml` and
  `pr-build.yml` are byte-for-byte identical between hdr-rng and
  vague-quantifier-logic; `release.yml` differs on exactly one line (the
  artifact name `hdr-rng` vs `vql-engine`). So every Scala-scope decision is
  decided once and applied to both, changing only that one parameter.
- **The Java pipeline deviates structurally**, not just by build tool. Its
  signing is split between a Maven plugin (which makes the real signatures
  register uses) and a separate workflow step that produces extra "provenance"
  files nobody consumes; and it copies the pom's signature only if it happens
  to exist. Both points are metalog-only.

## Verified current state

Checked against the workflows and build files on 2026-08-12.

- All three sign on push to `main` and produce `.sigstore.json` + `.asc` for the
  published files; all three verify Sigstore signatures at release time before
  upload; all three gate release behind a time-based one-time code (TOTP).
- The two Scala repos sign every jar and pom in one loop with no per-file
  guard. metalog builds the upload folder by hand and copies the pom's
  signature under an "only if it exists" condition.
- metalog's real `.sigstore.json` files come from its Maven signing plugin. Its
  workflow `cosign` step signs a *separate copy* and produces `.bundle`,
  `.sig`, `.cert`, and canned "attestation" files that go into a
  `provenance.tgz` the release job never downloads.

## Gaps found (confirmed against code)

1. **The release-time identity check is too loose (all three repos).**
   `release.yml` checks each file's source using a text pattern (a "regular
   expression") that is not locked to the start and end of the string and does
   not escape its dots. So it can accept a source it should reject — for
   example a build from a branch named `main-backup`, whose identity ends in
   `...@refs/heads/main-backup`, would still match the pattern here, even though
   register (which checks the exact string) would reject it. Our own gate is
   looser than the consumer's.
2. **The identity-breaker list is incomplete (all three repos).** The written
   list of "changes that break register's check" omits two easy accidents:
   changing the event that triggers the signing build (from a push to `main`
   to a tag or manual run changes the identity), and renaming or transferring
   the repository (the identity contains the repo owner and name).
3. **The producers do not guarantee a complete upload.**
   - Scala repos: the signing step signs whatever files exist. If a future
     change stopped producing one (say the pom), the build would still pass and
     ship an incomplete set; only register/Maven Central would notice later.
   - metalog: the pom's signature is copied only "if it exists," so a missing
     pom signature ships a green build with an unsigned pom.
4. **metalog's extra provenance step signs nothing useful.** The `provenance.tgz`
   files are never consumed, and one of them signs a fixed, meaningless line of
   text — so it looks like proof of how the build ran but proves nothing.

## Single-answer changes (will be applied; not up for decision)

- Add "changing the build's trigger event" and "renaming or transferring the
  repository" to the identity-breaker list in every repo's document.
- Move point-in-time observations (dates, specific versions verified on Maven
  Central) into a clearly labelled "Last audited" footnote, so a stale snapshot
  is not read as always-current.
- The action-pinning work (Decision 3) covers `release.yml`'s actions too, not
  only `ci-build.yml`'s.

---

## Open decisions

All decisions below are locked; each keeps its option analysis and a **Decided**
line. Decision 2 is reversed (producer-side GPG verification dropped); Decision 8
is moot as a consequence; Decision 9 (source-integrity chain) replaces the
GPG-verification effort.

### Decision 1 (all three repos) — How strictly should the release step check who signed each file?

**What this is about.** When we publish, a step re-checks each file's Sigstore
bundle to confirm our own CI signed it. Today that check uses a loose text
pattern that can match more than intended (gap 1).

**Example of the problem.** Someone creates a branch `main-backup` and a build
runs from it. The signature's source text ends in `...@refs/heads/main-backup`.
Our loose pattern looks for `...@refs/heads/main` *anywhere* in the text, so it
says "fine" — but register, checking the exact text, would reject that file.

**Options.**

- **A — Require the exact text.** Drop the pattern and match the full identity
  string exactly, the same way register does. Example: a build from
  `main-backup` fails here immediately, matching the consumer.
- **B — Keep the pattern but lock it down.** Anchor it to the start and end and
  escape the dots. Same strictness as A, keeps the pattern style if a future
  need for one appears. Cost: patterns are easy to get subtly wrong again.
- **C — Leave it.** A wrongly-sourced file can pass our gate and is caught only
  later by register.

**My recommendation: A.** Exact matching is the simplest, is the hardest to get
wrong, and makes our gate behave identically to the consumer that depends on it.

**Decided: A.** Context worth keeping: on every normal release the identity is
the same string and both the loose and the exact check accept it — they differ
only on an abnormal bundle. Sigstore is keyless (Fulcio issues a valid
certificate to any GitHub Actions workflow), so the identity string, not the
signature's validity, is what proves the file is ours. The loose pattern
already rejects other repositories (their identity does not contain our
owner/repo/workflow path); its real weakness is the unanchored branch suffix
(`...@refs/heads/main` also matches `main-backup`). Exact matching makes our
gate exactly as strict as register's, so a pass here reliably predicts register
will accept.

### Decision 2 (all three repos) — Should the release step actually check the GPG signature, or just say we rely on Sigstore?

**What this is about.** Every file has both a Sigstore bundle and an older GPG
signature. At release time we confirm the GPG file *exists* but never check that
it is *valid*.

**Example of the problem.** A future change signs with the wrong key. The file
`foo.jar.asc` still exists, our check says "present, good," and we upload.
Maven Central then rejects the whole release — later, and further from the
cause.

**Options.**

- **A — Verify the GPG signature** against our known public key before
  uploading. Example: a wrong-key signature fails in our own build, early,
  where it is easy to trace. Cost: provide the public key to CI and maintain one
  extra step.
- **B — Do not verify; state plainly that Sigstore is the real check** and GPG
  is present only because Maven Central asks for it. Example: nothing changes;
  the document stops implying a check that does not happen. Cost: a bad-but-
  present GPG file reaches Maven Central before failing.

**My recommendation: A**, though it is a judgment call. The check is cheap and
catches signing mistakes at the earliest point.

**Decided (reversed after deeper analysis): DROP producer-side GPG
verification.** The reversal reasoning:

- Producer-side `gpg --verify` gives consumers nothing — the `.asc` on Maven
  Central is byte-identical whether or not we verify it in CI. Verification is
  only an internal self-check we run on ourselves; no consumer observes it.
- Its one standalone value — catching a swapped `GPG_PRIVATE_KEY` even against
  keyserver poisoning — needs a committed fingerprint pin and still benefits
  only us, not any consumer. Maven Central's own keyserver validation already
  catches the gross cases.
- The consumer mode that actually matters, building from source, relies on the
  commit/tag signature (a separate chain), not the artifact `.asc`.

Resolution: keep producing the `.asc` (Maven Central requires it); Central's
keyserver validation is the effective GPG gate for the binary; add **no** verify
step. A short comment in `release.yml` states that Central is the effective GPG
control. This makes **Decision 8 moot** and **Finding 3 moot**. Source integrity
is handled by **Decision 9**. Sigstore remains the binary-authenticity control
for register (separate chain, unchanged).

### Decision 3 (all three repos) — Lock the third-party build tools to an exact version, and how do we keep them current?

**What this is about.** Our workflows use ready-made building blocks from other
people (for example "check out the code," "install cosign"). We ask for them by
a moving label like `v5`. Whoever controls that label can later point it at
different code — including harmful code — which our signing job would then run.
Pinning to an exact commit fingerprint (a long "SHA") removes that risk but
freezes the tool, so security fixes stop arriving unless something updates the
fingerprint.

**Example.** `actions/checkout@v5` (moving label) versus
`actions/checkout@<long-fingerprint> # v5` (frozen exact version).

**Options.**

- **A — Pin to the exact fingerprint and turn on Dependabot.** Dependabot is a
  GitHub robot that opens a small pull request when a new version appears,
  showing you the new fingerprint to approve. Example: when checkout v5.1 ships,
  you get a review-and-approve PR; nothing changes silently. Cost: a small
  config file and occasional PR reviews.
- **B — Pin to the exact fingerprint, update by hand.** Safe, but updates happen
  only when someone remembers, with no alert when a security fix ships.
- **C — Keep the moving labels.** No work; the risk stays.

**My recommendation: A.** It closes the risk and still lets updates flow, under
review.

**Decided: A.** Covers every action in every workflow of all three repos,
`release.yml` included.

### Decision 4 (Scala repos: hdr-rng + vague-quantifier-logic) — Should the build fail if an expected file is missing, or trust later checks to catch it?

**What this is about.** The Scala signing step signs "whatever files it finds."
If a change accidentally stopped producing one of the expected files, the build
would quietly sign what is left and still pass, shipping an incomplete set
(gap 3).

**What could actually go missing here.** `sbt publish` produces, per platform
variant (`_3` for JVM, `_sjs1_3` for Scala.js): main jar, sources jar, docs
(javadoc) jar, and pom. Realistically at risk:

1. **A whole platform variant.** A `build.sbt` change drops the JS platform, or
   stops aggregating/publishing it, so only `_3` ships and `_sjs1_3` silently
   vanishes. **Maven Central does not catch this** — a JVM-only upload is a
   valid release; Central has no idea the JS artifact was intended. Scala.js
   consumers (including vague-quantifier-logic, which depends on hdr-rng) then
   break. This is the dangerous case, because nothing downstream catches it.
2. **The sources or docs jar.** A scaladoc failure or a `publishArtifact :=
   false` drops one. **Central does catch this** — it rejects a release missing
   sources/javadoc.
3. **The pom.** Least likely; publish always emits it unless a subproject is
   excluded from publishing entirely.

**Options.**

- **A — Full check.** List every expected file — pom + main + sources + docs
  jar, for both variants — and fail if any is missing. Cost: the list tracks the
  module layout, and most of it (sources/docs) Central already enforces.
- **B — Variant-set check.** Assert both `_3` and `_sjs1_3` directories exist,
  each with its pom and main jar. Example: a build that dropped the JS variant
  fails here — the exact case Central misses — while sources/docs stay Central's
  job. Cost: does not catch a missing sources/docs jar locally (Central does).
- **C — Leave it.** Rely on downstream. Note Central does **not** catch a
  dropped variant.

**My recommendation: B (variant-set check).** It guards the one failure nothing
downstream catches (a dropped platform variant) without duplicating the
sources/docs checks Central already runs.

**Decided: B (variant-set check).** Same edit in both Scala repos. Because
Decision 7 ships provenance files to Central, this check also expects the
provenance file per variant.

### Decision 5 (all three repos; the cleanup is metalog-only) — Remove the fake provenance and add real SLSA build provenance

**What this is about.** metalog's build has a second signing step that makes
"provenance" files (meant to record how the build ran). Nobody downloads or
checks them, and one signs a fixed, meaningless line of text. The real
signatures register uses come from a different part of the build (the Maven
plugin), so this step is unused clutter that can mislead someone into trusting
it (gap 4).

**Example of the problem.** A reviewer sees `foo.jar.attest.bundle`, assumes
metalog has verified build provenance, and relies on it — but it is a signature
over a canned line of JSON and means nothing.

**Options.**

- **A — Remove the extra step** (and the tool install that exists only to serve
  it). Example: the workflow loses the unused, misleading path; nothing
  downstream notices, because register uses the plugin's real signatures. This
  also removes the only reason metalog installs cosign in its build job.
- **B — Replace it with genuine build provenance** (a standard GitHub feature
  that records the real build details tied to each file's fingerprint).
  Example: the provenance becomes real and checkable — but only helps if a
  consumer actually checks it, and none does today. Cost: more moving parts to
  maintain.

**My recommendation: A**, unless you have a concrete near-term consumer that
will verify provenance. Real provenance can be added later as its own task if
that consumer appears.

**Rekor vs provenance (clarification).** These are different things. Rekor is
Sigstore's public transparency log — a record that a signing happened — and
every `cosign sign-blob` already uploads to it, with the proof embedded in the
`.sigstore.json` bundle. All three repos already have Rekor coverage on their
real artifacts. metalog's fake `.attest.bundle` is not Rekor; removing it
(option A) does not reduce transparency-log coverage at all. Build provenance
(SLSA) is a separate signed statement about *how* the build ran. Verifying it in
register would be near-redundant for a first-party chain: register already pins
our exact workflow identity through the Sigstore check, which already proves the
file was built by our workflow. Provenance mainly helps a consumer verifying a
*third-party* build without trusting the publisher — not register's situation.

**Decided: remove the fake and add real SLSA provenance — for all three repos.**
The premise is that every published library has external consumers, not only
register, so real, verifiable build provenance is worth having across hdr-rng,
vague-quantifier-logic, and metalog. Scope:

- metalog: delete the unused fake path (the `out/` cosign step, the
  `.attest.bundle`/`.sig`/`.cert` extraction, `provenance.tgz`). This also
  removes metalog's only need for the cosign CLI, since its real
  `.sigstore.json` comes from the Maven plugin.
- all three: add `actions/attest-build-provenance` over the published jars,
  signed with the workflow's OIDC identity.

Constraints and implications:

- **Additive.** The existing `.sigstore.json` signature register verifies is
  unchanged; provenance sits alongside it. Each artifact then carries `.asc`
  (GPG, Central-required), `.sigstore.json` (register's identity check), and the
  SLSA provenance (new, for external consumers).
- New workflow permission `attestations: write` is required in each repo.
- The identity-stability breakers (Decision 1: workflow move, branch, trigger
  event, repo rename) now also govern the provenance attestation's identity.
- How external consumers obtain and verify the provenance is resolved in
  Decision 7 (the provenance file ships to Maven Central next to each jar).

### Decision 6 (Java repo: metalog) — Make the build fail if the pom signature is missing, or leave it?

**What this is about.** In metalog, the pom's signature is copied into the
upload only "if it happens to exist." If signing ever stopped producing it, the
build would skip it silently and still pass, shipping an unsigned pom. The jars
do not have this loophole; only the pom does (gap 3).

**Example of the problem.** The signing plugin is misconfigured and stops
signing the pom. Today: green build, unsigned pom uploaded, problem surfaces
later in register.

**Options.**

- **A — Remove the "if it exists" condition** so a missing pom signature fails
  the build immediately, in metalog itself. Example: the misconfiguration above
  fails the build that caused it, not a downstream repo. Cost: none meaningful —
  the file is always expected to exist.
- **B — Leave it** and rely on register's check downstream. Example: the broken
  build stays green; the failure appears in another repository, harder to trace.

**My recommendation: A.** It is a one-line change and makes the "we fail closed"
claim true where the problem starts.

**Decided: A.**

### Decision 7 (all three repos) — How do external consumers obtain and verify the provenance?

**What this is about.** Decision 5 adds real SLSA provenance so external
consumers can check how a release was built. That only works if they can fetch
and verify it. `actions/attest-build-provenance` stores the attestation in
GitHub's attestation store by default — which is not the place consumers
download the artifact from (Maven Central). So the delivery path is a real
choice.

**Options.**

- **A — GitHub attestation store only.** The provenance stays attached to the
  repository on GitHub. Example: a consumer runs `gh attestation verify
  hdr-rng_3-0.1.0.jar --repo risquanter/hdr-rng` and GitHub confirms it. Cost:
  the consumer must know the exact source repo and make an online call to GitHub
  with GitHub tooling; the provenance does not travel with the artifact.
- **B — Ship the provenance file to Maven Central next to each jar.** The same
  way `.sigstore.json` already reaches register. Example: a consumer downloads
  the jar and its provenance file from Central together and verifies offline
  with cosign against our pinned identity — everything needed to verify a
  release sits next to it on Central. Cost: one more file per artifact in the
  Central bundle, so Decision 4's completeness check and the coverage contract
  must include it; "provenance next to the jar" is our convention, not a Central
  standard, so consumers must be told how to verify it.
- **C — Both.** Example: GitHub-native consumers use `gh attestation verify`;
  Central-only consumers use the shipped file. Cost: two paths to keep working
  and document.

**My recommendation: B.** It matches how our existing Sigstore verification
already reaches consumers — files next to the artifact on Central — so
provenance stays offline-verifiable and travels with the release rather than
assuming every consumer queries GitHub. A is less work but breaks the
"verify from Central" model register already established; C is B plus an extra
path to maintain.

**Decided: B.** The provenance file ships to Maven Central next to each jar, and
Decision 4's variant-set check is extended to expect it per variant.

### Decision 8 (all three repos) — Where does the GPG public key live for `gpg --verify`?

**What this is about.** Decision 2 needs the signer's public key present in the
release job. The key is public, so this is not about secrecy — it is about who
can change the trusted key, how visibly, and at what operational cost. One
bounding fact: swapping the public key does not by itself let a forged artifact
through, because a forged jar still fails the primary Sigstore identity check; a
key swap only removes Decision 2's early-detection benefit or accompanies a
push-to-main / org-admin compromise that could already edit the verify step. So
no option is high-severity; the choice turns on auditability, consistency with
the codified posture, and operations.

- **A — commit the armored public key into each repo** (`.github/gpg-public-key.asc`).
  Guarded by the same controls as `release.yml` (PR review, branch protection,
  git history); offline and deterministic; conforms to register `ADR-023 §2`
  (public trust material may be committed) and the register plan's
  "deterministic and offline-capable" ruling. Cost: three copies that can drift
  at rotation, but a stale copy fails loudly and safely at the verify step.
- **B — org-level non-secret GitHub Actions variable.** One-place rotation, no
  drift. But a key change appears in no repo, no PR, no diff — only the org
  audit log; the trusted key is invisible to code review.
- **C — fetch from a public keyserver at verify time.** The fingerprint pin
  still lives in the repo, so C keeps A's rotation cost, adds a release-time
  availability failure mode, and contradicts the deterministic-offline ruling.

The deep review (2026-08-12) recommended Option A. That recommendation is now
moot.

**Decided: MOOT — superseded by the Decision 2 reversal.** With producer-side
GPG verification dropped, the release job needs no verify key, so there is no
key location to choose. Optionally a `KEYS` file with the public key may be
committed as a convenience for consumers who want it, but that is
trust-on-first-use, not a control, and is not required. The security review's
analysis of A vs B vs C stands recorded above for the reasoning it produced.

### Decision 9 (all three repos) — Source-integrity trust chain: signed tags and enforced commit signing

**What this is about.** The consumer mode GPG can serve on its own — without
leaning on Sigstore — is the source-builder: someone who clones the repo and
builds from the git tree instead of downloading the published jar. Their
authenticity anchor is the commit, and the release tag, being GPG-signed by the
maintainer. This is where the effort freed by dropping producer-side artifact
verification (Decision 2) is spent, because a real consumer benefits.

**Decided (locked); implementation details revised 2026-08-12 after inspecting
the actual signing setup:**

- **Root of trust = the maintainer's commit/tag signing key, which is a
  hardware-backed SSH key** (`id_ed25519_sk_debian`), verified via an
  `allowed_signers` file — **not GPG.** GPG is used only for the artifact `.asc`;
  the two are entirely separate mechanisms.
- **Sign release tags locally with the hardware key (Option A, locked
  2026-08-12).** The maintainer's hardware SSH key is not on the runner, and a
  CI-held key would sit in the same compromise domain as the Sigstore signer —
  adding nothing over the bundle. So CI stops creating the tag; the maintainer
  creates the signed tag locally. Release flow becomes:
  1. Maintainer runs `git tag -s vX.Y.Z <commit>` (hardware-key touch) and
     `git push origin vX.Y.Z`, where `<commit>` is the commit the ci-build run
     was built from.
  2. `release.yml` no longer runs `git tag -a`. Instead it: resolves the commit
     SHA behind the dispatched `run_id` (`gh run view`), asserts the pushed tag
     `v$VERSION` exists and points at that exact SHA, and verifies the tag
     signature with `git tag -v` against the committed `allowed_signers` file
     (`git config gpg.ssh.allowedSignersFile`). Any mismatch fails the release
     before upload.
  3. `gh release create v$VERSION --verify-tag` then anchors the GitHub release
     to the pre-existing signed tag.
  This makes the human-signed tag a precondition of publishing, and a full CI +
  org-secret compromise cannot forge it.
- **Enforce signed commits on `main`** via branch protection with SSH signature
  verification (add the SSH signing key to the GitHub account so commits show as
  Verified). **Active on all three (confirmed 2026-08-12):** hdr-rng and
  vague-quantifier-logic enforce it through an active repository ruleset named
  `main` whose rules include `required_signatures` (plus `pull_request`,
  `required_linear_history`, `non_fast_forward`, `deletion`);
  metalog-distribution enforces it through classic branch protection
  (`required_signatures: enabled`). Commits land on `main` under these rules, so
  the SSH signing key is registered on the account and commits verify.
- **Distribute the SSH commit-signing public key** so a source-builder can
  verify: via the `allowed_signers` file (committed or published) and/or
  GitHub's per-user signing keys endpoint (`https://github.com/<user>.keys`). **A
  GPG keyserver does not hold SSH keys** — keyserver/WKD publication applies only
  to the GPG artifact key, not the commit key.

**Honest scope.** This secures *source* integrity. It does not prove the
published binary was built from that source — only reproducible builds would;
binary authenticity remains Sigstore's job for register and Maven Central's
keyserver check for other binary consumers.

## Key inventory (resolved 2026-08-12, USB `MyUSB` checked)

Canonical artifact-signing key confirmed by the maintainer. Four GPG keys exist;
all but one are archived on the USB volume `MyUSB` (`gpg-backup-20260710/` plus
`OLD_`/`ci-bot-` files), inspected via public keys and `KEYID.txt` only:

- **Canonical artifact key: `0BCC447FF2426979`** (fpr
  `0F0D975BADB0C1F45F5424A20BCC447FF2426979`, uid Daniel Agota, created
  2026-07-10). The live CI-only signing key — its secret lives only in the org
  secret `GPG_PRIVATE_KEY` (confirmed **not** in the maintainer's local keyring),
  signed the published v0.1.0 `.asc`, and is on **keyserver.ubuntu.com** (why
  Maven Central accepts the releases). The person-name UID is only an identity
  label for the keyserver/Central check; the key has no personal use (the
  maintainer signs commits with SSH, not GPG). Full backup on USB: encrypted
  secret, revocation cert, public key, KEYID.txt. **Recoverable and revocable.**
  Not on keys.openpgp.org.
- **`0E5F7A898AFB1E39` — "Risquanter CI Bot <ci-bot@risquanter.com>", created
  2025-11-14.** A CI-labelled key with its own UID, on USB with secret subkey +
  two prepared revocations. **Not wired into CI** — the org secret holds `0BCC…`
  instead. It differs from `0BCC…` only in its UID label (role name vs person
  name); since `0BCC…` is already CI-only, `ci-bot` is not a security improvement
  over it. Not adopted (see Consequences).
- **`A95CEFC849A58D88` (fpr B3818096…49A58D88), created 2025-11-01** — on USB as
  `OLD_risquanter-49A58D88-*`, marked OLD, secret subkey present, a "compromised"
  revocation cert pre-generated. Superseded; **revocable at will**. On no
  keyserver.
- **`5F41FECB34E2B496` (fpr 773C0BEC…34E2B496), created 2025-10-24** —
  email-verified on keys.openpgp.org, **NOT on the USB**. Secret half is
  genuinely unaccounted (likely lost). Inert without its secret half; cannot be
  revoked if the secret is gone.
- **Commit/tag signing: hardware SSH key** (`id_ed25519_sk_debian`), via
  `allowed_signers` — a separate mechanism from all the above. An `OLD_`
  resident SSH public key is also archived on USB (superseded).

Consequences:

- No key needs publishing for Maven Central: `0BCC…` is already on
  keyserver.ubuntu.com. Optional redundancy: also publish `0BCC…` to
  keys.openpgp.org so a second keyserver can validate the `.asc`.
- **B381 (`49A58D88`) can be revoked now** — secret and a compromised-revocation
  cert are both on USB. **773C cannot** (no secret material found); it is inert
  and stays that way unless someone holds its lost secret.
- **Keep `0BCC…` as the artifact signer; do not adopt `ci-bot`.** `0BCC…` is
  already a CI-only key, so switching to `ci-bot` buys only a role-named UID
  while costing a keyserver publish, an org-secret swap, and a signer change on
  the next release's `.asc`. No security boundary is gained. `ci-bot` stays an
  unused archived key.

## Security review findings (deep review, 2026-08-12)

New findings beyond the already-ruled decisions; severities as set by the
review. Already-ruled items (loose identity regexp, tag-pinned actions, metalog
conditional pom copy, fake provenance) were not re-reported.

- **Finding 1 — SHOULD-FIX. Shell injection via `inputs.run_id`** in all three
  `release.yml` (hdr-rng/vql `:100-101`, metalog `:92-93`). The dispatch input
  is expanded verbatim into a `run:` script in the `sign-and-publish` job (which
  holds `GH_TOKEN` with `contents: write`). Gated behind TOTP, so not an
  outsider path. Fix: pass via `env:` and validate numeric. Not previously in
  this plan.
- **Finding 3 — MOOT (was SHOULD-FIX). ci-build signs with no fingerprint
  assertion** (`ci-build.yml:68`, metalog `:61`). This was the sign-time half of
  the producer GPG self-check dropped in the Decision 2 reversal; with no
  fingerprint-pinned verification anywhere in the pipeline, asserting it at sign
  time no longer fits a coherent control. Central's keyserver validation remains
  the GPG gate. Not actioned.
- **Finding 6 — SHOULD-FIX (needs org admin). Org-secret repo scoping.** If
  `GPG_PRIVATE_KEY`/`GPG_PASSPHRASE`/`TOTP_ORG`/portal tokens are available to
  all org repos rather than restricted to the three publishers, the least-
  reviewed org repo becomes a signing oracle. Cannot be read or changed with the
  current CLI token (scopes `repo`, `read:org`, `gist` — no `admin:org`); the
  org secrets API returns 403. Fix path: either the maintainer sets each secret's
  visibility to "Selected repositories" (hdr-rng, vague-quantifier-logic,
  metalog-distribution) in the org's Actions-secrets settings UI, or grants
  `admin:org` to the CLI token so this can be scripted. **Done 2026-08-12 —
  the maintainer scoped each org secret to the three publishers in the UI.**
- **Finding 2 — NOTE.** TOTP code is a `workflow_dispatch` input, readable and
  replayable within its 60-second window by someone with Actions read+write. No
  clean single fix; severity drops once Decision 1 and Finding 1 land.
- **Finding 4 — NOTE.** Private-key temp files in ci-build use fixed `/tmp`
  paths chmod'ed after creation; `shred` is unreliable on modern filesystems.
  Low impact on single-tenant runners. Fix: `umask 077` + `mktemp` under
  `GNUPGHOME`, or pipe the secret straight into gpg.
- **Finding 5 — NOTE.** The same `GPG_PASSPHRASE` decrypts the stored key blob
  and protects the subkey, so the outer encryption adds no real protection.
  Cosmetic.
- **Finding 7 — FIXED (register repo, 2026-08-12).** register's
  `PLAN-SIGSTORE-VERIFICATION.md §3.1` example pinned `.../release.yml@refs/tags/*`,
  but the libraries publish `.../ci-build.yml@refs/heads/main`; as written register
  would have rejected every genuine artifact. All three Maven subjects now pin
  `ci-build.yml@refs/heads/main`, with a comment stating the coordination rule if
  a library ever moves signing into a tagged release workflow.

Disposition: Finding 1 is folded into this workstream (SHOULD-FIX in a file
already being edited); Finding 3 is moot (see above); Finding 6 needs org-admin
access (maintainer action, above); Finding 7 is fixed in register; Findings
2/4/5 noted as low priority.

---

## Implementation sequence (after decisions)

1. Settle the document shape: this consolidated plan stays here; each producer
   repo keeps a short note pointing to it if useful. Fold in the single-answer
   changes.
2. Apply Decision 1 (exact identity match) to all three `release.yml` files. Per
   the Decision 2 reversal, add **no** GPG verify step — instead add a short
   comment that Central's keyserver validation is the effective GPG gate. Apply
   Finding 1's fix (pass `run_id` via `env:` and validate numeric) in the same
   pass.
3. Apply Decision 3: replace moving labels with exact fingerprints across every
   workflow in all three repos (label kept as a trailing comment) and add
   Dependabot.
4. Apply Decision 4 (variant-set check) to the two Scala repos (same edit,
   artifact name aside).
5. Apply Decision 5 to all three repos: remove metalog's fake-provenance path,
   add `actions/attest-build-provenance` everywhere with `attestations: write`,
   and ship the provenance file to Central (Decision 7-B). Apply Decision 6 to
   metalog.
6. Apply Decision 9 (Option A, local hardware-key tagging) in all three
   `release.yml`: remove the CI `git tag -a`/push; add steps that resolve the
   `run_id` commit SHA, assert the pushed `v$VERSION` tag points at it, and
   `git tag -v` it against a committed `allowed_signers` file (`git config
   gpg.ssh.allowedSignersFile`) before upload. Commit the `allowed_signers` file
   (public trust material). Enable branch protection requiring signed commits on
   `main` (a repo-settings change, not a workflow edit). Distribute the SSH
   signing public key via `allowed_signers` and `https://github.com/<user>.keys`.
7. Run each repo's full test suite and confirm every workflow still parses.
8. On the next release of each repo, confirm the Sigstore check passes for every
   published file, the provenance verifies from Central (Decision 7-B), and the
   release tag is signed; coordinate any identity change (workflow move, branch,
   trigger event, or repository rename/transfer) with register first.
