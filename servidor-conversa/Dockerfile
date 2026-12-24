FROM node:22-alpine
WORKDIR /app
COPY server.js gerencia.js cobertura.js painel.html aparelhos.html gerencia.html ./
RUN mkdir /dados && chown node:node /dados
USER node
ENV PORTA=8080 DADOS=/dados
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=3s CMD wget -qO- "http://127.0.0.1:$PORTA/saude" || exit 1
CMD ["node", "server.js"]
