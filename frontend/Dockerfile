# Build: install from the lockfile and compile the production bundle.
FROM node:24-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY . .
RUN npm run build

# Serve: nginx hands out the bundle and forwards /api to the backend service, as the image's unprivileged user.
FROM nginxinc/nginx-unprivileged:1.30-alpine-slim
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY security-headers.conf /etc/nginx/security-headers.conf
COPY --from=build /app/dist/frontend/browser/ /usr/share/nginx/html/
USER nginx
EXPOSE 8080
