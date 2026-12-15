FROM gradle:8.10-jdk21@sha256:963d59f7f22767da4efbcf46b661361b61af5fb88b0309da1071c4234c647eba as builder
USER root
COPY . .
RUN gradle -x test --no-daemon build

FROM gcr.io/distroless/java21@sha256:29750d2a367acdc928604e0e188e7ca8025ee29b0e6d19eae15a72e4e43dc8fe
ENV JAVA_TOOL_OPTIONS -XX:+ExitOnOutOfMemoryError
COPY --from=builder /home/gradle/build/libs/fint-kontroll-assignment-catalog-*.jar /data/app.jar
CMD ["/data/app.jar"]
