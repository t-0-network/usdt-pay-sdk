# The unified CLI (`usdt-pay`)

`cli/` is a product instance of provider-sdk's unified scaffolder. The binary is `usdt-pay`;
`usdt-pay init --lang=<language> --role=<role> <project-name>` creates a standalone project from
one of the starters in this repo, generates a secp256k1 keypair for it and writes its `.env`.
The first half of this document is the reference for using it; the second half, every section
headed "Maintainers", is how the pieces fit and what to do when they change.

## Overview

| | |
|---|---|
| Binary | `usdt-pay` (`usdt-pay.exe` on Windows) |
| Commands | `init`, `keygen`, `version`, `help` |
| Languages and roles | `go`/`acquirer`, `java`/`acquirer`, `node`/`issuer`, `node`/`lp`, `python`/`acquirer` |
| Releases | assets `usdt-pay-<os>-<arch>[.exe]` on the GitHub Release `vX.Y.Z`, uploaded by `publish-cli` in `publish.yaml` |
| Installers | `cli/install.sh` (macOS, Linux) and `cli/install.ps1` (Windows) download the latest release |
| Source | `cli/` — files synced from provider-sdk (list below), the rest repo-owned (see "Maintainers — ownership and sync") |
| Short version | [`cli/README.md`](../cli/README.md) — install and create a project |

## Installation

### `install.sh` — macOS and Linux

```bash
curl -fsSL https://raw.githubusercontent.com/t-0-network/usdt-pay-sdk/master/cli/install.sh | sh -s -- init --lang=<language> --role=<role> <project-name>
```

The script is `#!/bin/sh` with `set -eu` and needs `curl` or `wget`. Step by step:

1. Picks the asset from `uname`: `Linux*` → `linux`, `Darwin*` → `darwin`; `x86_64`/`amd64` →
   `amd64`, `aarch64`/`arm64` → `arm64`. Anything else stops with `Error: unsupported OS: <os>`
   or `Error: unsupported architecture: <arch>`, exit 1.
2. Downloads `https://github.com/t-0-network/usdt-pay-sdk/releases/latest/download/usdt-pay-<os>-<arch>`
   into a temporary directory and makes it executable.
3. Installs to `/usr/local/bin` when that directory is writable, otherwise to `~/.local/bin`
   (created if missing), and prints `Installed usdt-pay to <dir>/usdt-pay`.
4. If `<dir>` is not on `$PATH`, prints the line to add and leaves your shell configuration
   alone:

   ```
   <dir> is not in your PATH. Add it permanently:
     echo 'export PATH="<dir>:$PATH"' >> ~/.bashrc  # or ~/.zshrc
   ```

5. Runs `<dir>/usdt-pay` with every argument after `sh -s --`; the script's exit status is the
   binary's. With no arguments it prints the usage line instead:

   ```
   Usage:
     usdt-pay init --lang=<language> --role=<role> <project-name>
   ```

Install only, with no project:

```bash
curl -fsSL https://raw.githubusercontent.com/t-0-network/usdt-pay-sdk/master/cli/install.sh | sh
```

### `install.ps1` — Windows

```powershell
iwr -Uri https://raw.githubusercontent.com/t-0-network/usdt-pay-sdk/master/cli/install.ps1 -OutFile install.ps1
.\install.ps1 init --lang=<language> --role=<role> <project-name>
```

1. Picks `usdt-pay-windows-arm64.exe` when `PROCESSOR_ARCHITECTURE` is `ARM64`, otherwise
   `usdt-pay-windows-amd64.exe`, and downloads it from
   `https://github.com/t-0-network/usdt-pay-sdk/releases/latest/download/` with
   `Invoke-WebRequest`. A failed download stops with `Failed to download: ...`, exit 1.
2. Installs to `%LOCALAPPDATA%\usdt-pay\usdt-pay.exe` and prints `Installed to <path>`.
3. If that directory is not on the user `Path`, appends it persistently
   (`[Environment]::SetEnvironmentVariable("Path", ..., "User")`), updates the current session
   and prints `Added <dir> to user PATH (restart your terminal for it to take effect)`.
4. Runs `usdt-pay.exe` with every argument given to the script and exits with its status. With no
   arguments it prints the same usage line as `install.sh`.

### Pinning a release

Both installers fetch `releases/latest`. To install one version, download its asset directly —
the assets are the ones `publish-cli` uploads, named `usdt-pay-<os>-<arch>[.exe]`:

```bash
curl -fsSL -o /usr/local/bin/usdt-pay https://github.com/t-0-network/usdt-pay-sdk/releases/download/v<version>/usdt-pay-<os>-<arch>
chmod +x /usr/local/bin/usdt-pay
usdt-pay version   # prints "usdt-pay <version>"
```

## Commands

`usdt-pay` with no command prints the usage and exits 2; an unknown command prints
`unknown command "<name>"`, the usage, and exits 2:

```
Usage: usdt-pay <command> [options]

Commands:
  init [options] <project-name>  Initialize a new usdt-pay project (acquirer, issuer or lp)
  keygen                         Generate a new secp256k1 keypair
  version                        Show version

Languages: go, java, node, python

Init options (before or after the project name):
  --lang string        Language/ecosystem (required)
  --role string        Role (required)
  --dir string         Target directory (default: ./<project-name>)
  --no-color           Disable colored output
  --version            Show version
```

### `usdt-pay init`

```
usdt-pay init --lang=<language> --role=<role> <project-name> [--dir <path>] [--no-color]
```

`<project-name>` is the one positional argument. Flags go before or after it, as `--flag=value`
or `--flag value`. `init --help` prints Go's flag summary in single-dash form; the flags are:

| Flag | Default | Accepted values |
|---|---|---|
| `--lang` | required | `go`, `java`, `node`, `python` — the directories under `cli/internal/embed/` |
| `--role` | required | a role that exists for the language: `acquirer` for `go`, `java` and `python`, `issuer` or `lp` for `node` |
| `--module` | project name (Go only) | any Go module path — sets the `module` directive in `go.mod` and rewrites import paths. Meaningful only for `--lang=go`. |
| `--dir` | `<project-name>` under the current directory | any path, used verbatim; it may exist if it is empty |
| `--no-color` | off | plain `[INFO]`/`[OK]`/`[ERROR]` prefixes and box drawing without ANSI color. An `init` flag: `usdt-pay --no-color init ...` is `unknown command "--no-color"` |
| `--version` | | prints `usdt-pay init <version>` and exits 0 |

**The project name** is lower-cased and trimmed, spaces become `-`, and every other character
outside `a-z`, `0-9`, `-`, `_` is dropped: `My Issuer!` becomes `my-issuer`. After any leading
`-` or `_`, the first character must be a letter (`_abc` is accepted; `_3abc` and `___` are not).
The sanitized name is the default directory, the value of
`rootProject.name` in `settings.gradle.kts` (Java) or `"name"` in `package.json` (Node), and the
replacement for `my-provider` throughout the template; its PascalCase form replaces
`MyProvider`. The Node LP starter uses `my-provider-lp` as its package name, so a scaffolded
project's `package.json` carries the name `<name>-lp` (e.g. `acme-lp` for `usdt-pay init acme --role=lp`).

**Validation** runs in this order and stops at the first failure. Messages go to stderr with an
`[ERROR]` prefix:

| Condition | Message | Exit |
|---|---|---|
| no project name | `project name is required` followed by `Usage: usdt-pay init <project-name> --lang=<language>` | 2 |
| name sanitizes to nothing (`@@@`) | `invalid project name — use only lowercase letters, numbers, hyphens, underscores` | 1 |
| first character after any leading `-`/`_` is a digit, or there is none (`3rd-provider`, `_3abc`, `___`) | `project name must start with a letter (got "3rd-provider")` | 1 |
| no `--lang` | `--lang is required (options: go, java, node, python)` | 2 |
| unknown `--lang` (`rust`) | `unknown language "rust" (options: go, java, node, python)` | 1 |
| no `--role` | `--role is required` | 2 |
| target directory exists and is non-empty | `directory "<path>" already exists and is non-empty` | 1 |
| `--role` with no starter for the language (`--lang=java --role=issuer`) | `scaffolding: template not found for lang=java role=issuer (available roles: acquirer)` — after the banner and the first two `[INFO]` lines, because the role is resolved during extraction | 1 |

A successful `init` exits 0.

### `usdt-pay keygen`

Prints a fresh secp256k1 keypair and exits 0 — the private key as `0x` + 64 hex characters, the
public key uncompressed, `0x04` + 128 hex characters:

```
Private key: 0x<64 hex>
Public key:  0x04<128 hex>
```

`init` generates the project's keypair itself; `keygen` is for a key outside a scaffold.

### `usdt-pay version`

Prints `usdt-pay <version>` and exits 0. Release binaries carry the release version from
`-ldflags "-X main.Version=X.Y.Z"`; a local `go build` prints `usdt-pay dev`. `--version` and
`-v` are aliases.

### `usdt-pay help`

Prints the usage above and exits 0. `--help` and `-h` are aliases.

## What `init` writes

In order, with the line the CLI prints for each step:

1. `[INFO] Extracting template files...` — the starter for `<lang>/<role>` is extracted from the
   copy embedded in the binary. `my-provider` and `MyProvider` are replaced in file names and text
   files; `.jar`, `.png`, `.zip` and the other binary extensions are copied raw. `gradlew` and
   `*.sh` are written `0755`, everything else `0666` before umask (`0644` under the usual `022`).
2. `[INFO] Generating secp256k1 keypair...` — a fresh key for this project.
3. `[INFO] Creating .env file...` — `.env` is `.env.example` with the first active
   `PROVIDER_PRIVATE_KEY=` line filled in and a comment recording the public key inserted right
   under it:

   ```
   PROVIDER_PRIVATE_KEY=0x<64 hex>
   # Public key for the line above (share it with t-0): 0x04<128 hex>
   ```

   `.env` is written with mode `0600`. `NETWORK_PUBLIC_KEY` is pre-filled with the sandbox key
   from `.env.example`. `.env.example` stays in the project as it was, with `PROVIDER_PRIVATE_KEY=` empty.

Then the completion output. Java, `--no-color`, `<project-dir>` standing for the absolute path of
the new project, `<dir>` for the `--dir` value exactly as given (the project name when `--dir` is
omitted — `./<name>` is cleaned to `<name>`), and the key shortened:

```

+-----------------------------------------------------------+
|                  Project Created Successfully!            |
+-----------------------------------------------------------+

Your project is ready at: <project-dir>

Your public key (share with T-0 team):
0x049e80...f3b49b

Next Steps:

  1. Navigate to your project:
     cd <dir>

  2. NETWORK_PUBLIC_KEY in .env is the sandbox key — your t-0 onboarding contact gives you the production one

  3. Run the application:
     ./gradlew run

```

Step 2 is `NextSteps` in `cli/config.go`. Step 3 is per language:

| `--lang` | Step 3 |
|---|---|
| `go`/`acquirer` | `Run the application:` / `go run ./cmd` (via `RunSteps`) |
| `java` | `Run the application:` / `./gradlew run` |
| `node` | `Install dependencies and run:` / `npm install && npm run dev` |
| `python`/`acquirer` | `Install dependencies and run:` / `uv sync && uv run python -m acquirer.main` (via `RunSteps`) |

The tree the Java scaffold leaves behind, for orientation (the Node one has `package.json`,
`tsconfig.json`, `tsconfig.test.json`, `src/`, `test/` in place of the Gradle files):

```
.dockerignore   .env   .env.example   .gitignore   Dockerfile   README.md
build.gradle.kts   settings.gradle.kts   gradle.properties   gradle/   gradlew   gradlew.bat
src/main/java/network/t0/pay/acquirer/   src/main/resources/   src/test/java/
```

## Starters

| `--lang` / `--role` | Source in this repo | What it is | Entry files | Run | Test |
|---|---|---|---|---|---|
| `go` / `acquirer` | `go/starter/acquirer/` | Acquirer callback server and client: prices the sale, opens the intent, learns when it settles. Go 1.27, SDK `github.com/t-0-network/usdt-pay-sdk/go/sdk` | `go.mod`, `cmd/main.go` | `go run ./cmd` | `go test ./...` |
| `java` / `acquirer` | `java/starter/acquirer/` | Acquirer callback server and client: prices the sale, opens the intent, learns when it settles. Gradle, Java 21 toolchain, SDK `network.t-0:usdt-pay-sdk-java` from Maven Central, pinned by `usdtPaySdkVersion` in `gradle.properties` | `build.gradle.kts`, `settings.gradle.kts`, `gradlew`, `src/main/java/network/t0/pay/acquirer/Main.java` | `./gradlew run` | `./gradlew test` |
| `node` / `issuer` | `node/starter/issuer/` | Issuer callback server and client: reserves deposit addresses, reports the customer's USDt, settles on-chain. npm, Node 22.12+, SDK `@t-0/usdt-pay-sdk` from the npm registry | `package.json`, `tsconfig.json`, `src/index.ts` | `npm install && npm run dev` | `npm test` |
| `node` / `lp` | `node/starter/lp/` | LP callback server and client: publishes standing quotes, accepts executions, reports fiat settlements. npm, Node 22.12+, SDK `@t-0/usdt-pay-sdk` from the npm registry | `package.json`, `tsconfig.json`, `src/index.ts` | `npm install && npm run dev` | `npm test` |
| `python` / `acquirer` | `python/starter/acquirer/` | Acquirer callback server and client: prices the sale, opens the intent, learns when it settles. uv, Python 3.13, SDK `t0-usdt-pay-sdk` from PyPI | `pyproject.toml`, `src/acquirer/main.py` | `uv sync && uv run python -m acquirer.main` | `uv run pytest` |

Each scaffold ships its README — the integration guide for the role.

## Maintainers — ownership and sync

The following files are upstream-owned and overwritten by every sync PR from provider-sdk
(the list is provider-sdk's `.github/workflows/cli-sync-config/usdt-pay-sdk.yaml`):

```
cli/main.go
cli/scaffold.go
cli/keygen.go
cli/keygen_test.go
cli/env.go
cli/go.mod
cli/go.sum
cli/internal/sync/main.go
cli/internal/gomod/gomod.go
cli/internal/gomod/gomod_test.go
cli/config_test.go
cli/scaffold_test.go
```

A bug in any of them is fixed in provider-sdk first; the next sync carries it here. A local patch
survives exactly until that sync. `go.mod` is one of them, which is why the module path
reads `github.com/t-0-network/provider-sdk/cli`.

Everything else under `cli/` is repo-owned:

| File | Purpose |
|---|---|
| `config.go` | the product's `CLIConfig`: `ProductName`, `Command`, `Description`, `RoleRequired`, `DefaultRole`, `Languages`, `NextSteps`, `RunSteps` |
| `generate.go` | the `go generate` directive that embeds the starters |
| `internal/embed/.gitignore` | keeps the generated embed tree out of the repo |
| `starters_test.go` | this product's tests (repo-owned) |
| `install.sh`, `install.ps1` | installer scripts |
| `README.md` | the user-facing how-to |

The synced code knows this product only through `CLIConfig`:

```go
var Config = CLIConfig{
	ProductName:  "usdt-pay",
	Command:      "usdt-pay init",
	Description:  "a new usdt-pay project (acquirer, issuer or lp)",
	RoleRequired: true,
	DefaultRole:  "",
	Languages:    []string{"go", "java", "node", "python"},
	NextSteps:    []string{"NETWORK_PUBLIC_KEY in .env is the sandbox key — your t-0 onboarding contact gives you the production one"},
	RunSteps: map[string]RunStep{
		"go/acquirer": {
			Label:   "Run the application:",
			Command: "go run ./cmd",
		},
		"python/acquirer": {
			Label:   "Install dependencies and run:",
			Command: "uv sync && uv run python -m acquirer.main",
		},
	},
}
```

`NextSteps` — one printed line each, between `cd <dir>` and the per-language run command.
`RunSteps` — `map[string]RunStep` overriding the built-in per-language run command. Lookup order: `<lang>/<role>` → `<lang>` → built-in default. `Label` is printed verbatim as the numbered line (include the trailing colon); `Command` is the highlighted line below it. Nil or empty keeps the built-in per-language command.
`PostScaffold func(ScaffoldOpts) error` exists for post-extraction hooks and is unused here.

**A sync PR** that is green on `go build` proves that `cli/` still compiles. After one, in
`cli/`:

```bash
go generate ./... && go build ./... && go test ./...
```

The tests are what tell you the product still works. If `CLIConfig` gained or lost a field,
`config.go` is where to follow.

## Maintainers — embedding the starters

`cli/generate.go` is one directive:

```go
//go:generate go run ./internal/sync go/acquirer=go/starter/acquirer java/acquirer=java/starter/acquirer node/issuer=node/starter/issuer node/lp=node/starter/lp python/acquirer=python/starter/acquirer
```

`go generate ./...` runs `internal/sync`, which copies each `<lang>/starter/<role>/` in the tree
into `cli/internal/embed/<lang>/<role>/`, skipping `node_modules`, `dist`, `build`, `.gradle`,
`.env` and every `.env.*` except `.env.example`. `scaffold.go` embeds that directory with
`//go:embed all:internal/embed`. The directory is generated and ignored
(`cli/internal/embed/.gitignore`), so every build — local, `ci-cli.yaml`,
`publish-cli` — runs `go generate` first, and the binary ships the starters of the commit it was
built from. A starter edited in the tree reaches the CLI on the next `go generate`. For Go
starters the sync tool renames `.go`/`go.mod`/`go.sum` → `.tmpl` at embed time so the
source files in the tree are plain `.go` and `go.mod`/`go.sum`.

## Maintainers — Dockerfiles and .dockerignore

Each starter carries its own `Dockerfile` and `.dockerignore`, written for a standalone project
(build context is `.`). These files ship to scaffolded projects as-is — no overlay, no
rewriting. `TestStarters_HaveDockerfiles` in `starters_test.go` verifies that every starter has
both, and the scaffolded output is checked in `TestRun_InstantiatesEveryStarter`.

Inside Docker the SDK comes from a registry (Maven Central / npm), not from the workspace: every
starter depends on the published SDK. Only the builds in the tree replace it with the SDK next to it,
and they do so outside the starter: `java/build.gradle.kts` substitutes the `:sdk` project, and the
npm and uv workspaces resolve the SDK to their own member.

## Maintainers — working on a starter in the tree

In the tree a starter is a workspace member and compiles against the SDK next to it (except Go —
the Go starter is a standalone module pinned to the published SDK; the local SDK is reached with
the `-replace` recipe below), so the commands differ from the ones a scaffolded project's README
gives. `.env` is yours to create
here — the generated key and `.env` are what `usdt-pay init` writes into a scaffold, and the tree
is what it scaffolds from:

```bash
cp .env.example .env      # then set PROVIDER_PRIVATE_KEY — NETWORK_PUBLIC_KEY is pre-filled with the sandbox key
```

`usdt-pay keygen` prints a keypair for `PROVIDER_PRIVATE_KEY`.

### Java — `java/starter/acquirer/`

```bash
# Build from the java/ root, whose build.gradle.kts replaces the published SDK with :sdk.
(cd ../.. && ./gradlew :starter:acquirer:installDist)

# Run from here: .env is read from the working directory.
./build/install/acquirer/bin/acquirer
```

Tests:

```bash
(cd ../.. && ./gradlew :starter:acquirer:test)
```

Docker from the starter directory builds against the published SDK (not the workspace) — the
same image a scaffolded user would get.

### Node — `node/starter/issuer/` and `node/starter/lp/`

```bash
# Install and build from node/ — the starter compiles against the local sdk workspace.
(cd ../.. && npm install && npm run build)

# Run from here: .env is read from the working directory.
npm start
```

`npm run dev` runs the same thing under `tsx watch` while you are editing; `npm test` runs the
tests. Commands are identical for both starters.

Docker from the starter directory builds against the published SDK (not the workspace).

### Go — `go/starter/acquirer/`

The Go starter is a real Go module (`module github.com/t-0-network/usdt-pay-sdk/go/starter/acquirer`)
that compiles and tests in-tree. The sync tool renames `.go`/`go.mod`/`go.sum` → `.tmpl` only;
the module path stays real and the scaffolder reads it from `go.mod.tmpl` at scaffold time and
replaces it with `--module`. The in-tree module builds against the published SDK pin without a
`-replace`.

To develop against the local SDK:

```bash
go mod edit -replace github.com/t-0-network/usdt-pay-sdk/go/sdk=../../sdk
go build ./... && go test ./...
go mod edit -dropreplace github.com/t-0-network/usdt-pay-sdk/go/sdk
```

The `-replace` directive must not be committed; it is for local development only.

### Python — `python/starter/acquirer/`

```bash
# Install and test from python/ — the starter resolves the local SDK workspace member.
(cd ../.. && uv sync --all-packages && uv run pytest)

# Run from here: .env is read from the working directory.
uv run python -m acquirer.main
```

Docker from the starter directory builds against the published SDK (not the workspace).

Whole-workspace builds are the five commands in `CLAUDE.md`, "Build and test" — the same ones
`ci-go.yaml`, `ci-java.yaml`, `ci-node.yaml`, `ci-python.yaml` and `ci-cli.yaml` run.

## Maintainers — tests and CI

- **`cli/starters_test.go`** — derives its targets from the tree: the embedded starters must be
  exactly the `<lang>/starter/<role>/` directories, and `Config.Languages` must list exactly the
  languages that have one, so a new starter is covered without editing the test and an unwired
  one fails it. `TestStarters_HaveDockerfiles` requires `Dockerfile` and `.dockerignore` in each
  starter directory. `TestRun_InstantiatesEveryStarter` runs the CLI end to end for each:
  - `.gitignore` and the language's entry files are there, `dot-gitignore` is not (starters ship
    a real `.gitignore` — `go:embed all:` keeps dotfiles; `dot-gitignore` is the optional rename
    convention the scaffolder also honours);
  - `Dockerfile` and `.dockerignore` are present.

  `TestRun_WritesFreshPrivateKey` instantiates each starter twice: `.env` holds a fresh key —
  `0x` + 64 hex, a valid secp256k1 scalar, unique across instantiations — and the public key
  printed to the user and the one recorded in `.env` both derive from it; `.env.example` keeps
  its empty `PROVIDER_PRIVATE_KEY=`; `NETWORK_PUBLIC_KEY` is present (pre-filled with the
  sandbox key); `.env` is `0600`.
- **`cli/scaffold_test.go`** — synced from provider-sdk; embed path handling, the module-path
  replacer, and the name helpers (`sanitizeProjectName`, `toPascalCase`).
- **`cli/config_test.go`** — synced from provider-sdk; validates that `CLIConfig` satisfies the
  upstream contract.
- **`cli/keygen_test.go`** — synced from provider-sdk; the keypair generator.
- **`.github/workflows/ci-cli.yaml`** — triggered by `cli/**`, `go/**`, `java/**`, `node/**`,
  `python/**` and `proto/**`, because the starters and SDKs it builds are all inputs. Two jobs:

  **Build & Scaffold Test** (Linux): generates, builds and unit-tests the CLI (`go test -v`),
  then scaffolds each starter with explicit steps — Go acquirer, Java acquirer, Node issuer, Node LP and
  Python acquirer — checking essential files (`go.mod`/`build.gradle.kts`/`package.json`, `.env`,
  `.gitignore`, `Dockerfile`, `.dockerignore`, `gradlew` executable). Publishes this tree's SDKs
  locally (Java through `publishToMavenLocal -Pversion=0.0.0-local`, Node through
  `npm pack -w sdk`) and builds and runs each scaffold's own tests against them.

  It builds against the SDK in the tree rather than the published one because a scaffolded
  project pins the published SDK, and between a proto sync and the next release the starters use
  SDK changes that reach the registry only at that release. The released CLI always embeds a
  starter that matches the SDK released with it, so the tree is the right thing to prove.

  **Build & Test (Windows)**: generates, builds and unit-tests the CLI, then scaffolds both Node
  starters and the Go acquirer with `--module` and checks their essential files (`go.mod`/`.env`/
  `.gitignore` for Go, `package.json`/`.env`/`.gitignore` for Node).

## Maintainers — adding a starter or a language

1. The starter itself under `go/starter/<role>/`, `java/starter/<role>/`, `node/starter/<role>/` or
   `python/starter/<role>/`, wired into `cli/generate.go` as
   `<lang>/<role>=<lang>/starter/<role>`, and a scaffold + verify step pair in `ci-cli.yaml` for
   it. Its `.env.example` needs an active `PROVIDER_PRIVATE_KEY=` line; the scaffolder records
   the public key under it by itself. Use `my-provider` as the project name in
   `settings.gradle.kts` / `package.json`; the scaffolder replaces the literal `my-provider` in
   file contents. The Node LP starter uses `my-provider-lp`, so its scaffolded package name
   carries an `-lp` suffix.
2. `Dockerfile` and `.dockerignore` in the starter directory, written for standalone build
   context (`.`). The SDK must come from a registry inside Docker, not from the workspace.
3. A new language: add it to `Languages` in `config.go`, its entry files to `entryFiles` in
   `starters_test.go` (`requireEntryFiles` fails a language that is not listed), a scaffold +
   verify step pair to `ci-cli.yaml`, and the per-language run step. If the default per-language
   switch in `printCompletion` (synced `main.go`) already has the right command, nothing more is
   needed; otherwise add a `RunSteps` entry in `config.go` keyed by `"lang/role"` — that overrides
   the built-in switch without touching synced code. Everything else in `starters_test.go` picks
   the language up from the tree.
4. The version sites and publish jobs in `docs/RELEASE_AND_PUBLISH.md`, "Starters" and "Adding
   an ecosystem".
5. `README.md` at the repo root, `cli/README.md` and the "Starters" table above.

## Maintainers — releasing the CLI

The CLI is released with everything else: `release.yaml` tags `vX.Y.Z`, and `publish-cli` in
`publish.yaml` runs `go generate`, cross-compiles `linux`, `darwin` and `windows` × `amd64` and
`arm64` with `-ldflags "-X main.Version=X.Y.Z"`, and uploads the six binaries to that Release as
`usdt-pay-<os>-<arch>[.exe]`. `install.sh` and `install.ps1` always fetch `releases/latest`, so a
release is live for every user the moment the upload lands. The process, its rules and its
recovery paths: [`RELEASE_AND_PUBLISH.md`](RELEASE_AND_PUBLISH.md), "`publish-cli`".
