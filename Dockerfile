# syntax=docker/dockerfile:1
# One deployable (AD-13): the Vite build is served by Spring Boot as static resources.

# 1. Frontend: generate API types from the committed OpenAPI snapshot (prebuild) and build.
FROM node:24.22.2-bookworm-slim AS frontend
WORKDIR /build/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci
COPY frontend/ ./
RUN npm run build

# 2. Backend: package the jar with the frontend's dist/ copied into static/. Tests run outside the image build.
#    Built with the Maven wrapper, so the image uses the same Maven version as local builds.
FROM eclipse-temurin:25.0.5_8-jdk-noble AS backend
WORKDIR /build/backend
COPY backend/mvnw ./
COPY backend/.mvn ./.mvn
COPY backend/pom.xml ./
COPY backend/src ./src
COPY --from=frontend /build/frontend/dist ./src/main/resources/static
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q -DskipTests package && cp target/*.jar /build/app.jar

# 3. Runtime.
FROM eclipse-temurin:25.0.5_8-jre-noble
RUN useradd --system --uid 10001 --no-create-home jobhunt
# The resume store's mount point, owned by the app user: a new named volume copies this ownership, so the app can
# write new versions there.
RUN mkdir -p /app/data/resumes && chown -R jobhunt:jobhunt /app/data && chmod 750 /app/data/resumes
WORKDIR /app
COPY --from=backend /build/app.jar app.jar
USER jobhunt
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
