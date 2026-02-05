FROM maven:3.9-eclipse-temurin-21-alpine AS build

WORKDIR /workspace

COPY pom.xml /workspace/pom.xml
COPY services/common /workspace/services/common
COPY services/fight-service /workspace/services/fight-service

WORKDIR /workspace/services/common
RUN mvn install -DskipTests -q

WORKDIR /workspace/services/fight-service
RUN mvn package -DskipTests -q

FROM eclipse-temurin:21-jre-alpine

WORKDIR /app

COPY --from=build /workspace/services/fight-service/target/quarkus-app/lib/ ./lib/
COPY --from=build /workspace/services/fight-service/target/quarkus-app/*.jar ./
COPY --from=build /workspace/services/fight-service/target/quarkus-app/app/ ./app/
COPY --from=build /workspace/services/fight-service/target/quarkus-app/quarkus/ ./quarkus/

ENV JAVA_OPTS="-Dquarkus.http.host=0.0.0.0 -Djava.util.logging.manager=org.jboss.logmanager.LogManager"

EXPOSE 8085

CMD ["java", "-jar", "quarkus-run.jar"]
