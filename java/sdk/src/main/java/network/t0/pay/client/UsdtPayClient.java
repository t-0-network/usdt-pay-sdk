package network.t0.pay.client;

import io.grpc.Channel;
import io.grpc.stub.AbstractBlockingStub;
import network.t0.sdk.crypto.DigestSigner;
import network.t0.sdk.network.BlockingNetworkClient;

import java.util.function.Function;

/**
 * A client for the t-0 endpoints your role calls. Every request is signed with your
 * private key; t-0 knows you by the matching public key.
 *
 * <pre>{@code
 * try (var t0 = UsdtPayClient.create(baseUrl, Signer.fromHex(privateKey),
 *         AcquirerServiceGrpc::newBlockingStub)) {
 *     var quote = t0.stub().getPaymentQuote(request);
 * }
 * }</pre>
 *
 * <p>This delegates to {@code BlockingNetworkClient.create} in {@code provider-sdk-java}.
 * Each call's deadline comes from its method's {@code tzero.v1.common.timeout} option in
 * the proto: 10 seconds for {@code createPaymentIntent}, 30 seconds for every other call.
 * For any other client option, call {@code BlockingNetworkClient} directly.
 */
public final class UsdtPayClient {

    /**
     * @param baseUrl     t-0 API base URL, e.g. {@code https://pay-api-sandbox.t-0.network};
     *                    required — null or an empty string causes an error
     * @param signer      your secp256k1 key, as a {@code Signer}, or a {@code DigestSigner}
     *                    when the key lives in an HSM or KMS and never reaches this process
     * @param stubFactory the stub for your role, e.g. {@code AcquirerServiceGrpc::newBlockingStub}
     * @param <S>         the blocking stub type
     * @return the client; {@code close()} it to shut its channel down
     */
    public static <S extends AbstractBlockingStub<S>> BlockingNetworkClient<S> create(
            String baseUrl,
            DigestSigner signer,
            Function<Channel, S> stubFactory) {
        return BlockingNetworkClient.create(baseUrl, signer, stubFactory);
    }

    private UsdtPayClient() {
    }
}
