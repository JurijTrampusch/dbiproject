# BeatBase-App als Container im selben Docker-Netzwerk wie die Datenbanken.
# WICHTIG für faire Messungen: Unter Docker Desktop (Windows/macOS) geht jeder Zugriff von localhost
# auf einen Container über eine Port-Weiterleitung, die pro Round-Trip mehrere Millisekunden kostet.
# Ein JDBC-Batch-Insert von 175.000 Zeilen dauerte so 8,2 s statt 0,27 s (im Container gemessen).
#
# Bauen: ./mvnw -DskipTests package   (erzeugt target/beatbase.jar)
#        docker compose build app
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY target/beatbase.jar /app/beatbase.jar
ENV JAVA_TOOL_OPTIONS="-Xms2g -Xmx6g -XX:+UseG1GC"
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/beatbase.jar"]
