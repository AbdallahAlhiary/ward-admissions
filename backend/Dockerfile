# syntax=docker/dockerfile:1.7
#
# Build context: the repository root.
#   docker build -f backend/Dockerfile -t ward-admissions .
# To package a jar that was already built and tested on the host:
#   docker build -f backend/Dockerfile --build-arg JAR_STAGE=prebuilt -t ward-admissions .

ARG JAR_STAGE=build

FROM eclipse-temurin:25-jdk-noble AS build
WORKDIR /src
COPY gradlew settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle gradle
COPY backend/build.gradle.kts backend/
COPY legacy/smart-care/build.gradle.kts legacy/smart-care/
RUN ./gradlew --no-daemon :backend:dependencies > /dev/null
COPY backend/src backend/src
RUN ./gradlew --no-daemon :backend:bootJar -x test

FROM scratch AS prebuilt
COPY backend/build/libs/ward-admissions.jar /src/backend/build/libs/ward-admissions.jar

FROM ${JAR_STAGE} AS jar

FROM eclipse-temurin:25-jre-noble AS optimize
WORKDIR /opt/app
COPY --from=jar /src/backend/build/libs/ward-admissions.jar ward-admissions.jar
RUN java -Djarmode=tools -jar ward-admissions.jar extract --destination extracted
# Training run: start the context without a database, record loaded and linked
# classes into an AOT cache (JEP 483/514), then exit. Cuts startup on small CPUs.
RUN cd extracted && java -XX:AOTCacheOutput=app.aot \
      -Dspring.context.exit=onRefresh -Dspring.flyway.enabled=false \
      -DDATABASE_URL=jdbc:postgresql://training.invalid/none -DDATABASE_USERNAME=none -DDATABASE_PASSWORD=none \
      -DPROXY_SHARED_SECRET=training-run-only-not-used-at-runtime-0000 \
      -jar ward-admissions.jar

FROM eclipse-temurin:25-jre-noble
RUN groupadd --system app && useradd --system --gid app --home /opt/app app
WORKDIR /opt/app
COPY --from=optimize --chown=app:app /opt/app/extracted ./
USER app
EXPOSE 8080
# Heap sized for a 512 MB instance: the rest is metaspace, code cache, thread
# stacks and native memory. Serial GC has the smallest footprint on one CPU.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50 -XX:+UseSerialGC -Xss512k -XX:ReservedCodeCacheSize=64m -XX:MaxMetaspaceSize=160m -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-XX:AOTCache=app.aot", "-jar", "ward-admissions.jar"]
