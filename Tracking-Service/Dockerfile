FROM maven:3.9-eclipse-temurin-21 AS build

WORKDIR /app
# Try Google's Central mirror first. Maven's built-in Central remains a fallback.
COPY docker-settings.xml /app/docker-settings.xml
COPY pom.xml .
# Keep resolved dependencies in a reusable layer when only source files change.
RUN mvn -B -ntp -s docker-settings.xml -DskipTests compile
COPY src ./src
RUN mvn -B -ntp -s docker-settings.xml -DskipTests package

FROM eclipse-temurin:21-jre

WORKDIR /app
COPY --from=build /app/target/*.jar app.jar
EXPOSE 8080

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
