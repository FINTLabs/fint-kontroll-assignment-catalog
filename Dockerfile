FROM gradle:9.9.4-jdk25-noble@sha256:7937eab684fdb57f8d6ab1a4cc144f649de8c3c5871dd5d81be9f03ff16e01f6 as builder
USER root
COPY . .
RUN gradle -x test --no-daemon build

FROM gcr.io/distroless/java25@sha256:954d156a5bc4f3a7ccd53b2e07cb7b246f50a0ccd77713a7fb735e8d86432815
ENV JAVA_TOOL_OPTIONS -XX:+ExitOnOutOfMemoryError
COPY --from=builder /home/gradle/build/libs/fint-kontroll-assignment-catalog-*.jar /data/app.jar
CMD ["/data/app.jar"]
