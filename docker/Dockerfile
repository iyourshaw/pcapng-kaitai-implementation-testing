# The test image: every toolchain the build needs, so Docker is the only prerequisite.
#
#   docker compose run --rm tests check --continue     (see compose.yaml)
#
# It's also the image the native build uses on Windows for what needs Linux: the C++
# build (clang) and Graphviz's dot (see build-logic/src/main/kotlin/pcapng/Docker.kt).
#
# Ubuntu 26.04 with Temurin 25 (pinned by digest, for amd64 and arm64). Most toolchains
# come from Ubuntu's archive, so they're the versions of this LTS release:
#   Python 3.14, .NET 10, clang (no GCC), Lua 5.4, PHP 8.5, Ruby 3.3, Graphviz and tshark.
# Node 24 (with npm) and ksc 0.11 are the release archives, pinned by sha256. (Ubuntu's
# npm package pulls in some 500 node-* packages.)
FROM eclipse-temurin:25-jdk-resolute@sha256:0b7981c0306dc94e3ecb33daa687a2c0f6f9b8f47b099c0b5f808e2cd84ebbd2

ARG KSC_VERSION=0.11
ARG KSC_SHA256=ff89389d9dc9e770d78a24af328763cb1f8e7b31ce7766c9edf10669a060f2a2
ARG NODE_VERSION=24.22.3
ARG NODE_SHA256_AMD64=4f2b175a6d53a5c617a80dba2676238a0688cef28c6da4eba35c7d844e66fcfb
ARG NODE_SHA256_ARM64=6e51a2ada00f0011cc266f65d98922b403d7ad88f809ca2aa615a5fe1ce6e86c
# The Bundler version tests/ruby/Gemfile.lock was made with.
ARG BUNDLER_VERSION=4.0.20
# Set by Docker: amd64 or arm64.
ARG TARGETARCH

ENV DEBIAN_FRONTEND=noninteractive \
    DOTNET_CLI_TELEMETRY_OPTOUT=1 \
    DOTNET_NOLOGO=1 \
    DOTNET_SKIP_FIRST_TIME_EXPERIENCE=1

RUN echo 'Acquire::Retries "5";' > /etc/apt/apt.conf.d/80retries \
    && apt-get update \
    && apt-get install -y --no-install-recommends \
        ca-certificates curl unzip xz-utils rsync \
        python3 python3-venv python3-pip \
        dotnet-sdk-10.0 \
        clang \
        lua5.4 \
        php8.5-cli php8.5-bcmath php8.5-mbstring php8.5-xml php8.5-zip \
        ruby \
        graphviz \
        tshark \
    && rm -rf /var/lib/apt/lists/* \
    && gem install --no-document bundler -v "$BUNDLER_VERSION"

RUN case "$TARGETARCH" in \
        amd64) arch=x64; sha="$NODE_SHA256_AMD64" ;; \
        arm64) arch=arm64; sha="$NODE_SHA256_ARM64" ;; \
        *) echo "unsupported architecture: $TARGETARCH" >&2; exit 1 ;; \
    esac \
    && cd /opt \
    && curl -fsSL -o node.tar.xz "https://nodejs.org/dist/v${NODE_VERSION}/node-v${NODE_VERSION}-linux-${arch}.tar.xz" \
    && echo "${sha}  node.tar.xz" | sha256sum -c - \
    && tar -xJf node.tar.xz \
    && mv "node-v${NODE_VERSION}-linux-${arch}" node \
    && rm node.tar.xz

RUN cd /opt \
    && curl -fsSL -o ksc.zip "https://github.com/kaitai-io/kaitai_struct_compiler/releases/download/${KSC_VERSION}/kaitai-struct-compiler-${KSC_VERSION}.zip" \
    && echo "${KSC_SHA256}  ksc.zip" | sha256sum -c - \
    && unzip -q ksc.zip \
    && rm ksc.zip

ENV PATH="/opt/node/bin:/opt/kaitai-struct-compiler-${KSC_VERSION}/bin:${PATH}"
