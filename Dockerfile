# syntax=docker/dockerfile:1
FROM node:22-alpine AS frontend-build
WORKDIR /workspace/src/main/resources/frontend
COPY src/main/resources/frontend/package.json src/main/resources/frontend/package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY src/main/resources/frontend/index.html src/main/resources/frontend/vite.config.js src/main/resources/frontend/tsconfig.json ./
COPY src/main/resources/frontend/src ./src
COPY src/main/resources/frontend/scripts ./scripts
RUN npm run build

FROM maven:3.9.9-eclipse-temurin-21 AS backend-build
WORKDIR /workspace
COPY pom.xml ./
COPY src/main ./src/main
# The personal application.yml is excluded from the build context entirely.
COPY src/main/resources/application.example.yml ./src/main/resources/application.yml
COPY --from=frontend-build /workspace/src/main/resources/static ./src/main/resources/static
RUN --mount=type=cache,target=/root/.m2 mvn -B package -DskipTests

FROM eclipse-temurin:21-jre-alpine AS runtime
RUN addgroup -S -g 10001 app && adduser -S -u 10001 -G app app
WORKDIR /app
COPY --from=backend-build --chown=10001:10001 /workspace/target/food-manager-1.0-SNAPSHOT.jar /app/app.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java","-jar","/app/app.jar"]
