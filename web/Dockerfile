# syntax=docker/dockerfile:1
# The MicroLift web app. Build with:
#   docker build -t microlift/web web/
# Every setting is read when the server starts (see README), so one image runs everywhere.

FROM node:24-alpine AS build
WORKDIR /app
ENV NEXT_TELEMETRY_DISABLED=1
COPY package.json package-lock.json ./
COPY scripts/check-platform-packages.mjs scripts/
# The npm cache is kept in a build cache, so packages download once. npm skips a package
# built for this system (Next.js' compiler) if its download fails: the check stops the build.
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund && npm run check:install
COPY . .
RUN npm run build

FROM node:24-alpine
ENV NODE_ENV=production \
    NEXT_TELEMETRY_DISABLED=1 \
    PORT=3000 \
    HOSTNAME=0.0.0.0
WORKDIR /app
# The standalone server carries only the packages it uses; static files are served beside it.
# The files belong to root, so the running server cannot change its own code. Next.js writes
# only to .next/cache, which belongs to the app user (in Kubernetes the rest of the file
# system is read-only and an empty folder is mounted there). The user is given by number, so
# Kubernetes can check that it is not root (runAsNonRoot). Security fixes released since the
# base image was published are installed here; the pipeline's image scan fails on any that are
# still missing. The server needs only node: npm, npx, Corepack and Yarn are removed, so their
# own dependencies are not shipped either.
RUN apk upgrade --no-cache \
    && rm -rf /usr/local/lib/node_modules /opt/yarn-* \
        /usr/local/bin/npm /usr/local/bin/npx /usr/local/bin/corepack /usr/local/bin/yarn /usr/local/bin/yarnpkg \
    && addgroup -S -g 10001 app \
    && adduser -S -D -H -u 10001 -G app app
COPY --from=build /app/.next/standalone ./
COPY --from=build /app/.next/static ./.next/static
COPY --from=build /app/public ./public
RUN mkdir -p .next/cache && chown 10001:10001 .next/cache
USER 10001:10001
EXPOSE 3000
HEALTHCHECK --interval=10s --timeout=5s --start-period=20s --retries=6 \
    CMD wget -qO- http://127.0.0.1:3000/healthz | grep -q UP || exit 1
CMD ["node", "server.js"]
