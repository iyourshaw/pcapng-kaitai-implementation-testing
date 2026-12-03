// The Graphviz target: ksc -t graphviz draws each spec, and the diagrams are committed in
// tests/graphviz (see GraphvizDiagrams). There's no decoding to test.
//
//   graphvizCheck    fail if dot/, svg/ or warnings.txt is stale (part of `check`; CI runs it)
//   graphvizUpdate   rewrite them, then commit tests/graphviz/

import pcapng.GraphvizDiagrams
import pcapng.KscCompile

plugins {
    id("pcapng.ksc-target")
}

val kscCompile = tasks.named<KscCompile>("kscCompile") {
    description = "Draws the pcapng specs with ksc -t graphviz into build/dot."
    outputDir = layout.buildDirectory.dir("dot")
}

val graphvizCheck = tasks.register<GraphvizDiagrams>("graphvizCheck") {
    group = "verification"
    description = "Fails if the committed diagrams in tests/graphviz are stale; changes nothing."
    freshDotDir = kscCompile.flatMap { it.outputDir }
    committedDir = layout.projectDirectory
    repoRoot = rootProject.layout.projectDirectory
    update = false
}

tasks.register<GraphvizDiagrams>("graphvizUpdate") {
    group = "verification"
    description = "Rewrites tests/graphviz/dot, svg and warnings.txt (then commit them)."
    freshDotDir = kscCompile.flatMap { it.outputDir }
    committedDir = layout.projectDirectory
    repoRoot = rootProject.layout.projectDirectory
    update = true
}

tasks.named("check") { dependsOn(graphvizCheck) }
