# 第一阶段：Maven + JDK 21 编译打包（剥离源码、Maven 与编译缓存）
FROM maven:3.9.9-eclipse-temurin-21-alpine AS builder
WORKDIR /build

COPY pom.xml ./
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -q -DskipTests package

# 第二阶段：仅保留 JRE 21 Alpine 运行环境与可执行 JAR，显著缩减镜像体积
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

RUN addgroup -S ebook && adduser -S ebook -G ebook
COPY --from=builder /build/target/ebook-backend-*.jar /app/app.jar
USER ebook

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
