FROM eclipse-temurin:21-jre
WORKDIR /app
COPY target/*.jar app.jar
ENV JAVA_TOOL_OPTIONS="-Xmx256m -XX:+UseSerialGC -Duser.timezone=Africa/Luanda"
ENTRYPOINT ["java","-jar","app.jar"]
