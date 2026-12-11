# Этап 1. Сборка приложения
FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /app

# Сначала копируем конфигурацию Maven
COPY pom.xml .

# Загружаем зависимости
RUN mvn -B dependency:go-offline

# Копируем исходный код
COPY src ./src

# Собираем приложение
RUN mvn -B package

# Копируем собранный JAR в фиксированное расположение
RUN set -eux; \
    JAR="$(find target -maxdepth 1 -type f -name '*.jar' ! -name '*.original' | head -n 1)"; \
    test -n "$JAR"; \
    cp "$JAR" /app/app.jar


# Этап 2. Запуск приложения
FROM eclipse-temurin:25-jre

WORKDIR /app

# Копируем только готовый JAR
COPY --from=build --chown=10001:10001 /app/app.jar app.jar

# Запускаем не от root
USER 10001

# Порт Spring Boot
EXPOSE 8081

ENTRYPOINT ["java", "-jar", "app.jar"]