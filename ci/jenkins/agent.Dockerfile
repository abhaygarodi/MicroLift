# The build agent (label "linux-docker"): what the Jenkinsfile's stages need and nothing more.
#   - JDK 21 (the base image), git, bash, curl and the usual text tools;
#   - the Docker CLI with buildx, which runs every other tool from a pinned image
#     (ci/scripts/tools.sh) on the Docker engine of the machine, through its socket;
#   - Node.js 24 for the web app.
# The controller starts it over SSH. Used by ci/local; see docs/ci/local.md.
# No "# syntax=" line: the Docker engine's own Dockerfile support is enough here, and a
# syntax image is looked up on Docker Hub at every build, which fails on a poor connection.
FROM docker:29.10.1-cli@sha256:f65e9c50deb9606383e317aabf6ea5336a5e81721ff038de7ec988b998a6336c AS docker-cli
FROM node:24-trixie-slim@sha256:dba4ec110a0d6a2f5c030319586a231e634325e344b80577e25f9cbf303aa6f7 AS node

FROM jenkins/ssh-agent:9.10.0-jdk21@sha256:a2a7a68fd196a71e861d55498c7392bb098d48653c45c75ca57174230cea0583

USER root
RUN apt-get update \
    && apt-get install --yes --no-install-recommends ca-certificates curl git procps unzip \
    && rm -rf /var/lib/apt/lists/*

COPY --from=docker-cli /usr/local/bin/docker /usr/local/bin/docker
COPY --from=docker-cli /usr/local/libexec/docker/cli-plugins/docker-buildx /usr/local/libexec/docker/cli-plugins/docker-buildx
COPY --from=node /usr/local/bin/node /usr/local/bin/node
COPY --from=node /usr/local/lib/node_modules /usr/local/lib/node_modules
RUN ln -s ../lib/node_modules/npm/bin/npm-cli.js /usr/local/bin/npm \
    && ln -s ../lib/node_modules/npm/bin/npx-cli.js /usr/local/bin/npx \
    && ln -s /opt/java/openjdk/bin/java /usr/local/bin/java \
    # The repository is mounted from the host, owned by another user; git refuses such a
    # folder unless it is marked safe.
    && git config --system safe.directory '*' \
    && docker --version && docker buildx version && node --version && npm --version && java --version

COPY --chmod=755 agent-entrypoint.sh /usr/local/bin/microlift-agent-entrypoint
ENTRYPOINT ["/usr/local/bin/microlift-agent-entrypoint"]
