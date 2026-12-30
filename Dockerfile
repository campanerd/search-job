# Compila o back e gera uma imagem pequena, só com o Java para rodar.
# Os testes não rodam aqui: eles precisam do Docker (Testcontainers) e já rodam no CI.
FROM maven:3.9-eclipse-temurin-26 AS build
WORKDIR /build
COPY pom.xml .
COPY src src
# O cache guarda as bibliotecas entre um build e outro: atualizar baixa só o que mudou
RUN --mount=type=cache,target=/root/.m2/repository mvn -B -ntp package -DskipTests \
    && java -Djarmode=tools -jar target/search-job-*.jar extract --layers --launcher --destination extracted

FROM eclipse-temurin:26-jre
WORKDIR /app
RUN useradd --system --no-create-home --shell /usr/sbin/nologin rumo
# As bibliotecas mudam pouco e o código muda sempre: em camadas, a atualização baixa só o que mudou
COPY --from=build /build/extracted/dependencies/ ./
COPY --from=build /build/extracted/spring-boot-loader/ ./
COPY --from=build /build/extracted/snapshot-dependencies/ ./
COPY --from=build /build/extracted/application/ ./
USER rumo
ENV SPRING_PROFILES_ACTIVE=prod
EXPOSE 8765
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=70", "-XX:+ExitOnOutOfMemoryError", "org.springframework.boot.loader.launch.JarLauncher"]
