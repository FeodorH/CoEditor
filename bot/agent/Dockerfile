FROM swipl:latest
WORKDIR /app
COPY src/ ./src/
CMD ["swipl", "-q", "-s", "src/main.pl", "-g", "coeditor_agent:main", "-t", "halt"]
