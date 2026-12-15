// The root project builds nothing. It exists so the starter can be built
// against the SDK in this tree.
//
// Deliberately no shared `subprojects { java { ... } }` convention: each module pins
// its own toolchain (21) and `release` (17), and a convention here would fight them.

// The starter depends on the published SDK (JitPack, `com.github.t-0-network:usdt-pay-sdk`),
// as a scaffolded project does. Here it is built against the SDK in this tree.
project(":starter:acquirer") {
    configurations.all {
        resolutionStrategy.dependencySubstitution {
            substitute(module("com.github.t-0-network:usdt-pay-sdk")).using(project(":sdk"))
        }
    }
}
