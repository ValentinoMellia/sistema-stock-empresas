FROM node:24-alpine AS build
WORKDIR /build
COPY package.json package-lock.json ./
# The cache keeps downloaded libraries between builds.
RUN --mount=type=cache,target=/root/.npm npm ci
COPY . .
RUN npx ng build

# This image runs without the root user.
FROM nginxinc/nginx-unprivileged:1.30-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /build/dist/frontend/browser /usr/share/nginx/html
EXPOSE 8080
