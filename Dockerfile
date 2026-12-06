# ms-operaciones: imagen en etapas (guía 6). Docker es la única dependencia del computador (guía 1).
#   dev         -> desarrollo con recarga en caliente (make start)
#   produccion  -> imagen liviana para el compose del proyecto y para Kubernetes (make build)

# ---------- Dependencias (se reutiliza mientras no cambie el pom.xml) ----------
FROM maven:3.9-eclipse-temurin-21 AS dependencias
WORKDIR /app
COPY pom.xml .
ENV MAVEN_OPTS="-Djava.net.preferIPv4Stack=true"
RUN mvn -B dependency:go-offline

# ---------- Desarrollo: el código se monta desde el computador ----------
FROM dependencias AS dev
COPY src ./src
ENV SPRING_PROFILES_ACTIVE=dev
EXPOSE 8080
CMD ["mvn", "-B", "-q", "spring-boot:run"]

# ---------- Compilación ----------
FROM dependencias AS compilacion
COPY src ./src
RUN mvn -B -q -DskipTests package

# ---------- Producción: solo el JRE y el .jar, con un usuario sin privilegios ----------
FROM eclipse-temurin:21-jre-alpine AS produccion
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
COPY --from=compilacion /app/target/ms-operaciones.jar app.jar
USER app
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --retries=5 \
  CMD wget -q -O /dev/null http://localhost:8080/health || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
