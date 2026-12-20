FROM node:22-bookworm-slim
WORKDIR /app
COPY admin-api/container-package.json ./package.json
RUN npm install --omit=dev --no-audit --no-fund
COPY admin-api/server.js ./server.js
COPY admin-api/party-s4.js ./party-s4.js
ENV NODE_ENV=production
ENV PORT=8080
EXPOSE 8080
CMD ["node", "server.js"]
