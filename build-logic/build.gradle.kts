plugins {
    `kotlin-dsl`
}

dependencies {
    // ksc's --ksc-json-output log and tshark's JSON. Jackson rather than kotlinx-serialization:
    // it's plain Java, so it doesn't depend on the Kotlin version Gradle embeds.
    implementation("com.fasterxml.jackson.core:jackson-databind:2.23.0")

    // Third-party plugins the conventions apply (see README.md for why these).
    implementation(plugin("com.github.node-gradle.node", "7.1.0"))
    implementation(plugin("ru.vyarus.use-python", "4.1.0"))
    implementation(plugin("de.undercouch.download", "5.7.0"))
}

/** A plugin's marker artifact, so a convention plugin can apply it by id. */
fun plugin(id: String, version: String) = "$id:$id.gradle.plugin:$version"
