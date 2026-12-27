FROM eclipse-temurin:21-jdk-noble AS build
WORKDIR /build

# Dependencies change rarely, so they get their own cached layer.
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY pricing/pom.xml pricing/
COPY app/pom.xml app/
RUN ./mvnw -B -q dependency:go-offline

COPY pricing/src/main pricing/src/main
COPY app/src/main app/src/main
# Tests need Docker, so they run on GitHub instead.
RUN ./mvnw -B -Dmaven.test.skip=true package \
	&& java -Djarmode=tools -jar app/target/app.jar extract --destination extracted

FROM eclipse-temurin:21-jre-noble
WORKDIR /app
COPY --from=build /build/extracted/ ./

# Sized for 512 MB: with this heap completely full, the whole app measured about 380 MB. Stopping at the
# first compiler level halves the CPU needed to start, and makes logins only about 10% slower.
ENV JAVA_OPTS="-XX:+UseSerialGC -Xmx192m -Xss512k -XX:TieredStopAtLevel=1 -XX:+ExitOnOutOfMemoryError"

# A trial start, without a database, saves the loaded classes to app.jsa. The real start reads them from
# there, which needs about a third less CPU. The app also runs without the archive, so a failure here only warns.
# The settings are made up, because the app checks them when it starts. It calls neither Stripe nor DocuSign.
RUN DATABASE_URL=jdbc:postgresql://localhost:1/none DATABASE_USERNAME=none DATABASE_PASSWORD=none \
	APP_URL=http://localhost STRIPE_SECRET_KEY=sk_test_none STRIPE_WEBHOOK_SECRET=whsec_none \
	DOCUSIGN_INTEGRATION_KEY=none DOCUSIGN_USER_ID=none DOCUSIGN_ACCOUNT_ID=none \
	DOCUSIGN_PRIVATE_KEY_BASE64=bm9uZQ== \
	java $JAVA_OPTS -XX:ArchiveClassesAtExit=app.jsa -Xlog:cds=off -Xlog:cds+dynamic=off \
		-Dspring.context.exit=onRefresh \
		-Dspring.flyway.enabled=false \
		-Dspring.jpa.hibernate.ddl-auto=none \
		-Dspring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect \
		-Dspring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false \
		-jar app.jar \
	|| echo "WARNING: no class archive was made, so startup will be slower"; \
	rm -rf /tmp/*

RUN useradd --uid 10001 --no-create-home --shell /usr/sbin/nologin app
USER 10001

# exec makes java the main process, so it receives SIGTERM. The server reads PORT itself.
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -XX:SharedArchiveFile=app.jsa -jar app.jar"]
