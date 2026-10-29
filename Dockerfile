FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY FinalGame/src/ ./src/
RUN javac --release 21 -encoding UTF-8 -Xlint:all -Werror -d classes src/*.java

FROM eclipse-temurin:21-jdk
WORKDIR /app
COPY --from=build /app/classes ./classes
COPY deploy/start-server.sh ./start-server.sh
RUN sed -i 's/\r$//' start-server.sh
ENV PORT=5000
ENV NETWORK_GAME_DATA_DIR=/data
EXPOSE 5000
ENTRYPOINT ["sh", "/app/start-server.sh"]
