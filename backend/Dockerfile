# Backend image (Java 21). Build: docker compose --profile app build backend
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN ./mvnw -B -q dependency:go-offline
COPY src src
# Tests run in CI and locally with Testcontainers; the image build only packages.
RUN ./mvnw -B -q -DskipTests -Dspotless.check.skip=true package \
 && cp target/codementor-backend-*.jar /app.jar

FROM eclipse-temurin:21-jre
RUN groupadd --system codementor && useradd --system --gid codementor --home /data codementor \
 && apt-get update && apt-get install -y --no-install-recommends wget && rm -rf /var/lib/apt/lists/* \
 && mkdir -p /data && chown codementor:codementor /data
COPY --from=build /app.jar /app/codementor.jar
USER codementor
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/codementor.jar"]
