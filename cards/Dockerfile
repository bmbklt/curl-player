# Built on the server by deploy.sh. The server arrives as one bundled file and the Mini App as built files
# (dist/), so there is nothing to install or compile here.
FROM node:24-alpine
ENV NODE_ENV=production DATA_DIR=/data APP_DIR=/srv/app PORT=8080
WORKDIR /srv
COPY server.mjs ./
COPY dist ./app
USER node
EXPOSE 8080
HEALTHCHECK --interval=60s --timeout=5s --start-period=20s CMD wget -q -O /dev/null http://127.0.0.1:8080/healthz
CMD ["node", "--max-old-space-size=96", "--disable-warning=ExperimentalWarning", "server.mjs"]
