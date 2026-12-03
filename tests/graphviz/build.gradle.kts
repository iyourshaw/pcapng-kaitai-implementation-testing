// The Graphviz diagrams of the specs, committed in dot/, svg/ and warnings.txt.
//
//   ./gradlew :graphviz:graphvizCheck     fail if any of them is stale (CI runs it)
//   ./gradlew :graphviz:graphvizUpdate    rewrite them, then commit tests/graphviz/

plugins {
    id("pcapng.graphviz")
}
