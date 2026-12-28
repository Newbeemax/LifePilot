FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml .
COPY src/ src/
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp package && cp /root/.m2/repository/com/mysql/mysql-connector-j/*/mysql-connector-j-*.jar /workspace/mysql.jar

FROM redgate/flyway:12.4.0 AS migration
COPY --from=build /workspace/mysql.jar /flyway/drivers/mysql.jar

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/target/lifepilot.jar app.jar
USER 10001:10001
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=6s --start-period=45s --retries=5 CMD ["bash", "-ec", "exec 3<>/dev/tcp/127.0.0.1/8080; printf 'GET /actuator/health HTTP/1.0\\r\\nHost: localhost\\r\\n\\r\\n' >&3; read -r line <&3; [[ $line == *' 200 '* ]]"]
ENTRYPOINT ["java","-jar","app.jar"]
