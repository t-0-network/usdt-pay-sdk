# @t-0/usdt-pay-sdk

TypeScript SDK for the **t-0 USDt pay flow** — the contract under
`proto/tzero/v1/pay/`. Generated Connect clients and servers for all three roles,
over a transport that signs what you send and verifies what arrives.

Start from a scaffolded project rather than from here: `usdt-pay init --lang=node --role=issuer <project-name>` or `--role=lp`
(install and every flag: [`cli/README.md`](https://github.com/t-0-network/usdt-pay-sdk/blob/master/cli/README.md)).
The project's README is the integration guide:
[issuer](https://github.com/t-0-network/usdt-pay-sdk/blob/master/node/starter/issuer/README.md) ·
[LP](https://github.com/t-0-network/usdt-pay-sdk/blob/master/node/starter/lp/README.md).

## Install

```bash
npm install @t-0/usdt-pay-sdk
```

Scaffolding a project with the CLI (`usdt-pay init`) adds this dependency for you.

## Serving the callbacks t-0 pushes to you

```ts
import { createServer, IssuerCallbackService } from "@t-0/usdt-pay-sdk";

const server = await createServer(8080, process.env.NETWORK_PUBLIC_KEY!, (r) => {
  r.service(IssuerCallbackService, issuerCallbackHandler);
});
```

Every inbound request is verified against t-0's public key before it reaches your
handler, and every response is validated against the contract's `buf.validate`
constraints on the way out. Verification runs over the bytes that arrived — protobuf
encoding is not canonical, so a re-serialized message is a different message to
secp256k1, and `createServer` wires the raw-body hasher in for you.

The returned value is a listening `http.Server`: `close()` it to shut down, and read
`address()` when you passed port 0. A request body larger than
`DEFAULT_MAX_BODY_SIZE` (exported from this package) is refused.

Mount one service per role edge you implement — `IssuerCallbackService`,
`AcquirerCallbackService`, `LpCallbackService`.

### Writing a handler

The handler type, the error a handler throws and its codes are exported from this
package, so a project needs no direct `@connectrpc/connect` dependency:

```ts
import { Code, ConnectError, type ServiceImpl, type IssuerCallbackService } from "@t-0/usdt-pay-sdk";

export const issuerCallbackHandler: ServiceImpl<typeof IssuerCallbackService> = {
  async createPaymentInstructions(request) {
    throw new ConnectError("address pool is unreachable", Code.Unavailable);
  },
};
```

The server validates every request before it calls your handler. A request that breaks
a rule of the contract is refused with `Code.InvalidArgument` and "request validation failed:
<field path>: <message>".

The server validates every response on the way out. To check a response inside the
handler first, for instance to answer with the `failure` arm instead of an opaque
`Code.Internal`, call `validate` with the pay registry:

```ts
import { payRegistry, validate, CreatePaymentInstructionsResponseSchema } from "@t-0/usdt-pay-sdk";

return validate(CreatePaymentInstructionsResponseSchema, response, { registry: payRegistry });
```

The registry is required: without it the contract's custom rules (`valid_address`,
`valid_tx_hash`) cannot be resolved, and every message that uses one fails with
"response validation error". An invalid response throws a `ConnectError` with
`Code.Internal` and "response validation failed: <field path>: <message>", the error
the server would return for it.

## Mounting into a server you already run

`createHandler` is the same thing as `createServer` minus the
`http.Server`: a plain `(req, res)` handler you mount wherever you want —
Express, Fastify (via its middleware bridge), or a raw `http` server you
multiplex yourself.

```ts
import express from "express";
import { createHandler, IssuerCallbackService } from "@t-0/usdt-pay-sdk";

const app = express();

// Mount BEFORE any body parser — the handler must see the raw bytes.
app.use(
  "/sda/payments/t0",
  createHandler(process.env.NETWORK_PUBLIC_KEY!, (r) => {
    r.service(IssuerCallbackService, issuerCallbackHandler);
  }),
);

app.use(express.json()); // parsers for the rest of the app go after
app.listen(3000);
```

Two constraints, both about bytes:

- **Mount it before anything that touches the body.** The signature is verified
  against the raw bytes as they stream in; `express.json()` and friends consume
  the stream, and anything that decompresses changes the bytes. Order the
  middleware so the handler is first.
- **Prefix mounting works because Express strips the prefix** from `req.url`
  before the handler routes on the Connect path
  (`/<package>.<Service>/<Method>`). A framework that passes the full URL
  through needs the handler at the root, or the prefix removed first.

The health service t-0 probes (`grpc.health.v1.Health/Check`) is inside the
handler, behind the same signature check — mounting the handler mounts it.

## Standalone request decoding

For frameworks that don't use Node's `http.createServer` (Hono, Effect, Koa, Fastify, etc.), use `createRequestDecoder` for one-call signature verification + Content-Type-aware decoding + protovalidation. It returns an either-type result: success with the decoded message and a response encoder, or failure with a ready-to-send HTTP error.

Import from the `@t-0/usdt-pay-sdk/crypto` subpath. It exports everything the package root does except the code that runs on `node:http`: `createClient`, `createHandler`, `createServer`, `validate` and `DEFAULT_MAX_BODY_SIZE`. So the generated messages, `payRegistry`, `Code`, `ConnectError` and `SDK_VERSION` come from there too, and the root's Connect node adapter is never loaded.

```ts
import { create } from "@bufbuild/protobuf";
import {
  createRequestDecoder,
  CreatePaymentInstructionsRequestSchema,
  CreatePaymentInstructionsResponse_Failure_Reason,
  CreatePaymentInstructionsResponseSchema,
} from "@t-0/usdt-pay-sdk/crypto";

const decode = createRequestDecoder({
  networkPublicKey: process.env.NETWORK_PUBLIC_KEY!, // from your t-0 onboarding contact
});

// Hono / fetch-shaped framework — route by Connect procedure path:
app.post("/tzero.v1.pay.issuer.IssuerCallbackService/CreatePaymentInstructions", async (c) => {
  const body = new Uint8Array(await c.req.arrayBuffer());
  const result = decode(CreatePaymentInstructionsRequestSchema, { body, headers: c.req.raw.headers });

  if (!result.ok) {
    return new Response(result.error.body, {
      status: result.error.status,
      headers: result.error.headers,
    });
  }

  const response = create(CreatePaymentInstructionsResponseSchema, {
    result: {
      case: "failure",
      value: { reason: CreatePaymentInstructionsResponse_Failure_Reason.ADDRESS_POOL_EMPTY },
    },
  });

  // encodeResponse validates + encodes in the matching wire format (JSON or proto)
  const wire = result.encodeResponse(CreatePaymentInstructionsResponseSchema, response);
  return new Response(wire.body, { status: wire.status, headers: wire.headers });
});
```

```ts
// Raw Node http example:
import http from "node:http";
import { create } from "@bufbuild/protobuf";
import {
  createRequestDecoder,
  CreatePaymentInstructionsRequestSchema,
  CreatePaymentInstructionsResponse_Failure_Reason,
  CreatePaymentInstructionsResponseSchema,
} from "@t-0/usdt-pay-sdk/crypto";

const decode = createRequestDecoder({
  networkPublicKey: process.env.NETWORK_PUBLIC_KEY!, // from your t-0 onboarding contact
});

http.createServer((req, res) => {
  const chunks: Buffer[] = [];
  req.on("data", (c) => chunks.push(c));
  req.on("end", async () => {
    try {
      const body = Buffer.concat(chunks);
      const result = decode(CreatePaymentInstructionsRequestSchema, { body, headers: req.headers });

      if (!result.ok) {
        res.writeHead(result.error.status, result.error.headers);
        res.end(result.error.body);
        return;
      }

      const response = create(CreatePaymentInstructionsResponseSchema, {
        result: {
          case: "failure",
          value: { reason: CreatePaymentInstructionsResponse_Failure_Reason.ADDRESS_POOL_EMPTY },
        },
      });
      const wire = result.encodeResponse(CreatePaymentInstructionsResponseSchema, response);
      res.writeHead(wire.status, wire.headers);
      res.end(wire.body);
    } catch (e) {
      res.writeHead(500, { "content-type": "application/json" });
      res.end(JSON.stringify({ code: "internal", message: String(e) }));
    }
  });
}).listen(3000);
```

The decoder accepts both fetch `Headers` and Node's `Record<string, string | string[] | undefined>`. It normalizes header case internally, detects Content-Type (`application/json` or `application/proto` / `application/protobuf` / `application/x-protobuf`), and the returned `encodeResponse` closure responds in the matching format. The pay contract's proto registry is baked in; you don't pass one.

On success (`result.ok === true`), `result.request` is the typed message, `result.format` is `'json' | 'proto'`, and `result.encodeResponse(schema, message)` returns a `WireResponse` in the matching format. On failure (`result.ok === false`), `result.error` carries `{ status, headers, body }` ready to send, with the status provider-sdk assigns to that failure.

**Important constraints for standalone integrations:**

- **Raw body bytes only.** Pass the exact wire bytes — no body parsers, no auto-decompression, never re-serialized protobuf. Protobuf encoding is not canonical; re-encoding produces different bytes and breaks verification.
- **Health endpoint.** t-0 probes `/grpc.health.v1.Health/Check` on every endpoint. The probe is signed. Standalone integrations must route this path and return a valid health response. See [HEALTH_SERVICE.md](https://github.com/t-0-network/provider-sdk/blob/master/docs/HEALTH_SERVICE.md) for the wire contract.
- **`DecodeRequestFailure` is an open union.** New error shapes may be added without a major version bump. Handle unknown failures as generic errors.

<details>
<summary>Lower-level primitives</summary>

The individual building blocks are also exported, from the root and from the `./crypto` subpath: `createRequestVerifier`, `rejectRequest`, `NetworkHeaders`, `verifySignature`, `computeDigest`, `keccak256`, `publicKeysEqual`, `publicKeyFromPrivateKey`.
</details>

## Calling t-0

```ts
import { createClient, IssuerService } from "@t-0/usdt-pay-sdk";

const t0 = createClient(privateKeyHex, baseUrl, IssuerService);
const response = await t0.paymentReceived(request);
```

All 14 endpoints are unary request/response — nothing in this contract streams.

`baseUrl` is the pay API's base URL and is required. A missing or empty base URL
throws an error from provider-sdk.

Each call's deadline comes from its method in the proto (the `tzero.v1.common.timeout`
option): 10 seconds for `createPaymentIntent`, 30 seconds for every other call. A
`{ timeoutMs }` in a call's second argument replaces it for that call.

`signer` takes a hex private key or its raw bytes, or a `SignerFunction` when the key
lives in an HSM or KMS and never reaches this process.

## The public key t-0 knows you by

```ts
import { publicKeyFromPrivateKey } from "@t-0/usdt-pay-sdk";

console.log(publicKeyFromPrivateKey(process.env.PROVIDER_PRIVATE_KEY!));
```

Send it to the t-0 team — that is step 1 of every role's integration. Calling it at
startup also fails a malformed key there rather than on the first request. It is
also exported from `@t-0/usdt-pay-sdk/crypto`.

## Version

`SDK_VERSION` is this package's version. The server reports it in its health
responses and logs.

## Generated code

`src/gen/` is checked in, so neither the starters nor a consumer needs `buf`
installed. Regenerate it after a proto sync:

```bash
npm run buf:generate
```

`buf.gen.yaml` pins the `protoc-gen-es` version; bump it and the `@bufbuild/protobuf`
range in `package.json` together, so generated code and runtime stay on one major.

## Build

```bash
npm install     # from node/
npm run build   # ESM to lib/esm, CommonJS to lib/cjs
```

The package exports both, so it works from an `import` and from a `require`.
