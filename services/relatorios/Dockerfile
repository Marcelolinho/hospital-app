# Contexto de build: raiz do repo (docker build -f services/relatorios/Dockerfile .)
FROM eclipse-temurin:21-jdk-noble AS build
WORKDIR /build
COPY services/relatorios/ .
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q package -DskipTests

FROM eclipse-temurin:21-jre-noble
RUN useradd --system --uid 10001 app
USER 10001
COPY --from=build /build/target/app.jar /app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app.jar"]
