
FROM swipl:latest

WORKDIR /app

COPY src/ ./src/

EXPOSE 5050

CMD ["swipl", "-q", "-s", "src/server.pl", "-g", "server:start_server(5050)"]
