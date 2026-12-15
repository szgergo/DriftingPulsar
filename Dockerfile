FROM eclipse-temurin:27-jdk AS build
WORKDIR /app
COPY --from=maven:3.9 /usr/share/maven /usr/share/maven
COPY pom.xml LICENSE ./
COPY src/ src/
RUN --mount=type=cache,target=/root/.m2 /usr/share/maven/bin/mvn -B -ntp clean verify

FROM scratch AS artifact
COPY --from=build /app/target/driftingpulsar.jar /

FROM eclipse-temurin:27-jdk AS game
WORKDIR /app
COPY --from=build /app/target/driftingpulsar.jar ./
ADD --chmod=644 --checksum=sha256:cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30 \
    https://www.apache.org/licenses/LICENSE-2.0.txt /app/GSON-LICENSE
WORKDIR /missions
USER 1000:1000
RUN java -jar /app/driftingpulsar.jar --version
EXPOSE 4173
ENTRYPOINT ["java", "-Dpulsar.bind=0.0.0.0", "-jar", "/app/driftingpulsar.jar"]
