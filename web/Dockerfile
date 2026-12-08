# syntax=docker/dockerfile:1
# The MicroLift web app. Build with:
#   docker build -t microlift/web web/
# Every setting is read when the server starts (see README), so one image runs everywhere.

FROM node:24-alpine AS build
WORKDIR /app
ENV NEXT_TELEMETRY_DISABLED=1
COPY package.json package-lock.json ./
# The npm cache is kept in a build cache, so packages download once.
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY . .
RUN npm run build

FROM node:24-alpine
ENV NODE_ENV=production \
    NEXT_TELEMETRY_DISABLED=1 \
    PORT=3000 \
    HOSTNAME=0.0.0.0
WORKDIR /app
# The standalone server carries only the packages it uses; static files are served beside it.
COPY --from=build --chown=node:node /app/.next/standalone ./
COPY --from=build --chown=node:node /app/.next/static ./.next/static
COPY --from=build --chown=node:node /app/public ./public
USER node
EXPOSE 3000
HEALTHCHECK --interval=10s --timeout=5s --start-period=20s --retries=6 \
    CMD wget -qO- http://127.0.0.1:3000/healthz | grep -q UP || exit 1
CMD ["node", "server.js"]
