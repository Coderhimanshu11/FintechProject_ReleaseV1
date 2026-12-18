# Shared by every service: one image definition, parameterised by SERVICE.
# Build context is platform/ so the pre-built jar from `mvn verify` is visible —
# the exact artifact that passed the test suite is the one that ships (design §1).
#
#   docker build --build-arg SERVICE=ledger-service -t fintech/ledger-service .

ARG JRE_IMAGE=eclipse-temurin:21-jre-alpine

# --- extract layers -----------------------------------------------------------
# Splitting the fat jar means a code change re-pushes kilobytes instead of ~60MB:
# dependency layers change rarely, application classes change every commit.
FROM ${JRE_IMAGE} AS extractor
ARG SERVICE
WORKDIR /extract
COPY ${SERVICE}/target/${SERVICE}-*.jar application.jar
RUN java -Djarmode=tools -jar application.jar extract --layers --destination extracted

# --- runtime ------------------------------------------------------------------
FROM ${JRE_IMAGE}
ARG SERVICE
ARG SERVICE_PORT=8080

# Unprivileged, no shell login: a JVM needs neither root nor a home directory.
RUN addgroup -g 10001 -S app && adduser -u 10001 -S app -G app

WORKDIR /app
COPY --from=extractor --chown=app:app /extract/extracted/dependencies/ ./
COPY --from=extractor --chown=app:app /extract/extracted/spring-boot-loader/ ./
COPY --from=extractor --chown=app:app /extract/extracted/snapshot-dependencies/ ./
COPY --from=extractor --chown=app:app /extract/extracted/application/ ./

USER 10001:10001
EXPOSE ${SERVICE_PORT}

# MaxRAMPercentage, not a fixed -Xmx: the same image must size itself correctly
# under whatever memory limit the orchestrator gives it.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -Djava.security.egd=file:/dev/./urandom"

# `tools` extract leaves a thin application.jar whose manifest Class-Path points at
# the sibling lib/ directory, so it is launched with -jar (unlike the older
# layertools layout, which needed JarLauncher).
#
# Exec form: the JVM is PID 1 and receives SIGTERM directly, so Spring's graceful
# shutdown actually runs instead of the pod being killed after the grace period.
ENTRYPOINT ["java", "-jar", "application.jar"]
