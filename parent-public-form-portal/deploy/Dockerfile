# Build the jar locally first: mvn -B package
# Base image pinned by digest (eclipse-temurin:25-jre) so rebuilds are reproducible.
ARG JRE_IMAGE=eclipse-temurin:25-jre@sha256:4ed132f6832e9804b123e89a849a7b4502756ae64a4ee08ebab939d9d5d0a9fa

FROM ${JRE_IMAGE} AS layers
WORKDIR /build
COPY target/public-form-portal-1.0.0.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --destination /build/extracted

FROM ${JRE_IMAGE}
LABEL org.opencontainers.image.title="public-form-portal" \
      org.opencontainers.image.description="Public form portal: dynamic forms, submissions, admin, defense in depth" \
      org.opencontainers.image.version="1.0.0"

RUN groupadd --system --gid 10001 portal \
    && useradd --system --uid 10001 --gid portal --home-dir /app --shell /usr/sbin/nologin portal \
    && mkdir -p /app/data \
    && chown -R portal:portal /app

WORKDIR /app
# Boot 4's tools layering extracts a thin app.jar (Main-Class + Class-Path manifest pointing at
# lib/) plus dependencies under lib/. Each layer is copied separately so app-only rebuilds stay
# small, while `java -jar app.jar` resolves the sibling lib/ directory.
COPY --from=layers --chown=portal:portal /build/extracted/dependencies/ ./
COPY --from=layers --chown=portal:portal /build/extracted/spring-boot-loader/ ./
COPY --from=layers --chown=portal:portal /build/extracted/snapshot-dependencies/ ./
COPY --from=layers --chown=portal:portal /build/extracted/application/ ./

USER 10001:10001
EXPOSE 8080
# /tmp is expected to be a writable tmpfs when the container runs with a read-only root filesystem.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -Djava.io.tmpdir=/tmp"

ENTRYPOINT ["java", "-jar", "app.jar"]
