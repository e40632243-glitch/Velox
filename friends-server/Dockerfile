# Portable image for the Volex Friends relay. Works on any host that runs
# containers: Fly.io, Koyeb, Render, Railway, Google Cloud Run, a VPS, etc.
FROM node:20-alpine
WORKDIR /app
COPY package.json ./
RUN npm install --omit=dev
COPY index.js ./
# The host provides PORT; the app reads process.env.PORT (falls back to 8787).
EXPOSE 8787
# Set VERIFY=1 in the host's env to require Minecraft account verification.
CMD ["node", "index.js"]
