# Contexto de build: raiz do repo (docker build -f services/relatorios/Dockerfile .)
FROM eclipse-temurin:21-jdk-noble AS build
WORKDIR /build
# a lib de log vai para o ~/.m2 antes do serviço (o contexto é a raiz do repo)
COPY libs/cassandra-log-appender /build-lib
COPY services/relatorios/ .
RUN --mount=type=cache,target=/root/.m2 \
    (cd /build-lib && ./mvnw -B -q install -DskipTests) && ./mvnw -B -q package -DskipTests

FROM eclipse-temurin:21-jre-noble
RUN useradd --system --uid 10001 app
USER 10001
COPY --from=build /build/target/app.jar /app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app.jar"]
