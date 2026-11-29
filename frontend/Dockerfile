# Frontend image (Next.js standalone output). Build: docker compose --profile app build frontend
FROM node:24-alpine AS build
WORKDIR /app
RUN corepack enable
COPY package.json pnpm-lock.yaml pnpm-workspace.yaml ./
RUN pnpm install --frozen-lockfile
COPY . .
# NEXT_PUBLIC_* values are inlined at build time.
ARG NEXT_PUBLIC_API_ORIGIN=http://localhost:8080
ENV NEXT_PUBLIC_API_ORIGIN=$NEXT_PUBLIC_API_ORIGIN NEXT_TELEMETRY_DISABLED=1
RUN pnpm build

FROM node:24-alpine
WORKDIR /app
ENV NODE_ENV=production NEXT_TELEMETRY_DISABLED=1
RUN addgroup -S codementor && adduser -S codementor -G codementor
COPY --from=build --chown=codementor:codementor /app/.next/standalone ./
COPY --from=build --chown=codementor:codementor /app/.next/static ./.next/static
USER codementor
EXPOSE 3000
CMD ["node", "server.js"]
