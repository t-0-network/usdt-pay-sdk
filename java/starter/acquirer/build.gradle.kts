plugins {
    java
    application
}

group = "network.t-0"
version = "0.1.0-SNAPSHOT"

// The SDK comes from JitPack at the version in `gradle.properties`;
// `-PusdtPaySdkVersion=<version>` overrides it for a one-off build. Deliberately not a
// `+` range: an SDK bump is your decision, not a surprise.
//
// `findProperty`, not `providers.gradleProperty`: the latter reads only the root
// project's gradle.properties (https://github.com/gradle/gradle/issues/23572), so it finds
// nothing when this project is a subproject of a larger build.
val sdkVersion = findProperty("usdtPaySdkVersion")
    ?: error(
        "usdtPaySdkVersion is not set. Set it in gradle.properties, or pass " +
            "-PusdtPaySdkVersion=<version> for a one-off build."
    )

repositories {
    mavenCentral()
    // The t-0 SDKs are published only on JitPack, never on Maven Central.
    maven { url = uri("https://jitpack.io") }
}

dependencies {
    implementation("com.github.t-0-network:usdt-pay-sdk:$sdkVersion")

    // .env loading
    implementation("io.github.cdimascio:dotenv-java:3.3.0")

    // Logging
    implementation("ch.qos.logback:logback-classic:1.6.10")

    // grpc-java logs through java.util.logging, which logback cannot intercept on its
    // own — without this bridge its records ignore logback.xml and print in raw JUL
    // format. Pinned to the slf4j-api version logback-classic resolves: the bridge and
    // the API are one release train, and a split between them fails at runtime.
    implementation("org.slf4j:jul-to-slf4j:2.0.20")

    testImplementation("org.junit.jupiter:junit-jupiter:6.1.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")

    // Lets a test stand up a fake t-0 in memory and hand the helper a real stub.
    // The generated stubs are final with private constructors, so they cannot be
    // subclassed or mocked — an in-process server is how you fake this side.
    testImplementation("io.grpc:grpc-inprocess:1.86.0")
}

tasks.withType<Test> {
    useJUnitPlatform()
}

// One JDK builds this, whatever the developer happens to have on PATH.
java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

application {
    mainClass.set("network.t0.pay.acquirer.Main")
    applicationName = "acquirer"
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
}
