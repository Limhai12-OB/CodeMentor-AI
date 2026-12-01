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
# Tree-sitter natives for this platform, pre-extracted so the JVM never maps a library from /tmp
# (fails on noexec /tmp). Loaded via -Dtree-sitter-lib (docs/spikes/TREE_SITTER_SPIKE.md, condition 1).
RUN arch="$(uname -m)" && mkdir -p /native/lib && cd /native \
 && for j in $(find /root/.m2/repository/io/github/bonede -name '*.jar'); do \
      names="$(jar tf "$j" | grep "^lib/${arch}-linux-gnu-" || true)"; \
      if [ -n "$names" ]; then jar xf "$j" $names; fi; \
    done \
 && test "$(ls lib | wc -l)" -eq 4

# glibc base image: the Tree-sitter natives are built for glibc, not musl/Alpine (spike condition 4).
FROM eclipse-temurin:21-jre
RUN groupadd --system codementor && useradd --system --gid codementor --home /data codementor \
 && apt-get update && apt-get install -y --no-install-recommends wget && rm -rf /var/lib/apt/lists/* \
 && mkdir -p /data && chown codementor:codementor /data
COPY --from=build /app.jar /app/codementor.jar
COPY --from=build /native /app/native
USER codementor
EXPOSE 8080
# P10-03 / NFR-070: bounded heap, same settings as `./mvnw spring-boot:run`.
ENTRYPOINT ["java", "-Xms128m", "-Xmx1g", "-XX:+UseG1GC", "-XX:+ExitOnOutOfMemoryError", "-Dtree-sitter-lib=/app/native", "-jar", "/app/codementor.jar"]
