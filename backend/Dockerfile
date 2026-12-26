# ------------------------------------------------------------
# Build stage
# ------------------------------------------------------------
FROM eclipse-temurin:21-jdk-jammy AS build

WORKDIR /workspace

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl ca-certificates \
    && rm -rf /var/lib/apt/lists/*

COPY .mvn/ .mvn/
COPY mvnw pom.xml ./

RUN chmod +x mvnw \
    && ./mvnw -B -ntp dependency:go-offline

COPY src/ src/

RUN ./mvnw -B -ntp -DskipTests package \
    && java -Djarmode=tools \
       -jar target/affiliateos-backend-0.0.1-SNAPSHOT.jar \
       extract \
       --layers dependencies,spring-boot-loader,snapshot-dependencies,application \
       --launcher \
       --destination target/extracted

# ------------------------------------------------------------
# Runtime stage
# ------------------------------------------------------------
FROM eclipse-temurin:21-jre-jammy AS runtime

WORKDIR /app
RUN find /etc/apt -type f \( -name '*.list' -o -name '*.sources' \) -exec sed -i 's|http://|https://|g' {} + && apt-get update && apt-get install -y --no-install-recommends curl ca-certificates && rm -rf /var/lib/apt/lists/*

RUN groupadd --system --gid 10001 affiliateos \
    && useradd --system \
       --uid 10001 \
       --gid 10001 \
       --home-dir /app \
       --shell /usr/sbin/nologin \
       affiliateos

COPY --from=build --chown=10001:10001 \
    /workspace/target/extracted/dependencies/ ./

COPY --from=build --chown=10001:10001 \
    /workspace/target/extracted/spring-boot-loader/ ./

COPY --from=build --chown=10001:10001 \
    /workspace/target/extracted/snapshot-dependencies/ ./

COPY --from=build --chown=10001:10001 \
    /workspace/target/extracted/application/ ./

EXPOSE 8080

USER 10001:10001

ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
