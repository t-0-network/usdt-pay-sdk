# Release & Publish

Two workflows make a release. Neither does the other's job:

- **[`release.yaml`](../.github/workflows/release.yaml)** — manual dispatch. Bumps every version
  site, validates them, commits, tags `vX.Y.Z` and creates the GitHub Release. **Publishes
  nothing.**
- **[`publish.yaml`](../.github/workflows/publish.yaml)** — fires on that tag. Builds, re-checks
  each package's version against the tag, then publishes the npm and Python packages and the CLI
  binaries. Java is not published by this workflow: JitPack builds the tagged artifact itself
  (`jitpack.yml` at the repo root), and `verify-jitpack` waits until that build serves a POM.

A complete release is `release.yaml` → tag → `publish.yaml`. **Never trigger `publish.yaml` by
hand and never `git tag vX.Y.Z` by hand** — the registries it publishes to are immutable, and
there is no dry-run mode.

```
gh workflow run release.yaml -f bump=patch --ref master
```

---

## Version sites

One version, everywhere. `release.yaml` moves all of it in a single commit and refuses to push if
any site disagrees.

| File | Field |
|---|---|
| `java/gradle.properties` | `version=X.Y.Z` |
| `java/starter/acquirer/gradle.properties` | `usdtPaySdkVersion=X.Y.Z` |
| `java/sdk/src/main/java/network/t0/pay/server/Version.java` | `SDK_VERSION` |
| `node/sdk/src/version.ts` | `SDK_VERSION` |
| `node/sdk/package.json` | `.version` |
| each `node/starter/*/package.json` | `.version` and `.dependencies["@t-0/usdt-pay-sdk"]` = `^X.Y.Z` |
| `node/package-lock.json` | the `sdk` and every `starter/*` entry — `.version` and SDK pin each |
| `python/sdk/pyproject.toml` | `version = "X.Y.Z"` |
| `python/sdk/src/t0_usdt_pay_sdk/_version.py` | `__version__` |
| `python/starter/acquirer/pyproject.toml` | `t0-usdt-pay-sdk>=X.Y.Z` dependency |
| `python/uv.lock` | regenerated after the three sites above are bumped |
| `go/sdk/version.go` | `const SDKVersion = "X.Y.Z"` |
| `go/starter/acquirer/go.mod` | `require .../usdt-pay-sdk/go/sdk vX.Y.Z` |
| `go/starter/acquirer/go.sum` | regenerated — precomputed checksums for the SDK pin |

---

## Starters

Starters are live, tested projects under `go/starter/`, `java/starter/`, `node/starter/` and `python/starter/` —
each `<lang>/starter/<role>/` directory is one starter. They are **not published as packages** — the
unified CLI in `cli/` (`usdt-pay init`) embeds them as templates at build time via `go generate`.

Adding a role is adding a directory under the appropriate `starter/` and wiring it into
`cli/generate.go`. Each starter carries its own standalone `Dockerfile` and `.dockerignore` —
inside Docker the SDK resolves from a registry, not from the workspace. Details: [`CLI.md`](CLI.md).

**Not a version site:** `java/starter/acquirer/build.gradle.kts`'s `version = "0.1.0-SNAPSHOT"`.
That is the *scaffolded project's own* version — the file ships as a template and is never
published. The SDK pin lives in `java/starter/acquirer/gradle.properties` as `usdtPaySdkVersion`
(a version site — see the table above); `-PusdtPaySdkVersion=<version>` overrides it for a one-off
build. Deliberately not a `+` range, because an SDK bump is the consumer's decision.

---

## release.yaml

Dispatch input `bump` — `patch` (default) / `minor` / `major`.

1. **Build gate** — `build-go`, `build-java`, `build-node`, `build-python` and `build-cli`, the build/test core of
   `ci-go.yaml` / `ci-java.yaml` / `ci-node.yaml` / `ci-python.yaml` / `ci-cli.yaml` including `npm audit --omit=dev --audit-level=high`.
   A red tree cannot be released.
2. **`release` job**, guarded by `if: github.ref == 'refs/heads/master'` so a dispatch against a
   feature branch cannot tag.
   1. Mint a GitHub App token (`vars.CI_APP_CLIENT_ID` + `secrets.CI_APP_PRIVATE_KEY`, scoped to
      this repo, `permission-contents: write`). Every write in the job uses it; `GITHUB_TOKEN`
      stays read-only. The token is also what pushes to protected `master` — the org ruleset
      `default-branch-protection` grants the t-0-ci App `bypass_mode: always`.
   2. **Check the npm package exists**, the same bootstrap gate `publish.yaml`'s `preflight`
      carries — but ahead of the tag. Failing on the publish side instead would leave a public
      tag and a Release with no artifacts behind it, and the intuitive recovery (re-dispatch)
      would compute the *next* version and strand that tag empty forever. The recovery from a
      publish-side stop is always **Re-run failed jobs** on that run, never a re-dispatch.
   3. **Calculate version.** With no tags yet, the tree's own version *is* the release and the
      `bump` input is ignored — otherwise the first release would ship `0.1.1` and skip `0.1.0`.
      With tags, the latest `vX.Y.Z` is parsed and incremented. This branch reads
      `java/gradle.properties` verbatim, so that version must be a plain `X.Y.Z` — a `-SNAPSHOT`
      suffix would tag something `publish.yaml`'s tag filter does not match, and the publish would
      never fire.
   4. **Bump.** Node via `npm version … --no-workspaces-update -w sdk -w starter/*`,
      then `npm pkg set` for each starter's SDK pin, then `npm install --package-lock-only`. Java via
      `sed` on `gradle.properties` and `Version.java`. Nothing hand-edits the lockfile.
   5. **Validate** every site in the table above, lockfile entries included. Any mismatch fails
      *before* the push.
   6. **Commit, tag, push** with plain git and `--allow-empty` / `--atomic` (see below).
   7. **Create the GitHub Release**, idempotently.

### Two flags that look cosmetic and are not

- **`--no-workspaces-update`** on `npm version`. Without it npm does an implicit workspace reify.
  At that moment `sdk` is already at the new version while the starter still pins `^OLD`,
  so that workspace link no longer satisfies its pin and npm goes to the registry — which may
  not have a version satisfying the *old* pin. Result: `npm error 404`, exit 1, with every
  `package.json` already rewritten. It breaks every minor/major dispatch, not just the first one.
- **`git commit --allow-empty`**. On the initial release every site already reads the target
  version, so the diff is empty. An auto-commit action would skip the commit *and* the tag and
  report success — a green run that released nothing. Plain git gives one code path for both cases.
- **`git push --atomic`**. Without it the branch ref can land while the tag push fails; a
  re-dispatch would then bump from the old latest tag against a master that already carries the
  bump commit — a double bump.

---

## publish.yaml

Fires on `v[0-9]+.[0-9]+.[0-9]+`.

**Build gate** — `build-go` + `build-java` + `build-node` + `build-python` + `build-cli` again, **minus `npm audit`**.
Deliberate: pre-tag a fresh advisory should block the release; post-tag it must not, or an
advisory published in the minutes between tag and publish strands a tagged release that cannot be
re-cut without a dependency bump.

```
    preflight    build-go    build-java    build-node    build-python    build-cli
         \          |            |            |              |             /
          \---------+------------+------------+--------------+------------/
                                             |
                   /---------------+---------+---------------------\
                  /         /      |         |       \              \
        publish-go  publish-node-sdk  verify-jitpack  publish-python-sdk  publish-cli
```

Nothing publishes until everything builds and the shared **`preflight`** job passes.
`verify-jitpack` is the exception in timing only: it polls rather than publishes, so it needs
just `preflight` + `build-java` and starts the JitPack build as soon as the Java build is green.

`preflight` checks the registries' prerequisites in one place:

- the repository is public (`gh api repos/$GITHUB_REPOSITORY --jq .private` = `false`, which npm
  provenance requires);
- the npm package already exists on the registry — a trusted publisher can only be attached to a
  package that exists, so this is the [bootstrap](#before-the-first-release) having happened.
  Necessary, not sufficient: it cannot see whether the trusted publisher is actually configured,
  and nothing here can. A misconfigured one surfaces as a failed publish — before the upload, so
  nothing is spent.

That it is *shared* is the point: a prerequisite missing for one registry stops every publish at
once, instead of being rediscovered by each job after its build.

### `publish-node-sdk`

`ubuntu-latest` — npm rejects `--provenance` from self-hosted runners. `id-token: write`, no
`NPM_TOKEN`, and no `registry-url` on `setup-node` (that would wire up a `NODE_AUTH_TOKEN` path
that must not exist). Auth is entirely the package's trusted publisher.

Node 22 ships npm 10.x, which has no OIDC support, so the job installs `npm@^11.5.1` and asserts
the result. Pinned to the 11 major rather than `@latest`: a future npm 12 could raise its own Node
floor above 22 and break the job on a day nobody touched the repo.

Then: version-matches-tag, `npm ci` (the lockfile is at `node/`, not in the package dir), build +
typecheck, assert the package is the name it should be and not `private`, `npm pack --dry-run`,
publish.

| Job | Package | Directory |
|---|---|---|
| `publish-node-sdk` | `@t-0/usdt-pay-sdk` | `node/sdk` |

### `publish-python-sdk`

`ubuntu-latest`, `id-token: write`, GitHub environment `pypi-sdk`. Auth is OIDC via
`uv publish --trusted-publishing always` — no API tokens.

Version-matches-tag (including `_version.py`, starter floor, `uv lock --check`), `uv build
--package t0-usdt-pay-sdk`, publish. The SDK only — the starter is embedded by the CLI, not
published.

| Job | Package | Directory |
|---|---|---|
| `publish-python-sdk` | `t0-usdt-pay-sdk` | `python/sdk` |

### `publish-go`

Verify `SDKVersion` matches tag and starter pin in `go.mod`. Create and push the
`go/sdk/vX.Y.Z` module tag. Rebuild sumtool layout from the tagged tree, scaffold a project,
run `go build -mod=readonly ./...` to verify the precomputed `go.sum` is correct.

### `verify-jitpack`

Java is published only on JitPack. There is no publish step for it in this workflow — JitPack
builds from the tag on demand, the first time someone requests the coordinate, using
`jitpack.yml` at the repo root (JDK 21, then
`cd java && ./gradlew :sdk:publishToMavenLocal --no-daemon`).

`verify-jitpack` job is that first request: after the version-sites check (including
`Version.java` and `java/starter/acquirer/gradle.properties`), it polls
`https://jitpack.io/com/github/t-0-network/usdt-pay-sdk/<version>/usdt-pay-sdk-<version>.pom`
until JitPack returns 200, and fails the run if the tagged Java package does not build there.
Polling it here is what triggers the build, so a tag whose Java package JitPack cannot build
fails the release run instead of failing for the first consumer who asks for it.

| Job | Coordinate | Built by |
|---|---|---|
| `verify-jitpack` | `com.github.t-0-network:usdt-pay-sdk` | JitPack, from the tag |

### `publish-cli`

Cross-compiles the unified Go CLI for linux/darwin/windows × amd64/arm64, injecting the release
version via `-ldflags "-X main.Version=${VERSION}"`. Uploads the binaries as release assets named
`usdt-pay-<os>-<arch>[.exe]` — these are what `cli/install.sh` and `cli/install.ps1` download.

---

## Required repository configuration

| Name | Kind | Used by | Provisioned by |
|---|---|---|---|
| `CI_APP_CLIENT_ID` | org variable | both workflows | already org-wide, visibility `all` |
| `CI_APP_PRIVATE_KEY` | org secret | both workflows | already org-wide, visibility `all` |

Java needs no repository credentials at all: nothing is published to a registry by a workflow —
JitPack builds the tag from the public repository, and `verify-jitpack` only polls it.

No ruleset or GitHub App change is needed: the org ruleset `default-branch-protection` already
grants the t-0-ci App `bypass_mode: always` on `refs/heads/master` for `~ALL` repos.

npm and PyPI need no secret at all — publishing is OIDC through each package's trusted publisher.

---

## Before the first release

In this order. The preflights enforce it, but they enforce it by failing a run.

1. **Make the repository public.** `npm publish --provenance` returns 422 *"Only public source
   repositories are supported"* from a private repo.

   ```bash
   gh repo edit t-0-network/usdt-pay-sdk --visibility public --accept-visibility-change-consequences
   ```

   This publishes **every remote branch**, including abandoned `feature/*` and `codex/*` ones, and
   is effectively irreversible. Not Pulumi-managed — `gh` is the only mechanism.

2. **Bootstrap the npm package.** A trusted publisher can only be configured on a package that
   already exists, and `@t-0/usdt-pay-sdk` must exist before the first release. Both `release.yaml`
   and `publish.yaml` refuse to run until it does, so this step gates the first release entirely.

   A `@t-0` maintainer — with explicit authorization — publishes one interactive 2FA-protected
   prerelease under a non-`latest` dist-tag, which leaves `0.1.0` free for the automated release.
   From `node/`:

   ```bash
   # Local and uncommitted — this version number must never reach a commit.
   npm version 0.1.0-bootstrap.0 --no-git-tag-version --no-workspaces-update -w sdk
   npm publish -w sdk --tag bootstrap --access public
   git checkout -- sdk/package.json
   ```

   Then attach the package's trusted publisher. From the CLI (npm >= 11.15, as the 2FA maintainer):

   ```bash
   npm trust github @t-0/usdt-pay-sdk --repo t-0-network/usdt-pay-sdk --file publish.yaml --allow-publish
   ```

   or in the package's web settings, with the same values:

   | Field | Value |
   |---|---|
   | Organization | `t-0-network` |
   | Repository | `usdt-pay-sdk` |
   | Workflow filename | `publish.yaml` |
   | Allowed action | `npm publish` |
   | Environment | *(blank)* |

   Verify one OIDC run before revoking any token-based publish rights.

3. **Create the `pypi-sdk` GitHub environment** and configure a **pending** trusted publisher on
   PyPI under the owning account (`stepan-romankov`):

   | Field | Value |
   |---|---|
   | PyPI project name | `t0-usdt-pay-sdk` |
   | Owner | `t-0-network` |
   | Repository | `usdt-pay-sdk` |
   | Workflow name | `publish.yaml` |
   | Environment name | `pypi-sdk` |

   Unlike npm, PyPI allows configuring a trusted publisher *before* the first publish, so no
   bootstrap publish is needed. The `pypi-sdk` environment exists only to scope the OIDC trust —
   it needs no secrets or protection rules.

4. **Dispatch `release.yaml`.** The first run ignores the `bump` input and ships the tree version.

---

## Operating notes

### Registry publication is immutable

npm and PyPI refuse to replace a published version. Never re-run a publish job blind: read which
registries actually received the artifact first. (Java has no registry version to spend: JitPack
builds whatever the tag points at, and `verify-jitpack` is a poll, not a publish.)

What a failure costs depends on where it happened, and the two cases are not the same:

- **The publish never reached the registry** — an npm auth failure, for instance. Nothing was
  spent. Fix the cause and use *Re-run failed jobs* at the **same** version.
- **The publish landed and something after it failed.** That version is spent. If the fix needs a
  new commit, recovery is a new patch release, decided deliberately — not a re-run. A JitPack
  build failure at a tag is the same shape: the tag points at a commit JitPack cannot build, and
  only a new commit under a new version changes that.

`publish-node-sdk` and `publish-python-sdk` run independently of each other — one side failing
does not stop the others — so a partial release across registries is possible in any direction.
All recover the same way, with *Re-run failed jobs* at the same version.

**Re-running after a partial success:** use *Re-run failed jobs*, never *Re-run all jobs* — the
latter re-enters a publish that already succeeded and fails on the duplicate.

### Why versions are validated twice

`release.yaml` validates that the bump it just performed is internally consistent.
`publish.yaml` validates that the **tagged commit** still agrees with the tag — which catches a
hand-pushed tag, a revert that left a tag behind, or a new version site added to one workflow but
not the other. Both are a few greps.

---

## Adding an ecosystem

provider-sdk already ships every ecosystem planned here; copy its workflow structure rather than
inventing one. Its [`RELEASE_AND_PUBLISH.md`](https://github.com/t-0-network/provider-sdk/blob/master/docs/RELEASE_AND_PUBLISH.md)
is the canonical reference for the two-stage flow, and its
[`VERSIONING.md`](https://github.com/t-0-network/provider-sdk/blob/master/docs/VERSIONING.md) for
the version-site taxonomy.

Every ecosystem needs the same three version sites, wired into both workflows:

- **A — package version**: the package manager's field (`package.json`, `gradle.properties`,
  `pyproject.toml`, `.csproj <Version>`, the Go module's tag).
- **B — starter template pin**: the starter's dependency on the SDK.
- **C — runtime constant**: the file a running server reports its version from.

And the same four workflow touchpoints: a bump step for A+B+C in `release.yaml`, a validate
assertion there for each, a `build-*` job in `publish.yaml`'s gate, and a `publish-*` job with the
version-matches-tag assertion. The [version sites table](#version-sites) above grows a row per site
— `publish.yaml`'s validation must grow with it, or the twice-validation stops catching drift.

### Go — implemented

Go SDK at `go/sdk/`, acquirer starter at `go/starter/acquirer/`. Module tag `go/sdk/vX.Y.Z`
is created and pushed by `publish-go` in `publish.yaml`. `.github/tools/sumtool` precomputes
`go.sum` before the tag exists so the starter template's checksums are ready in the release commit.
The rules — module tags, `sumtool`, the `GOPROXY` chain with its file-proxy gate, a `LICENSE`
in the module directory — are adapted from provider-sdk's
[`RELEASE_AND_PUBLISH.md`](https://github.com/t-0-network/provider-sdk/blob/master/docs/RELEASE_AND_PUBLISH.md),
"Precomputing the Go template's `go.sum`".

Version sites: `go/sdk/version.go` (`SDKVersion` constant, category C) and
`go/starter/acquirer/go.mod` (SDK dependency pin, category B; `go.sum` is
regenerated alongside it). The in-tree starter `go.mod` pins the current release
so `go build` works in-tree once `publish-go` has pushed the module tag. Site A
is the git tag `go/sdk/vX.Y.Z`, not a file edit.

### Python

Copy provider-sdk's `publish-python-sdk` / `publish-python-starter` jobs:

- PyPI trusted publishing — OIDC via `uv publish --trusted-publishing always`, no API tokens.
- One GitHub environment per package (`pypi-sdk`, `pypi-starter`) — PyPI's trusted-publisher
  config names the environment, so they cannot share one.
- `uv build --package <name>` for targeted builds in the monorepo.
- Version site C is `_version.py`.

### C# / NuGet

Copy provider-sdk's `publish-csharp` job:

- OIDC login via `NuGet/login@v1`, a dedicated `nuget` GitHub environment, no long-lived API key.
- `dotnet pack`, then `dotnet nuget push --skip-duplicate` — the skip is what makes the job
  re-runnable after a partial failure.
- `<Version>` in the `.csproj` is the single version source (site A and C in one).
