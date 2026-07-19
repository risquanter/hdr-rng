# hdr-rng

HDR (Hash-based Discrete Random) number generation for Scala 3, cross-built for the JVM and Scala.js.

HDR is a counter-based, fully deterministic PRNG designed for large-scale simulations: the same
`(counter, entityId, varId, seed3, seed4)` tuple always yields the same `Double` in `[0, 1)`, and
different tuples produce independent, uniformly distributed streams. This makes trials reproducible
and trivially parallelizable — no generator state to carry or synchronize.

Based on Douglas W. Hubbard, *“Hash-based Discrete Random Number Generation for Large-Scale
Simulations”*, Proceedings of the 2019 Winter Simulation Conference
([paper](https://www.informs-sim.org/wsc19papers/339.pdf)). The implementation is verified against
10 000 reference values from the original Excel implementation (absolute tolerance 1e-15), on both
the JVM and Scala.js.

## Installation

```scala
libraryDependencies += "com.risquanter" %%% "hdr-rng" % "0.1.0"
```

(`%%%` resolves to `hdr-rng_3` on the JVM and `hdr-rng_sjs1_3` on Scala.js; use `%%` for JVM-only projects.)

## Usage

```scala
import com.risquanter.hdr.HDR

// A generator bound to one entity/variable pair
val hdr = HDR(entityId = 42L, varId = 7L)

hdr.trial(1)  // deterministic Double in [0, 1)
hdr.trial(2)  // independent draw for the next trial

// Or as a pure function
HDR.generate(counter = 1L, entityId = 42L, varId = 7L, seed3 = 0L, seed4 = 0L)
```

## Release verification

Artifacts on Maven Central are GPG-signed (key `0F0D975BADB0C1F45F5424A20BCC447FF2426979`,
published on `keyserver.ubuntu.com`) and carry Sigstore bundles (`*.sigstore.json`) bound to this
repository's CI workflow identity:

```
cosign verify-blob --bundle hdr-rng_3-<version>.jar.sigstore.json \
  --certificate-identity-regexp="https://github.com/risquanter/hdr-rng/.github/workflows/ci-build.yml@refs/heads/main" \
  --certificate-oidc-issuer=https://token.actions.githubusercontent.com \
  hdr-rng_3-<version>.jar
```

## License

Apache License 2.0 — see [LICENSE](LICENSE).
