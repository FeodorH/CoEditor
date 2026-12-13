FROM clojure:temurin-21-tools-deps

WORKDIR /app

COPY deps.edn ./
RUN clojure -P

COPY src ./src
COPY resources ./resources

EXPOSE 8081

CMD ["clojure", "-M", "-m", "coeditor.main"]