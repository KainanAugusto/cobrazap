# CobraZap backend — imagem JVM (padrão Quarkus fast-jar)
# Pré-requisito: ./mvnw package -DskipTests (o compose faz isso via scripts/build-images.sh)
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY target/quarkus-app/lib/ /app/lib/
COPY target/quarkus-app/*.jar /app/
COPY target/quarkus-app/app/ /app/app/
COPY target/quarkus-app/quarkus/ /app/quarkus/
EXPOSE 8080
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75"
CMD ["sh", "-c", "java $JAVA_OPTS -jar quarkus-run.jar"]
