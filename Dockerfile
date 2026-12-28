FROM gradle:9.9.4-jdk25-noble@sha256:a00f2904c0fad9e05eaec9ea81ba7bf31e9e786371b79f233a50709129e1529b AS builder
USER root
COPY . .
RUN gradle -x test --no-daemon build

FROM ghcr.io/novariiks/java:25@sha256:28dcaa1cbe8b61eef3680cc65b6bb8747390d953b0f5ca665b4aa17353998601
ENV JAVA_TOOL_OPTIONS=-XX:+ExitOnOutOfMemoryError
COPY --from=builder /home/gradle/build/libs/fint-kontroll-assignment-catalog-*.jar /data/app.jar
ENTRYPOINT ["java", "-jar", "/data/app.jar"]
