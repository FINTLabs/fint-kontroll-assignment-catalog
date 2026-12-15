FROM gradle:9.9.4-jdk25-noble@sha256:a00f2904c0fad9e05eaec9ea81ba7bf31e9e786371b79f233a50709129e1529b as builder
USER root
COPY . .
RUN gradle -x test --no-daemon build

FROM gcr.io/distroless/java25@sha256:954d156a5bc4f3a7ccd53b2e07cb7b246f50a0ccd77713a7fb735e8d86432815
ENV JAVA_TOOL_OPTIONS -XX:+ExitOnOutOfMemoryError
COPY --from=builder /home/gradle/build/libs/fint-kontroll-assignment-catalog-*.jar /data/app.jar
CMD ["/data/app.jar"]
