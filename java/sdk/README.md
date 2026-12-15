# usdt-pay-sdk

Java SDK for the **t-0 USDt pay flow** — generated gRPC stubs for all three
roles, over a transport that signs what you send and verifies what arrives.

Start from a scaffolded project rather than from here —
`usdt-pay init --lang=java --role=acquirer <project-name>`
([`cli/README.md`](../../cli/README.md)); its README is the
[acquirer integration guide](../starter/acquirer/README.md).

## Install

`com.github.t-0-network:usdt-pay-sdk` on [JitPack](https://jitpack.io/#t-0-network/usdt-pay-sdk).
Scaffolding a project with the CLI (`usdt-pay init`) adds this dependency for you.
Maven Central stays declared alongside JitPack: it serves this SDK's third-party
dependencies (gRPC, protobuf, …), which JitPack does not.

**Gradle:**

```kotlin
repositories {
    mavenCentral()
    maven { url = uri("https://jitpack.io") }
}

dependencies {
    implementation("com.github.t-0-network:usdt-pay-sdk:$usdtPaySdkVersion")
}
```

**Maven:**

```xml
<repositories>
    <repository>
        <id>central</id>
        <url>https://repo.maven.apache.org/maven2</url>
    </repository>
    <repository>
        <id>jitpack.io</id>
        <url>https://jitpack.io</url>
    </repository>
</repositories>

<dependency>
    <groupId>com.github.t-0-network</groupId>
    <artifactId>usdt-pay-sdk</artifactId>
    <version>${usdtPaySdkVersion}</version>
</dependency>
```

## Serving the callbacks t-0 pushes to you

Extend the generated `*ImplBase` for your role and hand it to `UsdtPayServer`,
which verifies every inbound request against t-0's public key before it reaches
your handler:

```java
var server = UsdtPayServer.create(config.port(), config.networkPublicKey())
        .withService(new AcquirerCallbackHandler())
        .start();
```

Verification runs over the bytes that arrived — protobuf encoding is not
canonical, so a re-serialized message is a different message to secp256k1.

Mount one service per role edge you implement —
`AcquirerCallbackServiceGrpc.AcquirerCallbackServiceImplBase`,
`IssuerCallbackServiceGrpc.IssuerCallbackServiceImplBase`,
`LpCallbackServiceGrpc.LpCallbackServiceImplBase`.

The server validates every request before it calls your handler. A request that breaks
a rule of the contract is refused with `INVALID_ARGUMENT` and
`request validation failed: <field path>: <message>`.

Every response is validated against the contract's `buf.validate` constraints on
the way out. To check a response inside the handler first, for instance to answer
with the `failure` arm instead of an opaque `INTERNAL`, call provider-sdk's
`Validate.check`:

```java
observer.onNext(Validate.check(response));
```

An invalid response throws `ResponseValidationException`, which the server turns
into `INTERNAL` `response validation failed: <field path>: <message>`. The
contract's custom rules (`valid_address`, `valid_tx_hash`) resolve with no setup.

The public key t-0 knows you by is `Signer.publicKeyFromPrivateKey(privateKey)`.
Send it to the t-0 team — that is step 1 of every role's integration.

## Calling t-0

`UsdtPayClient` builds a client for the t-0 endpoints your role calls, and signs
every request with your key:

```java
try (var t0 = UsdtPayClient.create(baseUrl, Signer.fromHex(privateKey),
        AcquirerServiceGrpc::newBlockingStub)) {
    var response = t0.stub().createPaymentIntent(request);
}
```

`baseUrl` is the pay API's base URL and is required. Passing `null` or an empty
string causes an error from provider-sdk. When the key lives in an HSM or KMS and
never reaches this process, pass your own `DigestSigner` instead of a `Signer`.

All 14 endpoints are unary request/response — nothing in this protocol streams,
which is why the starters use the blocking stub everywhere, and why you probably
should too.

**Blocking is the primary path, and on Java 21+ it is also the scalable one.** A
blocking gRPC call parks on `LockSupport.park` inside grpc's `ThreadlessExecutor`,
which is a lock-free queue and holds no monitor. So a virtual thread making one of
these calls *unmounts* its carrier instead of pinning it: run the `internal/`
helpers on `Executors.newVirtualThreadPerTaskExecutor()` and a blocked call costs
you a continuation, not a platform thread. Straight-line code and non-blocking
scaling are not a trade here.

Each call's deadline comes from its method in the proto (the `tzero.v1.common.timeout`
option): 10 seconds for `createPaymentIntent`, 30 seconds for every other call. For
one call, take a stub with its own deadline:
`t0.stub(30, TimeUnit.SECONDS).createPaymentIntent(request)`. Take it at the call site
and don't keep it, because the deadline starts when the stub is made. For any other
client option, build the client with provider-sdk's `BlockingNetworkClient.create`
instead.

## Non-blocking

`FutureNetworkClient` is the reference non-blocking client — same signing, same
base URL. Every RPC is unary, so each call hands back one `ListenableFuture`:

```java
var t0 = FutureNetworkClient.create(baseUrl, signer, AcquirerServiceGrpc::newFutureStub);
ListenableFuture<CreatePaymentIntentResponse> pending = t0.stub().createPaymentIntent(request);
```

If your code speaks `CompletableFuture`, bridge it. The part worth copying
carefully is cancellation reaching the RPC rather than stopping at the wrapper:

```java
static <T> CompletableFuture<T> toCompletable(ListenableFuture<T> future) {
    CompletableFuture<T> bridged = new CompletableFuture<>() {
        @Override public boolean cancel(boolean mayInterrupt) {
            future.cancel(mayInterrupt);   // cancel the call, not just this wrapper
            return super.cancel(mayInterrupt);
        }
    };
    Futures.addCallback(future, new FutureCallback<T>() {
        @Override public void onSuccess(T value) { bridged.complete(value); }
        @Override public void onFailure(Throwable t) { bridged.completeExceptionally(t); }
    }, MoreExecutors.directExecutor());
    return bridged;
}
```

`directExecutor()` completes the future on a gRPC network thread, so anything
you chain onto it runs there too. Keep continuations trivial or hand
`thenApplyAsync` your own executor — blocking work in a `thenApply` stalls the
channel for every other call on it.

`AsyncNetworkClient` also ships, giving you `StreamObserver` callbacks. Named
here so you do not have to wonder: it buys nothing for this protocol.
`StreamObserver` is the shape streaming needs, and collecting a single response
through `onNext`/`onError`/`onCompleted` is strictly more work than reading a
future.

## Checked failures

`newBlockingV2Stub` is the same blocking call with a *checked* exception — its
methods `throws StatusException`, so forgetting to handle a failed call is a
compile error instead of a production surprise. It extends
`AbstractBlockingStub`, so it drops into `UsdtPayClient` with nothing
else changed:

```java
var t0 = UsdtPayClient.create(baseUrl, signer, AcquirerServiceGrpc::newBlockingV2Stub);
```

For unary calls the exception type is the *only* difference:
`blockingV2UnaryCall` delegates straight to the same `blockingUnaryCall` the
classic stub uses and converts the resulting `StatusRuntimeException` into a
checked `StatusException`. No experimental machinery is involved. The starters
stay on the classic stub for two reasons: `Outcome` already forces the three
cases to be handled, and a checked exception cannot escape a lambda — the
acquirer demo's `.ifPresent(quote -> …)` would need a try/catch inside every
one. Take V2 if you would rather have the compiler enforce it than a return type.

## Generated code

The stubs are generated at build time from `proto/` with
[buf](https://buf.build). `./gradlew build` regenerates them, and nothing under
`gen/` or `build/` belongs in git.

## Build

```bash
cd java/
./gradlew :sdk:build
```

Compiled for Java 17, consumable on 17+.
