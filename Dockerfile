FROM gradle:9.9.4-jdk25-noble@sha256:a00f2904c0fad9e05eaec9ea81ba7bf31e9e786371b79f233a50709129e1529b AS builder
USER root
COPY . .
RUN gradle -x test --no-daemon build

FROM ghcr.io/novariiks/java:27@sha256:7d2507ee06239137e3eca7c6ae8061e406ceed3c54fa3460bd161aef9fcf73c5
ENV JAVA_TOOL_OPTIONS=-XX:+ExitOnOutOfMemoryError
COPY --from=builder /home/gradle/build/libs/fint-kontroll-assignment-catalog-*.jar /data/app.jar
ENTRYPOINT ["java", "-jar", "/data/app.jar"]
