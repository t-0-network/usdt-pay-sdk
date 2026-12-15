import assert from "node:assert/strict";
import { readdirSync } from "node:fs";
import { test } from "node:test";
import type { DescEnum, DescExtension, DescMessage, DescService } from "@bufbuild/protobuf";
import { payRegistry } from "../src/registry.js";

type Desc = DescEnum | DescExtension | DescMessage | DescService;
const KINDS: ReadonlySet<unknown> = new Set<Desc["kind"]>(["enum", "extension", "message", "service"]);

// index.ts, crypto.ts and registry.ts list the generated files by hand. The files on disk are
// the list to compare with, so a new proto file that nobody added fails the two tests below.
// buf/ is not part of the pay contract.
async function generatedExports(): Promise<[name: string, value: any][]> {
  const gen = new URL("../src/gen/", import.meta.url);
  const files = readdirSync(gen, { recursive: true, encoding: "utf8" })
    .filter((file) => file.endsWith("_pb.ts") && !file.startsWith("buf"));
  const modules = await Promise.all(files.map((file) => import(new URL(file, gen).href)));
  const found = modules.flatMap((module) => Object.entries(module));
  assert.ok(found.some(([name]) => name === "DecimalSchema"), "the generated code was not found");
  return found;
}

// `export *` drops a name that two modules export instead of failing, so two generated files
// that share a name fail this test too: re-export that name explicitly. An enum has two exports,
// its descriptor and the object with its values, and both are checked.
test("the root exports every generated service, message and enum", async () => {
  const root: Record<string, unknown> = await import("../src/index.js");
  const missing = (await generatedExports())
    .filter(([name, value]) => value.kind !== "extension" && value.kind !== "file" && root[name] !== value)
    .map(([name]) => name);
  assert.deepEqual(missing, [], "src/index.ts does not export these");
});

// Without an extension in the registry, protovalidate cannot resolve the rule or option it defines.
test("payRegistry has every generated service, message, enum and extension", async () => {
  const missing = (await generatedExports())
    .flatMap(([, value]): Desc[] => (KINDS.has(value.kind) ? [value] : []))
    .filter((desc) => payRegistry.get(desc.typeName) !== desc)
    .map((desc) => desc.typeName);
  assert.deepEqual(missing, [], "src/registry.ts does not list the files of these");
});

// Names a project needs from provider-sdk or @connectrpc/connect are re-exported, so
// user code imports only this package and installs one copy of connect.
test("the root re-exports what a handler and a client need", async () => {
  const root = await import("../src/index.js");
  assert.equal(typeof root.SDK_VERSION, "string");
  assert.equal(typeof root.DEFAULT_MAX_BODY_SIZE, "number");
  assert.equal(typeof root.validate, "function");
  assert.equal(typeof root.ConnectError, "function");
  assert.equal(root.Code.Internal, 13);
  assert.equal(typeof root.publicKeyFromPrivateKey, "function");
});

// ./crypto exports everything the root does except the code that runs on node:http.
// provider-sdk exports validate and DEFAULT_MAX_BODY_SIZE only from its root, which
// loads node:http, so they stay root-only here too.
test("./crypto exports every root name but the node:http ones, as the same bindings", async () => {
  const root: Record<string, unknown> = await import("../src/index.js");
  const crypto: Record<string, unknown> = await import("../src/crypto.js");
  const rootOnly = Object.keys(root).filter((key) => !(key in crypto));
  assert.deepEqual(rootOnly.sort(), [
    "DEFAULT_MAX_BODY_SIZE",
    "createClient",
    "createHandler",
    "createServer",
    "validate",
  ]);
  for (const key of Object.keys(crypto)) {
    assert.ok(key in root, `./crypto exports "${key}", which the root does not`);
    assert.equal(root[key], crypto[key], `"${key}" is a different binding in the root and in ./crypto`);
  }
});
