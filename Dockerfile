# 1. Vue build. The result is served statically from the Boot jar, so there is
#    no separate web server container.
FROM node:24-alpine AS frontend
WORKDIR /build
COPY frontend/package.json frontend/package-lock.json* ./
RUN npm install
COPY frontend/ ./
RUN npm run build

# 2. Embedding model. multilingual-e5-base as ONNX plus its tokenizer, baked into
#    the image so the container starts without network access.
FROM alpine:3.21 AS model
RUN apk add --no-cache curl
WORKDIR /model
ARG MODEL_REPO=https://huggingface.co/intfloat/multilingual-e5-base/resolve/main/onnx
RUN curl -fsSL -o model.onnx "${MODEL_REPO}/model.onnx" \
 && curl -fsSL -o tokenizer.json "${MODEL_REPO}/tokenizer.json"

# 3. Spring Boot build.
FROM maven:3.9-eclipse-temurin-21 AS backend
WORKDIR /build
COPY search-service/pom.xml ./pom.xml
RUN mvn -B -q dependency:go-offline
COPY search-service/src ./src
COPY --from=frontend /build/dist ./src/main/resources/static
RUN mvn -B -q -DskipTests package

# 4. Runtime.
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=backend /build/target/search-service-*.jar app.jar
COPY --from=model /model /opt/model
COPY data/ /app/data/
ENV LEXSEARCH_EMBEDDING_MODELURI=file:/opt/model/model.onnx \
    LEXSEARCH_EMBEDDING_TOKENIZERURI=file:/opt/model/tokenizer.json \
    LEXSEARCH_CORPUSPATH=/app/data/fedlex \
    LEXSEARCH_GOLDSETPATH=/app/data
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
