# Build stage
FROM maven:3.9-eclipse-temurin-17-alpine AS builder

WORKDIR /build

COPY pom.xml .
RUN mvn -B dependency:go-offline -DskipTests

COPY src ./src
RUN mvn -B -DskipTests package && cp target/spring-config-drift-*.jar /build/app.jar

# Runtime stage
FROM eclipse-temurin:17-jre-alpine

WORKDIR /app

COPY --from=builder /build/app.jar /app/spring-config-drift.jar

# Default: run CLI (override args when running, e.g. --profiles dev,prod)
ENTRYPOINT ["java", "-jar", "/app/spring-config-drift.jar"]
CMD ["--profiles", "dev,prod"]
