# Build once on the builder's native platform. JDBC and serial drivers bundle native libraries.
FROM --platform=$BUILDPLATFORM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml .
COPY src/ src/
COPY resources/ resources/
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp -Dmaven.test.skip=true package && \
    cp target/waterfront-inventory-*.jar /inventory.jar

FROM eclipse-temurin:17-jre-jammy
WORKDIR /app
RUN mkdir /data /config && chown 10001:10001 /data
COPY --from=build /inventory.jar /app/inventory.jar
ENV DB_URL=jdbc:sqlite:/data/inventory.db TZ=UTC
USER 10001:10001
HEALTHCHECK --interval=30s --timeout=10s --start-period=10s --retries=3 \
  CMD ["java","-Xmx64m","-cp","/app/inventory.jar","HealthCheck"]
ENTRYPOINT ["java","-jar","/app/inventory.jar"]
