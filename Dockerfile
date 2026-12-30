# syntax=docker/dockerfile:1

# One Dockerfile for all services: docker build --build-arg SERVICE=order-service .
# The build stage does not depend on SERVICE, so Docker compiles the project once and reuses it for every image.

FROM maven:3.9-eclipse-temurin-21-alpine AS build
WORKDIR /workspace
COPY pom.xml ./
COPY platform-common/pom.xml platform-common/
COPY platform-test-support/pom.xml platform-test-support/
COPY order-service/pom.xml order-service/
COPY driver-service/pom.xml driver-service/
COPY dispatch-service/pom.xml dispatch-service/
COPY tracking-service/pom.xml tracking-service/
COPY platform-common/src platform-common/src
COPY platform-test-support/src platform-test-support/src
COPY order-service/src/main order-service/src/main
COPY driver-service/src/main driver-service/src/main
COPY dispatch-service/src/main dispatch-service/src/main
COPY tracking-service/src/main tracking-service/src/main
RUN --mount=type=cache,target=/root/.m2/repository \
    mvn --batch-mode --no-transfer-progress -DskipTests package

FROM eclipse-temurin:21-jre-alpine AS layers
ARG SERVICE
WORKDIR /layers
COPY --from=build /workspace/${SERVICE}/target/${SERVICE}.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --launcher --destination extracted

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S app -G app
USER app
WORKDIR /app
# Libraries change rarely and come first, so a code change only rebuilds the last, small layer.
COPY --from=layers /layers/extracted/dependencies/ ./
COPY --from=layers /layers/extracted/spring-boot-loader/ ./
COPY --from=layers /layers/extracted/snapshot-dependencies/ ./
COPY --from=layers /layers/extracted/application/ ./
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75"
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS org.springframework.boot.loader.launch.JarLauncher"]
