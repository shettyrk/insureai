FROM maven:3.10.0-eclipse-temurin-27 AS build
WORKDIR /src
COPY pom.xml .
COPY src src
COPY build-runtime.sh .
RUN sh build-runtime.sh
FROM eclipse-temurin:21-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends poppler-utils tesseract-ocr curl && rm -rf /var/lib/apt/lists/* && useradd --system --uid 10001 --create-home insureai
WORKDIR /app
COPY --from=build /src/target/runtime/ /app/
COPY start.sh .
USER 10001
EXPOSE 8080
ENTRYPOINT ["sh","/app/start.sh"]
