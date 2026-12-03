# pcapng Kaitai Struct tests

[![tests](https://github.com/iyourshaw/pcapng-kaitai-implementation-testing/actions/workflows/tests.yml/badge.svg)](https://github.com/iyourshaw/pcapng-kaitai-implementation-testing/actions/workflows/tests.yml)

Tests for an implementation of a cross-platform pcapng decoder using Kaitai Struct.

Includes a Gradle build that compiles the pcapng implementation to every language supported by Kaitai Struct,
synthetic sample pcapng files, and decode test projects for Java, Python, JavaScript, C#, C++, Lua,
PHP and Ruby.

Tests for the pcapng spec in `network/pcapng/`, with the link layers it decodes packets with
(`linux_sll`, `ieee802_11` and `radiotap`). The specs themselves are in the `kaitai_struct_formats`
submodule, which tracks the `pcapng` branch of the fork.

The pcapng spec is split into one file per block type: `pcapng.ksy` holds the sections and the
block framing, `pcapng_<block>.ksy` the body of each block type, and `pcapng_options.ksy` the
options that end most blocks. `pcapng_link_frame.ksy` parses a packet's data by its interface's
link type, which `pcapng` itself can't look up. Each block file takes the section's byte order as the parameter
`is_le`, since a type in another file can't inherit it. [`tests/graphviz/`](tests/graphviz/README.md)
shows how the pieces fit, with a diagram of each.

## Quick start (Docker)

All you need is [Docker](https://docs.docker.com/get-docker/) (Docker Desktop on Windows and
macOS) and a clone with the submodule:

```sh
git clone --recurse-submodules https://github.com/iyourshaw/pcapng-kaitai-implementation-testing.git
cd pcapng-kaitai-implementation-testing
docker compose run --rm tests                      # everything: ./gradlew check --continue
```

Anything after `tests` is passed to Gradle (see [The build](#the-build)):

```sh
docker compose run --rm tests test                 # decode tests for every language
docker compose run --rm tests :python:test         # one language
docker compose run --rm tests kscCheckAll          # layer 1: every ksc target
docker compose run --rm tests expectedCheck        # the golden files (tshark is in the image)
docker compose run --rm tests graphvizUpdate       # rewrites tests/graphviz, then commit it
```

The image ([`docker/Dockerfile`](docker/Dockerfile)) has every toolchain: Temurin 25, ksc 0.11,
Python, Node, .NET 10, clang, Lua 5.4, PHP 8.5, Ruby, Graphviz and tshark, on Ubuntu 26.04 (amd64
and arm64). The first run builds it, which takes a few minutes; later runs reuse it. The container
works on a copy of the repository in a Docker volume, so it never touches your checkout, except
that `expectedUpdate` and `graphvizUpdate` write the files you'd commit. The volumes keep build
outputs and caches between runs; `docker compose down -v` removes them.

## Running natively

Without Docker, everything runs through the Gradle wrapper (`./gradlew`, Gradle 9.9.3) with the
toolchains installed on your machine. Each language's toolchain
is looked up only when its tasks run, so you need just the ones for the targets you test. A
missing one fails only that target's tasks: with `MISSING: <what to install>` for ksc, C#, C++,
Lua, PHP, Ruby, Docker and tshark, and with the plugin's own error for Python and Node.

- **Temurin JDK 25**: Gradle runs on it (`gradle/gradle-daemon-jvm.properties`) and the Java tests
  are built with it. Gradle finds it through `JAVA_HOME`, `~/.jdks` and the usual install locations,
  and never downloads one.
- **ksc 0.11** on `PATH`, or set `KSC`. On Linux/macOS, unzip `kaitai-struct-compiler-0.11.zip` from the
  [ksc releases](https://github.com/kaitai-io/kaitai_struct_compiler/releases/tag/0.11) and point `KSC`
  at its `bin/kaitai-struct-compiler`. It runs on the `java` on `PATH`.
- **Python 3.10+** on `PATH`. The [use-python](https://github.com/xvik/gradle-use-python-plugin)
  plugin creates `tests/python/.venv` and installs `requirements.txt` into it.
- **Node 20+** with npm on `PATH`. The [node-gradle](https://github.com/node-gradle/gradle-node-plugin)
  plugin runs `npm ci` in `tests/javascript`.
- **.NET 10 SDK** for C# (`winget install Microsoft.DotNet.SDK.10`, or set `DOTNET`).
- **C++**: clang on Linux (`apt install clang`); GCC is never used. On Windows the C++ build runs
  in **Docker** (Docker Desktop must be running), in the same image as the quick start
  (`pcapng-kaitai-tests`, from `docker/Dockerfile`). Use `-Pcpp.docker=true` to
  use Docker on Linux too. The C++ build downloads the Kaitai runtime, GoogleTest and nlohmann/json
  (pinned by sha256).
- **Lua 5.4** (`winget install DEVCOM.Lua`, `apt install lua5.4`, or set `LUA`). The Kaitai Lua
  runtime, luaunit and dkjson are single files that the build downloads (pinned by sha256) to
  `tests/lua/vendor/`.
- **PHP 8.4+** (`winget install PHP.PHP.8.5`, or set `PHP`) with bcmath, dom, iconv, mbstring,
  openssl, xml, xmlwriter and zip. The Windows build has no `php.ini`, so the build turns on
  whichever of these aren't loaded with `-d extension=...`. Composer 2.11.2 is downloaded (pinned by
  sha256) to `tests/php/.tools/`, and `composer install` fills `tests/php/vendor/`.
- **Ruby 3.3+** with Bundler (`winget install RubyInstallerTeam.RubyWithDevKit.4.0`, or set
  `RUBY`). The build runs `bundle install` into `tests/ruby/vendor/bundle/`. When Ruby is
  installed, `kscCheckAll` also runs upstream's own `_build/check-errors` as a cross-check.
- **Graphviz** (`dot`, or set `DOT`) for the diagrams (`apt install graphviz`). Without it, the
  build uses `dot` from the Docker image.
- **tshark** (Wireshark) is needed only for the golden files.

The generated decoders go to `tests/<lang>/generated/` and aren't committed. The Graphviz
diagrams are the exception: they're committed in `tests/graphviz/`.

## The build

The root project and `settings.gradle.kts` hold layer 1 and the golden files. Each language is a
subproject in `tests/<lang>`, and the conventions and task types are in `build-logic/` (an
included build).

| Goal | Command |
|---|---|
| Compile the specs for every test target, or one | `./gradlew kscCompile`, `./gradlew :python:kscCompile` |
| 1. Compile: `ksc` accepts the specs for every target (`build/ksc-all/`) | `./gradlew kscCheckAll` |
| 2. Build: the generated code compiles or loads (C++: as C++11 and as real C++98) | `./gradlew buildCheck`, `./gradlew :lua:buildCheck` |
| 3. Decode: each language decodes every sample and matches `tests/expected/` | `./gradlew test`, `./gradlew :ruby:test` |
| All of it, plus the diagram check | `./gradlew check --continue` |
| Diagrams | `./gradlew :graphviz:graphvizCheck`, `./gradlew :graphviz:graphvizUpdate` |
| Golden files | `./gradlew expectedCheck`, `./gradlew expectedUpdate [-Psamples=pcapng-basic,example]` |

The targets are `java`, `python`, `javascript`, `csharp`, `cpp`, `lua`, `php` and `ruby`. A
`buildCheck` or `test` compiles that target's specs first. With `--continue`, a failing target
doesn't stop the others, and Gradle lists the failed tasks at the end.

How each language is driven:
- **Java**: the `java` plugin; the generated code is a source directory of `main`.
- **Python** and **JavaScript**: the [use-python](https://github.com/xvik/gradle-use-python-plugin)
  and [node-gradle](https://github.com/node-gradle/gradle-node-plugin) plugins, the most widely used
  for each. `buildCheck` runs `build_check.py` / `build-check.js` in the test project.
- **C++**: Gradle's [C++ plugins](https://docs.gradle.org/current/userguide/building_cpp_projects.html)
  (`cpp-library`, `cpp-unit-test`) with clang, in a separate build, `tests/cpp/native`, which the
  `:cpp` project runs (directly on Linux, in Docker on Windows).
- **C#**, **Lua**, **PHP** and **Ruby**: task types in `build-logic` that run the toolchain. No
  Gradle plugin for these is good enough: the .NET plugins are little used, built for Gradle 8 and
  restore at configuration time; for Lua and PHP there are none; and the JRuby plugin runs JRuby,
  not MRI, and is unmaintained.
- Pinned downloads (the Lua files, composer.phar, the C++ dependencies) use the
  [gradle-download-task](https://github.com/michel-kraemer/gradle-download-task) plugin, with
  sha256 verification.

`ksc` exits with 0 even when it reports errors, so `kscCompile` reads its `--ksc-json-output`
log. Known `ksc` limitations are listed in `knownKscFailures` in the root `build.gradle.kts`. At
the moment that's just the construct backend, which can't handle the switched endianness that
`pcapng` uses.

Known build problems are listed in each target's `knownFailures` (in
`build-logic/src/main/kotlin/pcapng.<lang>.gradle.kts`) and reported as XFAIL. At the moment
that's one, in Lua: upstream `ipv4_packet` and `protocol_body` import each other, and Lua's
`require` recurses forever on the cycle. The Lua decode tests load the generated modules with a
cycle-tolerant searcher, so decoding is still tested.

### Languages without test projects

A ksc target gets a test project only if it rates at least 65% on
[ci.kaitai.io](https://ci.kaitai.io/), Kaitai's own test suite, and works for these specs.
Layer 1 still checks that ksc accepts the specs for all of these:
- **Go** and **Nim**: kaitai.io lists them as "entry-level support".
- **Perl** (61% on ci.kaitai.io): ksc 0.11's Perl backend drops every `params:` argument, so
  pcapng's options, name records and `pcapng_link_frame` don't decode.
- **Rust** (70%): ksc 0.11's Rust output for these specs doesn't compile. Under calculated
  endianness it reads `enum:` fields with methods that don't exist, and it never passes the
  byte order to types that take params. It also mistypes a `switch-on` over an instance, and
  some integer expressions.
- **construct**: it can't do pcapng's calculated endianness (see `knownKscFailures`).

### Spec patches in the submodule

The submodule carries **patched local copies** of `network/pcap.ksy` and
`network/ethernet_frame.ksy` (fork commit bff8c65). They're the versions originally used with
the samples, and the tests run against them as they are:
- `ethernet_frame` names ether type 0x88dc (`wsmp`). The decode tests check that every Ethernet
  packet's ether type is named in `ether_type_enum`.
- `pcap` is little-endian only, adds the 802.11, radiotap and Linux SLL link types, and doesn't
  clamp the packet body to snaplen.

`pcap.ksy` still has to be reconciled with upstream `master` (5f37c81 and later).

The C# and Lua build checks found four naming problems, fixed in the fork (d500398):
- `ieee802_11`: the type `llc` is now `llc_header`. A field and a type with the same name give C#
  a property and a nested class with the same name (CS0102).
- `ieee802_11`: `ether_type` uses `snap_ether_type.as<u2>`. ksc's C# output doesn't compile a
  ternary that mixes a conditional (nullable) field with integers.
- `pcapng`: the `name_record_type` value `end` is now `end_of_records`. `end` is a Lua keyword,
  and ksc doesn't escape it.
- `pcapng_decryption_secrets_block` (after the split): the enum `secrets_type` is
  `secrets_type_enum`. Once the field and the enum were in the same type, C# gave both the name
  `SecretsType` (CS0102).
- `tcp_segment` (upstream, unchanged until now): the type `flags` is now `tcp_flags`, for the same
  C# reason.

## Diagrams

`ksc -t graphviz` draws each spec as a diagram, and [`tests/graphviz/`](tests/graphviz/README.md)
holds them for all 24 specs as `.dot` and SVG. That page also lists what ksc's graphviz output
gets wrong and how it could be improved. For example, `pcapng_link_frame`:

![pcapng_link_frame](tests/graphviz/svg/pcapng_link_frame.svg)

## CI

`.github/workflows/tests.yml` runs on every push and pull request, and can be started by hand from
the Actions tab:
- `docker`: everything, with the same command as the quick start
  (`docker compose run --rm tests check kscCheckAll expectedCheck --continue`), on Ubuntu: layer 1
  for every ksc target, layers 2 and 3 for every language, the diagram check and the golden-file
  check. If the committed diagrams are stale, the regenerated ones are uploaded as an artifact.
- `windows`: `./gradlew :<lang>:buildCheck :<lang>:test` (layers 2 and 3) natively on Windows, for
  each language but C++ (on Windows the C++ build runs in Docker, and GitHub's Windows runners
  can't run Linux containers). 7 jobs.

The Windows jobs install ksc from the 0.11 release zip, with a pinned sha256, and use Temurin 25
(with `setup-gradle`), Python 3.13, Node 24, .NET 10, Lua 5.4 (the pinned DEVCOM zip), PHP 8.5
(`setup-php`) and Ruby 4.0 (`setup-ruby`). A failing Java job uploads its test reports as an
artifact.

## Samples and golden files

`samples/` holds synthetic captures, described in `samples/README.md`. Each sample has a 'golden
file', `tests/expected/<name>.json`, made by:

```sh
./gradlew expectedUpdate                              # all samples
./gradlew expectedUpdate -Psamples=pcapng-basic       # or some
./gradlew expectedCheck                               # fail if any golden file is missing or stale
```

Kaitai Struct isn't involved in making them. A plain block walker (`ByteBuffer` reads, no Kaitai) reads the sections,
blocks, interfaces, name records and statistics. tshark gives the per-packet values (interface,
lengths, timestamp, comments) and the link-layer fields. The task stops if the two disagree.
After adding a sample, run it and review the new JSON. A sample without a golden file fails
the tests in every language.

Each language compares, per sample:
- the whole file was parsed
- sections, the block-type sequence and interfaces
- packets: interface, lengths, nanosecond timestamps (from `if_tsresol` and `if_tsoffset`) and comments
- name records and interface statistics
- each packet parsed with `pcapng_link_frame`: Ethernet or SLL protocol, 802.11 type and subtype, radiotap length

## License

Copyright 2026 Neaera Consulting LLC. Licensed under the [Apache License, Version 2.0](LICENSE).
See [NOTICE](NOTICE) for attributions.

The `kaitai_struct_formats` submodule isn't covered by this license. As in upstream, each `.ksy` there
is licensed on its own (`meta/license`). The specs these tests use are either Apache-2.0 (the 12
`pcapng*` files, `linux_sll`, `ieee802_11`, `radiotap`) or CC0-1.0 (`pcap`, `ethernet_frame` and the
other imported network specs), and both work with Apache-2.0. The generated decoders keep the
license of the spec they come from, and aren't committed. The Graphviz diagrams in `tests/graphviz/`
are committed, and they too keep the license of the spec they're drawn from. The Kaitai Struct
compiler (GPL-3.0) is only used as a build tool; it isn't included here.
