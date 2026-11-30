import assert from "node:assert/strict";
import http from "node:http";
import type { AddressInfo } from "node:net";
import { after, before, test } from "node:test";
import { AcquirerService, createClient } from "../src/index.js";

// Each call's deadline comes from its method's timeout option in the proto
// (tzero.v1.common.timeout): CreatePaymentIntent 10 s, GetPaymentQuote 30 s. A
// call's own { timeoutMs } replaces it.

const PRIVATE_KEY = "0x" + "11".repeat(32);

// The timeout each request carried, in ms, in arrival order.
const timeouts: number[] = [];

function requestTimeoutMs(req: http.IncomingMessage): number {
  const connect = req.headers["connect-timeout-ms"];
  if (typeof connect === "string") {
    return Number(connect);
  }
  const grpc = req.headers["grpc-timeout"];
  assert.ok(typeof grpc === "string", "the request carries no timeout header");
  const units: Record<string, number> = { H: 3_600_000, M: 60_000, S: 1000, m: 1, u: 1e-3, n: 1e-6 };
  return Number(grpc.slice(0, -1)) * units[grpc.slice(-1)];
}

const server = http.createServer((req, res) => {
  timeouts.push(requestTimeoutMs(req));
  req.resume();
  res.writeHead(501).end();
});
let base = "";

before(async () => {
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  base = `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
});
after(() => new Promise<void>((resolve) => server.close(() => resolve())));

async function sentTimeoutMs(call: Promise<unknown>): Promise<number> {
  const before = timeouts.length;
  await assert.rejects(call);
  assert.equal(timeouts.length, before + 1, "the call did not reach the server");
  return timeouts[before];
}

test("CreatePaymentIntent gets the 10 s of its timeout option", async () => {
  const t0 = createClient(PRIVATE_KEY, base, AcquirerService);
  const ms = await sentTimeoutMs(t0.createPaymentIntent({}));
  assert.ok(ms > 9_000 && ms <= 10_000, `timeout ${ms} ms`);
});

test("GetPaymentQuote gets the 30 s of its timeout option", async () => {
  const t0 = createClient(PRIVATE_KEY, base, AcquirerService);
  const ms = await sentTimeoutMs(t0.getPaymentQuote({}));
  assert.ok(ms > 29_000 && ms <= 30_000, `timeout ${ms} ms`);
});

test("a call's own timeoutMs replaces the method's option", async () => {
  const t0 = createClient(PRIVATE_KEY, base, AcquirerService);
  const ms = await sentTimeoutMs(t0.getPaymentQuote({}, { timeoutMs: 2_000 }));
  assert.ok(ms > 1_000 && ms <= 2_000, `timeout ${ms} ms`);
});
