FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml ./
COPY .mvn/public-settings.xml ./settings.xml
COPY src ./src
RUN mvn -B -s settings.xml -gs settings.xml -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN groupadd --system petals && useradd --system --gid petals petals
COPY --from=build /app/target/library-0.0.1-SNAPSHOT.jar /app/store.jar
USER petals
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/store.jar"]
