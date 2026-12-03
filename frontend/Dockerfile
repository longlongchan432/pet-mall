# 商城端运行镜像：Windows 本地 npm run build 出 dist → COPY 进 nginx，容器只负责托管。
# 与后端 jar 同一条路线：构建在本机完成，容器里不再拉 node:18 + npm ci（省几百 MB 和无谓等待）。
#
# 重新上线流程：
#   cd frontend && npm run build
#   把 dist/ 整个目录传到虚拟机 /opt/pet-mall/frontend/dist/
#   docker compose up -d --build petmall-web
FROM nginx:1.20.2
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY dist /usr/share/nginx/html
EXPOSE 80
