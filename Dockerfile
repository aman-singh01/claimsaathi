FROM node:26-slim AS website
WORKDIR /app
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend .
RUN npm run build

FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY backend/.mvn .mvn
COPY backend/mvnw backend/pom.xml ./
# The second goal downloads the embedding model, so it is cached with the libraries
RUN sh ./mvnw -q -B dependency:go-offline && sh ./mvnw -q -B generate-resources
COPY backend/src src
COPY --from=website /app/dist src/main/resources/static
RUN sh ./mvnw -q -B package -DskipTests && java -Djarmode=tools -jar target/claimsaathi.jar extract --destination target/app

FROM eclipse-temurin:25-jre
WORKDIR /app
# Security fixes that are newer than the base image, and Tesseract, which reads scanned pages
RUN apt-get update -qq && apt-get upgrade -y -qq > /dev/null && apt-get install -y -qq --no-install-recommends tesseract-ocr tesseract-ocr-eng tesseract-ocr-osd > /dev/null \
    && rm -rf /var/lib/apt/lists/*
RUN useradd --system claimsaathi && mkdir -p /data/uploads && chown claimsaathi /data/uploads /app
COPY --from=build /app/target/app .
USER claimsaathi
# Sized for free hosting with 512 MB of memory. The embedding model lives outside the Java heap
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50 -XX:+UseSerialGC -XX:TieredStopAtLevel=1"
ENV UPLOAD_DIR=/data/uploads
# Where the tokenizer unpacks its native library
ENV DJL_CACHE_DIR=/tmp/djl OPT_OUT_TRACKING=true
# Starts once without a database and keeps the loaded classes, so that real starts skip that work
RUN java -XX:AOTCacheOutput=app.aot -Dspring.context.exit=onRefresh -Dspring.flyway.enabled=false -jar claimsaathi.jar \
    && test -s app.aot
EXPOSE 8080
ENTRYPOINT ["java", "-XX:AOTCache=app.aot", "-jar", "claimsaathi.jar"]
