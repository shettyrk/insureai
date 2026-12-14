FROM node:24.17.0-alpine AS build
WORKDIR /app
COPY package*.json ./
COPY vendor vendor
RUN npm ci --legacy-peer-deps
COPY . .
RUN npm run build
FROM nginx:1.28.0-alpine
ENV API_HOST=backend:8080
COPY nginx.conf /etc/nginx/templates/default.conf.template
COPY --from=build /app/dist/ /usr/share/nginx/html/
EXPOSE 8080
