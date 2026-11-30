import type { DescService } from "@bufbuild/protobuf";
import { createClient as createProviderClient, type Client, type SignerFunction } from "@t-0/provider-sdk";

/**
 * A client for the t-0 endpoints your role calls. Every request is signed with your
 * private key; t-0 knows you by the matching public key.
 *
 * ```ts
 * const t0 = createClient(config.privateKey, config.tzeroEndpoint, IssuerService);
 * const response = await t0.paymentReceived(request);
 * ```
 *
 * `baseUrl` is the pay API's base URL and is required. The provider client throws
 * an error for a missing or empty base URL.
 *
 * Each call's deadline comes from its method in the proto (the `tzero.v1.common.timeout`
 * option): 10 seconds for `createPaymentIntent`, 30 seconds for every other call. A
 * `{ timeoutMs }` in a call's second argument replaces it for that call.
 *
 * @param signer    your secp256k1 private key as hex or raw bytes, or a signing function if the
 *                  key lives in an HSM or KMS and never reaches this process
 * @param baseUrl   t-0 API base URL — e.g. `https://pay-api-sandbox.t-0.network`
 * @param service   the service descriptor for your role — `IssuerService`,
 *                  `AcquirerService` or `LpService`
 */
export function createClient<T extends DescService>(
  signer: string | Buffer | SignerFunction,
  baseUrl: string,
  service: T,
): Client<T> {
  return createProviderClient(signer, baseUrl, service);
}
