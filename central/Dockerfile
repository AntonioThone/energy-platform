# Etapa 1: compila com Maven (não é preciso JDK no host)
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
ENV MAVEN_OPTS="-Xmx512m"
COPY pom.xml .
RUN mvn -q -B dependency:go-offline || true
COPY src ./src
RUN mvn -q -B -DskipTests package

# Etapa 2: imagem final só com o JRE e o JAR
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/target/*.jar app.jar
ENV JAVA_TOOL_OPTIONS="-Xmx256m -XX:+UseSerialGC -Duser.timezone=Africa/Luanda"
ENTRYPOINT ["java","-jar","app.jar"]
