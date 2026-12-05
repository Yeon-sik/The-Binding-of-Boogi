FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY FinalGame/sqlite-jdbc.properties ./
RUN set -eu; . ./sqlite-jdbc.properties; \
    mkdir lib; \
    wget -q -O lib/sqlite-jdbc.jar "$SQLITE_JDBC_URL"; \
    printf '%s  %s\n' "$SQLITE_JDBC_SHA256" lib/sqlite-jdbc.jar | sha256sum -c -
COPY FinalGame/src/main/java/ ./src/
RUN find src -type f -name '*.java' | sort > sources.txt && \
    javac --release 21 -encoding UTF-8 -Xlint:all -Werror -d classes @sources.txt

FROM eclipse-temurin:21-jdk
WORKDIR /app
COPY --from=build /app/classes ./classes
COPY --from=build /app/lib ./lib
COPY deploy/start-server.sh ./start-server.sh
RUN sed -i 's/\r$//' start-server.sh
ENV PORT=5000
ENV NETWORK_GAME_DATA_DIR=/data
# The operator must set NETWORK_GAME_REQUIRE_PERSISTENT_IDENTITY=true after
# mounting /data. Do not default that acknowledgement in the image.
# PORT controls the actual listener; EXPOSE documents the default only.
EXPOSE 5000
ENTRYPOINT ["sh", "/app/start-server.sh"]
