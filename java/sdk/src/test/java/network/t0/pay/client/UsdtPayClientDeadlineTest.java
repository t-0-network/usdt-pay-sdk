package network.t0.pay.client;

import io.grpc.Context;
import io.grpc.Deadline;
import io.grpc.Grpc;
import io.grpc.InsecureServerCredentials;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import network.t0.pay.proto.tzero.v1.pay.acquirer.AcquirerServiceGrpc;
import network.t0.pay.proto.tzero.v1.pay.acquirer.CreatePaymentIntentRequest;
import network.t0.pay.proto.tzero.v1.pay.acquirer.GetPaymentQuoteRequest;
import network.t0.sdk.crypto.Signer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Each call's deadline comes from its method's timeout option in the proto
 * (tzero.v1.common.timeout): createPaymentIntent 10 s, getPaymentQuote 30 s. A stub
 * with its own deadline replaces it.
 */
class UsdtPayClientDeadlineTest {

    private static final String PRIVATE_KEY =
            "6b30303de7b26bfb1222b317a52113357f8bb06de00160b4261a2fef9c8b9bd8";

    /** What is left of each call's deadline when the server receives it, in ms. */
    private static final BlockingQueue<Long> REMAINING_MS = new LinkedBlockingQueue<>();

    private static Server server;

    @BeforeAll
    static void startServer() throws Exception {
        ServerInterceptor recordDeadline = new ServerInterceptor() {
            @Override
            public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
                    ServerCall<ReqT, RespT> call, Metadata headers, ServerCallHandler<ReqT, RespT> next) {
                Deadline deadline = Context.current().getDeadline();
                REMAINING_MS.add(deadline == null ? -1 : deadline.timeRemaining(TimeUnit.MILLISECONDS));
                call.close(Status.UNIMPLEMENTED, new Metadata());
                return new ServerCall.Listener<>() {};
            }
        };
        server = Grpc.newServerBuilderForPort(0, InsecureServerCredentials.create())
                .addService(ServerInterceptors.intercept(
                        new AcquirerServiceGrpc.AcquirerServiceImplBase() {}, recordDeadline))
                .build()
                .start();
    }

    @AfterAll
    static void stopServer() {
        server.shutdownNow();
    }

    private static long remainingMs(Runnable call) throws InterruptedException {
        assertThrows(StatusRuntimeException.class, call::run);
        Long remaining = REMAINING_MS.poll(5, TimeUnit.SECONDS);
        assertNotNull(remaining, "the call did not reach the server");
        return remaining;
    }

    private static void assertBetween(long min, long max, long actual) {
        assertTrue(actual > min && actual <= max, "remaining deadline " + actual + " ms");
    }

    @Test
    void createPaymentIntentGetsTheTenSecondsOfItsOption() throws Exception {
        try (var t0 = UsdtPayClient.create("http://localhost:" + server.getPort(),
                Signer.fromHex(PRIVATE_KEY), AcquirerServiceGrpc::newBlockingStub)) {
            assertBetween(9_000, 10_000, remainingMs(
                    () -> t0.stub().createPaymentIntent(CreatePaymentIntentRequest.getDefaultInstance())));
        }
    }

    @Test
    void getPaymentQuoteGetsTheThirtySecondsOfItsOption() throws Exception {
        try (var t0 = UsdtPayClient.create("http://localhost:" + server.getPort(),
                Signer.fromHex(PRIVATE_KEY), AcquirerServiceGrpc::newBlockingStub)) {
            assertBetween(29_000, 30_000, remainingMs(
                    () -> t0.stub().getPaymentQuote(GetPaymentQuoteRequest.getDefaultInstance())));
        }
    }

    @Test
    void aStubWithItsOwnDeadlineReplacesTheOption() throws Exception {
        try (var t0 = UsdtPayClient.create("http://localhost:" + server.getPort(),
                Signer.fromHex(PRIVATE_KEY), AcquirerServiceGrpc::newBlockingStub)) {
            assertBetween(1_000, 2_000, remainingMs(
                    () -> t0.stub(2, TimeUnit.SECONDS).getPaymentQuote(GetPaymentQuoteRequest.getDefaultInstance())));
        }
    }
}
