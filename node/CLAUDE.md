# Node

## Build and test

```bash
cd node && npm install && npm run build && npm run typecheck && npm test
```

CI: `ci-node.yaml`.

## Provider SDK

`@t-0/provider-sdk` is pinned exact in `node/sdk/package.json`. Bump deliberately,
not as drive-by. `@connectrpc/connect` is pinned to exactly the version
provider-sdk pins (in the SDK, and as a dev dependency of the starters), so a
project installs one copy; move it in the same commit as a provider-sdk bump.
Dependabot ignores it. `npm ls @connectrpc/connect` must show a single version.

## Proto sync

Stubs are committed under `node/sdk/src/gen/` so consumers need no `buf`.
`generate-clients.yaml` runs `buf generate --clean` in `node/sdk`.

- `payRegistry` in `node/sdk/src/registry.ts` must list **every** pay proto file
  explicitly. A new proto file in the sync means a new entry there.
- `node/sdk/src/index.ts` and `node/sdk/src/crypto.ts` re-export the generated modules
  with `export *`; ES semantics silently drop a name exported by two of them.
- `node/sdk/test/exports.test.ts` reads the generated files from disk. It fails when one
  of their services, messages or enums is not exported, a collision included, and when
  one of them or an extension is not in `payRegistry`.

## Public exports and enum values

A client can import only what `node/sdk/src/index.ts` and `node/sdk/src/crypto.ts`
export: `package.json` opens `.` and `./crypto`, not the generated files. So everything
that a client passes to the SDK or gets from it is exported there: services, messages and
enums.

- Never write an enum value as a number, in the SDK, the starters, the tests or the docs:
  `Blockchain.ETH`, not its number.
- When a starter needs a type that the SDK does not export, export it from the SDK in the
  same PR. Do not copy the value into a local constant and do not explain the gap in a
  comment.
