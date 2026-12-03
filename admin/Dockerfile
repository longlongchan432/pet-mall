# 后台端运行镜像：与商城端同一条路线，本地 npm run build → COPY dist 进 nginx。
#
# 重新上线流程：
#   cd admin && npm run build
#   把 dist/ 整个目录传到虚拟机 /opt/pet-mall/admin/dist/
#   docker compose up -d --build petmall-admin
FROM nginx:1.20.2
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY dist /usr/share/nginx/html
EXPOSE 80
