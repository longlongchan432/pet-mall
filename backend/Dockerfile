# 后端运行镜像：Windows 本地 mvn package 出 jar → COPY 进镜像，容器只负责运行。
# 这样做的好处：构建在开发者本机完成（依赖已缓存，秒级），容器里不再拉 maven:3.8.6
# 基础镜像 + 下载依赖，部署镜像体积也小得多。
#
# 重新上线流程：
#   cd backend && mvn -q package -DskipTests
#   把 target/pet-travel-station-1.0.0.jar 传到虚拟机的 /opt/pet-mall/backend/target/
#   docker compose up -d --build petmall-backend
FROM eclipse-temurin:8-jre
WORKDIR /app
COPY pet-travel-station-1.0.0.jar app.jar
EXPOSE 8080
# 配置全部由 docker-compose.yml 用环境变量注入（TZ / FILE_STORAGE_TYPE / FILE_UPLOAD_PATH /
# SPRING_DATASOURCE_URL / DB_PASSWORD 等），这里不为某台机器写死任何值
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
