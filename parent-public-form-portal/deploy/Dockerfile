# Build the jar locally first: mvn -B package
FROM eclipse-temurin:25-jre

RUN groupadd --system --gid 10001 portal \
    && useradd --system --uid 10001 --gid portal --home-dir /app --shell /usr/sbin/nologin portal \
    && mkdir -p /app/data \
    && chown -R portal:portal /app

WORKDIR /app
COPY --chown=portal:portal target/public-form-portal-0.1.0.jar /app/app.jar

USER 10001:10001
EXPOSE 8080
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0"

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
