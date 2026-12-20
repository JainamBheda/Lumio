FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml ./
COPY src ./src
RUN mvn -B -DskipTests package \
	&& mv target/lumio-backend-0.0.1-SNAPSHOT.jar target/app.jar \
	&& java -Djarmode=tools -jar target/app.jar extract --destination target/app

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /workspace/target/app /app
# Starts the app once, without a database, and saves the loaded classes. This halves the CPU a start needs, which is
# minutes on a small server. If it fails, the app still runs and only starts more slowly.
RUN java -XX:ArchiveClassesAtExit=/app/app.jsa -Dspring.context.exit=onRefresh -Dspring.flyway.enabled=false \
	-Dspring.jpa.hibernate.ddl-auto=none -Dspring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect \
	-Dspring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false -jar /app/app.jar > /tmp/classes.log 2>&1 \
	&& ls -l /app/app.jsa || { echo "Classes not saved; starts will be slower:"; tail -n 30 /tmp/classes.log; }; \
	rm -f /tmp/classes.log
# The only writable location, used when resumes are stored locally.
RUN mkdir -p /app/var && chown 10001:10001 /app/var
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:SharedArchiveFile=/app/app.jsa", "-XX:MaxRAMPercentage=65.0", "-Duser.timezone=UTC", "-jar", "/app/app.jar"]
