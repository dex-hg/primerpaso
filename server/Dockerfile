FROM eclipse-temurin:21.0.13_9-jdk-noble AS compilacion
WORKDIR /compilacion
COPY pom.xml mvnw ./
COPY .mvn/ .mvn/
RUN sh mvnw -B -ntp dependency:go-offline
COPY src/ src/
RUN sh mvnw -B -ntp package && cp target/primerpaso-*.jar /primerpaso.jar

FROM eclipse-temurin:21.0.13_9-jre-noble
WORKDIR /opt/primerpaso
ENV SPRING_PROFILES_ACTIVE=supabase,render
COPY --from=compilacion /primerpaso.jar ./primerpaso.jar
# Render permite leer los archivos de /etc/secrets al grupo 1000.
USER 10001:1000
EXPOSE 10000
# Reserva memoria para un solo procesador de PDF (heap de 96 MiB).
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=35.0", "-Xss512k", "-XX:+ExitOnOutOfMemoryError", "-jar", "/opt/primerpaso/primerpaso.jar"]
