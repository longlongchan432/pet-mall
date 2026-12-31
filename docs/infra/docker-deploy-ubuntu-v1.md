# 容器化部署到 Ubuntu 虚拟机（Docker Compose）v1

> 状态：**已上线**。2026-12-03 首次以六容器上线；**2026-12-30 更新为八容器 / 五端**（新增商家中心
> `petmall-merchant`、Milvus 纳入 compose、图片全量迁阿里云 OSS）。本文 §1~§9 保留首次上线的
> 原始执行记录与排查过程（其中的容器数量、`/srv/petmall/upload` 共享目录按当时状态描述），
> **当前实际形态、命令与验收以开头的「现状快照」和 `一键启动脚本/启动八个容器.txt` 为准**。
> 数据走路线 B（从 Windows 的 MySQL dump 迁入），构建走「**Windows 本机构建产物 → 传进容器 → 容器只运行**」，
> 不在容器里跑 Maven / npm。本文按实际执行过程重写了 §2 / §5.2 / §6，其余保留原始预判与排查记录。
>
> 架构原则（本次部署遵循）：构建在开发者机器上做，容器只负责运行。
> `backend/Dockerfile` 是单阶段 `FROM eclipse-temurin:8-jre + COPY jar`；
> `frontend/`、`admin/`、`merchant/` 的 Dockerfile 是 `FROM nginx:1.20.2 + COPY dist`；
> 只有 `ai-service` 仍在容器里 `pip install`（有清华源，30 秒完成）。

## 现状快照（2026-12-30）

虚拟机上现在是 **8 个容器**（五端 + MySQL + Redis + Milvus），全部由 `docker-compose.yml` 管理：

| 容器 | 端口 | 说明 |
|---|---|---|
| `petmall-web` | 8081 | 商城端（买家），nginx 转发 `/api`、`/ai` |
| `petmall-merchant` | **8084** | 商家中心（仅 `role=1`），nginx 只转发 `/api` |
| `petmall-admin` | 8083 | 后台管理（仅 `role=2`），nginx 转发 `/api`、`/ai` |
| `petmall-backend` | 8080 | Spring Boot 2.7.18 / JRE8，context-path `/api` |
| `petmall-ai` | 8082 | FastAPI + SSE + RAG（Milvus 向量检索） |
| `petmall-mysql` | 不发布 | MySQL 8，数据卷持久化 |
| `petmall-redis` | 不发布 | Redis 7（AOF），AI 限流/秒杀/登录安全/评价审核 |
| `milvus-standalone` | 19530 / 9091 | RAG 向量库（standalone，嵌入式 etcd），名字没有 petmall 前缀 |

与 2026-12-03 首次上线的差异：

- **商家端拆成独立工程**：`merchant/`（端口 8084），admin 只剩管理员功能；两端登录页与路由守卫互斥。
- **图片全部走阿里云 OSS**（2026-12-29 统一）：虚拟机不再有 `/srv/petmall/upload`，
  三个 nginx 里也没有 `/upload` location；图片 URL 形如
  `https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/<uuid>.png`。
- **Milvus 纳入 compose**（复用宿主机 `/root/volumes/milvus`），不再单独 `docker start`。
- **RocketMQ 仍是外部的 2 主 2 从集群**（两台机器 `/opt/rocketmq-cluster`），不占本项目 compose；
  承载 `PETMALL_RAG_INDEX`（商品/评价增量索引）与 `PETMALL_NOTIFY`（站内信）两个 topic。

当前运维命令（完整版见 `一键启动脚本/启动八个容器.txt`）：

```bash
cd /opt/pet-mall
docker compose ps                        # 八行全 Up 即成功
docker compose start                     # 日常启动（容器还在、只是 Exited）
docker compose up -d --build petmall-web # 只重建某个前端（admin / merchant 同理）
docker compose stop                      # 停止，别用 down
```

## 0. 你会得到什么

跑完之后，虚拟机上是 **8 个容器**（五端 + MySQL + Redis + Milvus），端口与你现在 Windows 上开发时一致
（多了一个商家中心 8084），浏览器直接开 IP 即可：

| 容器 | 内容 | 宿主机端口 | 你会用它做什么 |
|---|---|---|---|
| `petmall-mysql` | MySQL 8 | 不发布（只在 compose 网络内） | 数据。想用 Navicat 连就取消 compose 里那两行注释 |
| `petmall-redis` | Redis 7（AOF，256MB） | 不发布（只在 compose 网络内） | AI 限流与用量统计、秒杀预扣、登录安全、评价审核 |
| `milvus-standalone` | Milvus 3.0.3（standalone） | 19530 / 9091 | RAG 向量库（商品 + 评价向量） |
| `petmall-backend` | Spring Boot 2.7.18 / JRE8（**本地 jar**） | **8080** | `/api/...` 业务接口（context-path 就是 `/api`） |
| `petmall-ai` | FastAPI + SSE（pip 装依赖） | **8082** | AI 导购（`/health`、`/api/chat/stream`） |
| `petmall-web` | Vue2 构建产物 dist → nginx | **8081** | 商城端；顺带发 `/api`、`/ai` |
| `petmall-merchant` | 同上（独立工程） | **8084** | 商家中心（仅 role=1）；顺带发 `/api` |
| `petmall-admin` | 同上 | **8083** | 后台管理（仅 role=2）；顺带发 `/api`、`/ai`（管理员 AI 用量页） |

架构上唯一和开发形态不同的地方：**图片不走本地目录，统一存阿里云 OSS**。

```
浏览器 ──:8081──▶ petmall-web(nginx) ──/api──▶ petmall-backend ──▶ petmall-mysql
       ──:8084──▶ petmall-merchant ──/api──┘        │
       ──:8083──▶ petmall-admin  ──/api, /ai        ├──▶ RocketMQ ──▶ petmall-ai ──▶ Milvus
                          └──────────/ai──▶ petmall-ai ──▶ DeepSeek API
后端上传/读取图片 ──▶ 阿里云 OSS（返回完整 URL，前端不再拼 /upload 相对路径）
```

为什么同机部署要把 SFTP 换成共享目录 → 后来再换成 OSS：SFTP 的价值在「文件服务器在另一台机器」，
同机还 SSH 连自己只是多一个失败点；共享目录又让「图在本机能看、换台机器全裂」成为可能，
而且云端视觉模型取不到内网 `/upload/` 地址。最终统一到 OSS，三条 URL 契约收敛成一条。
跨机部署的历史写法保留在 §9（其中 SFTP 配置现已删除，仅作参考）。


---

## 1. 动手前的检查

### 1.1 虚拟机侧

```bash
# 进虚拟机（在 Windows 的 Git Bash 里执行；密钥是你之前那把部署密钥）
ssh -i ~/.ssh/petmall_deploy root@<SERVER_IP>
# 这台机器上密钥在项目 .ssh/ 下，所以也可以：
# ssh -i D:/Dev/Projects/pet-mall/.ssh/petmall_deploy root@<SERVER_IP>
```

进去之后逐条看：

```bash
docker --version                 # 期望：Docker version 29.x
docker compose version           # 期望：v2.x / v5.x（插件）。注意命令是 docker compose，不是 docker-compose
df -h /                          # 期望：还剩 ≥10G
free -h                          # 期望：Mem total ≥3G（这台是 3.3G，够跑，但构建 npm 时要小心，见 §7-5）
ss -ltnp | grep -E ':80|:8080|:8081|:8082|:8083|:8084|:3306|:19530'   # 期望：只有 80 被 native nginx 占用，其余空
docker ps -a --format '{{.Names}}\t{{.Status}}'          # 期望：全是 Exited，其中有一个叫 mysql（名字已被占！）
docker images | head -20         # mysql:8 和 nginx:1.20.2 已在本地 → 本次构建不用再拉它们
```

这台虚拟机当前的真实情况（我查过）：

- Docker 29.9.1；Compose 是**插件**，`docker-compose` 命令不存在。
- 磁盘 `/` 38G，已用 22G，**剩 14G**；内存 3.3G。
- 80 端口被**之前装的 native nginx** 占着（与项目无关，项目端都在 8080~8084），
  其余 8080/8081/8082/8083/8084/3306/19530 全空闲。
- 已有镜像 `mysql:8`、`nginx:1.20.2`、`redis`、`app-tlias`、`milvus` 等 —— 我们正好复用前两个。
- 已有一个退出的容器叫 `mysql`（别的课程的 demo）→ 所以本项目一律命名 `petmall-*`，不跟你抢名字。

### 1.2 你自己机器侧

- 项目根目录：`D:\Dev\Projects\pet-mall`。
- **先在 Windows 上把构建产物做出来**（容器里不再编译）：
  - `cd backend && mvn -q package -DskipTests` → `target/pet-travel-station-1.0.0.jar`（64MB）
  - `cd frontend && npm run build` → `dist/`（商城）
  - `cd merchant && npm run build` → `dist/`（商家中心）
  - `cd admin && npm run build` → `dist/`（后台管理）
- 需要传的东西：源码（作构建上下文）+ `sql/` + `docker-compose.yml` / `Dockerfile` / `nginx.conf` / `.env.example`
  + 上面四个构建产物（jar + 三个 dist）。
- **不要**传：`node_modules/`（Windows 版，平台相关）、`backend/target/` 里除了那个 jar 以外的东西、
  `petmall/upload/`（本机历史图片，已迁 OSS）、`.ssh/`（密钥绝不能进项目目录）。

---

## 2. 把项目与构建产物放到虚拟机

在 Windows 的 Git Bash（项目根目录）执行：

```bash
cd /d/Dev/Projects/pet-mall

# ── 0) 本机构建（关键：容器里不再做这三步）────────────────────────
(cd backend  && mvn -q package -DskipTests)
(cd frontend && npm run build)
(cd merchant && npm run build)
(cd admin    && npm run build)

# ── 1) 源码包：排除本机专用目录与密钥 ──────────────────────────────
tar --exclude=node_modules --exclude=target --exclude=.git --exclude=.ssh \
    --exclude=petmall/upload --exclude=dist --exclude=.env \
    -czf /tmp/petmall-src.tgz .
scp -i .ssh/petmall_deploy /tmp/petmall-src.tgz root@<SERVER_IP>:/tmp/

# ── 2) 构建产物：后端 jar 与各端 dist ──────────────────────────────
scp -i .ssh/petmall_deploy backend/target/pet-travel-station-1.0.0.jar \
    root@<SERVER_IP>:/opt/pet-mall/backend/pet-travel-station-1.0.0.jar
(cd frontend && tar -czf /tmp/frontend-dist.tgz dist)
(cd merchant && tar -czf /tmp/merchant-dist.tgz dist)
(cd admin    && tar -czf /tmp/admin-dist.tgz dist)
scp -i .ssh/petmall_deploy /tmp/frontend-dist.tgz /tmp/merchant-dist.tgz /tmp/admin-dist.tgz root@<SERVER_IP>:/tmp/

# ── 3) 在虚拟机上解开 ──────────────────────────────────────────────
ssh -i .ssh/petmall_deploy root@<SERVER_IP> '
  mkdir -p /opt/pet-mall/backend/target
  tar -xzf /tmp/petmall-src.tgz -C /opt/pet-mall
  cd /opt/pet-mall/frontend && tar -xzf /tmp/frontend-dist.tgz
  cd /opt/pet-mall/merchant && tar -xzf /tmp/merchant-dist.tgz
  cd /opt/pet-mall/admin    && tar -xzf /tmp/admin-dist.tgz
  ls /opt/pet-mall'
```

期望看到 `admin  ai-service  backend  docker-compose.yml  docs  frontend  merchant  petmall  README.md  sql`。

> 源码包约 1MB，两个 dist 包合计约 5MB，jar 64MB。网络慢时 jar 最费时，但只传一次。
>
> **为什么把 jar 放在 `backend/` 根目录而不是 `backend/target/`**：`docker-compose.yml` 里 `build: ./backend`，
> 构建上下文就是 `backend/` 目录，Dockerfile 里写的是 `COPY pet-travel-station-1.0.0.jar app.jar`。
> 放错位置会报 `"/target/pet-travel-station-1.0.0.jar": not found`（这个坑实测踩过）。

---

## 3. 数据怎么进 MySQL（先做决定）

容器第一次启动时，如果数据卷是空的，MySQL 会自动执行挂进去的 `sql/petmall.sql`。所以你有两条路：

### 路线 A：全新导入项目自带的种子数据（推荐第一次上线走这条）

什么都不用做，`sql/` 已经在 compose 里挂好了。你得到的是 README 里写的那套种子账号
（admin/admin123、merchant1/merchant123、user1~user5/petmallDemo2026）和示例商品。

代价：**你最近在 Windows 上测试产生的数据（自己加的商品、订单、评价）会没有**。
图片文件不会丢 —— 它们全在阿里云 OSS，和数据库无关。

### 路线 B：把你现在正在用的数据迁过去

```bash
# ① Windows 上导出（路径按你的 MySQL 安装位置；这里是本机实测可用的那条）
MY="/d/Dev/MySQL/MySQL Server 8.0/bin/mysqldump"
"$MY" -h127.0.0.1 -uroot -pyour_mysql_password --default-character-set=utf8mb4 \
      --databases pet_mall --single-transaction > /tmp/pet_mall-dump.sql

# ② 传到虚拟机
scp -i .ssh/petmall_deploy /tmp/pet_mall-dump.sql root@<SERVER_IP>:/tmp/

# ③ 先起 MySQL（只起它），等健康检查通过再导入
#    注意：如果 compose 已经把 sql/ 初始化过一遍，这里导入的 dump 里带 DROP TABLE，会覆盖掉种子数据
ssh -i .ssh/petmall_deploy root@<SERVER_IP> 'cd /opt/pet-mall && docker compose up -d petmall-mysql'
# 等 20 秒左右，然后导入：
ssh -i .ssh/petmall_deploy root@<SERVER_IP> \
  'cd /opt/pet-mall && docker compose exec -T petmall-mysql mysql -uroot -pyour_mysql_password pet_mall < /tmp/pet_mall-dump.sql'
```

> `--databases` 会带上 `CREATE DATABASE` + `USE`，所以不会和容器自动建库打架。
> 导入后一定验一次（§5.3），否则可能整库中文乱码你还不知道。

**两条路都别忘了**：容器里的 MySQL 时区钉死成 `+08:00`（compose 里那行 `--default-time-zone=+08:00`），
和 JDBC 连接串里的 `serverTimezone=Asia/Shanghai` 对齐 —— 不对齐的话所有订单时间会差 8 小时。

---

## 4. 密钥：根目录的 `.env`

compose 会自动读项目根目录的 `.env`。它已被 `.gitignore` 忽略，不会被提交。

```bash
# 方式一：进去手填（推荐：本机 ai-service/.env 里的 REDIS_HOST 是 Windows IP，不能直接用）
ssh -i .ssh/petmall_deploy root@<SERVER_IP>
cd /opt/pet-mall && cp .env.example .env && vi .env
chmod 600 .env
```

关键：`REDIS_HOST` 要填 **`petmall-redis`**（compose 服务名），不是 `192.168.100.129`，也不是 `127.0.0.1`。
容器间通过 compose 内网互访，填宿主机 IP 会连不上，AI 限流会静默降级成不限流（日志里会打
`Redis 不可用，AI 限流降级为不限流`）。

最小可用 `.env`：

```ini
DEEPSEEK_API_KEY=sk-你自己的key
DEEPSEEK_BASE_URL=https://api.deepseek.com
LLM_MODEL=deepseek-chat
MYSQL_ROOT_PASSWORD=123456
JWT_SECRET=petmallLocalDevSecret2026
REDIS_HOST=petmall-redis
REDIS_PORT=6379
REDIS_PASSWORD=123456
REDIS_PREFIX=petmall:ai:
AI_RATE_LIMIT_DAILY=50
```

少了这个文件，`docker compose up` 会直接报
`required variable DEEPSEEK_API_KEY is missing`（这是我故意设的：宁可启动前失败，也别让 AI 导购跑到线上才发现没 key）。

---

## 5. 起容器与验收

### 5.1 先校验配置（不用起容器，10 秒）

```bash
ssh -i .ssh/petmall_deploy root@<SERVER_IP>
cd /opt/pet-mall
docker compose config >/dev/null && echo "compose 语法 OK"
```

> 我在这台虚拟机上已经用你仓库里这两份 `nginx.conf` 跑过 `nginx -t`，两个都 `syntax is ok`；
> `docker compose config` 也 exit 0。所以这一步只要不是你改坏了，就该过。

### 5.2 构建 + 启动

```bash
docker compose up -d --build
```

实际耗时（本次部署实测）：

- `petmall-backend`：jar 已在 §2 传到 `backend/` 根目录，镜像只是 `FROM eclipse-temurin:8-jre + COPY jar`
  → **3.6 秒**（前提是 JRE8 基础镜像已拉下来；第一次拉基础镜像慢是网络问题，不是配置问题）；
- `petmall-web` / `petmall-admin`：dist 已在 §2 传到各端目录，镜像只是 `FROM nginx:1.20.2 + COPY dist`
  → **各 0.5 秒**（`nginx:1.20.2` 虚拟机上已有）；
- `petmall-ai`：这是唯一还在容器里装依赖的服务，`pip install` 走清华源约 **30 秒**；
- `petmall-mysql` / `petmall-redis`：用现成镜像，秒级。

> 所以「容器里编译」的重活已经全部挪到 Windows 本机组建阶段，3.3G 内存不再有 OOM 风险（§7-5 的坑已从架构上规避）。

**首次启动的一个注意点**：`docker compose up -d --build` 会同时构建多个镜像，如果基础镜像还没拉下来，
多个 Pull 并发会互相抢带宽，反而更慢。本次实测就是 `eclipse-temurin:8-jre`、`python:3.11-slim`
两个镜像各拉了 10 分钟。耐心等，拉完一次就永久缓存。

```bash
docker compose ps                # 5 个服务都应是 Up / healthy
docker compose logs --tail=30 petmall-backend
```

期望在 backend 日志里看到 `Tomcat started on port(s): 8080` 和 `Started PetTravelStationApplication`。

### 5.3 逐条验收（复制粘贴即可）

```bash
# ① 后端活着 + 能读库（这条同时验证了数据库连接和中文编码）
curl -s http://<SERVER_IP>:8080/api/category/public/list | head -c 200; echo

# ② AI 服务活着
curl -s http://<SERVER_IP>:8082/health; echo

# ③ 商品图走 OSS（接口返回的 image 应是完整 https URL）
curl -s http://<SERVER_IP>:8080/api/product/public/list?page=1\&size=1 \
  | grep -o 'https://[^"]*oss[^"]*' | head -1
# 期望：https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/xxx.png

# ④ OSS 凭据是否注入（没配只影响上传，不影响浏览）
docker compose exec petmall-backend sh -c 'echo ${ALIYUN_OSS_BUCKET}'
# 期望：java-aichenshilin（空则 .env 里没填 AK/SK）

# ⑥ 中文没乱码
docker compose exec -T petmall-mysql mysql -uroot -pyour_mysql_password pet_mall \
  -e "select id,name from category limit 3;" 2>/dev/null
# 期望：中文正常显示（不是 ??? 或一串问号方块）
```

### 5.4 浏览器验收（照你真实的点击路径跑，别只 curl）

1. `http://<SERVER_IP>:8081` 商城首页 —— 商品图正常显示（不是裂图）。
2. 登录 `user1/petmallDemo2026` → 商品详情 → 加入购物车 → 下单（订单列表里时间应是本地时间，不是差 8 小时）。
3. 打开右下角 AI 导购，随便问一句 —— 应**逐字吐出来**（流式）。如果卡很久然后一次性全出来，是 §7-10。
4. `http://<SERVER_IP>:8084` 商家中心 → `merchant1/123456` 登录 → 商品管理 → **上传一张新商品图** →
   保存成功后回到列表，图应能显示（返回的是 OSS 完整 URL）。
5. `http://<SERVER_IP>:8083` 后台 → `admin/admin123` 登录，确认能进、且没有商家菜单；
   再试 `merchant1/123456` 登录后台，应提示「非管理员账号」。

这 5 步全过，就是真的上线成功了。第 4 步是你上次踩坑的地方（`.vue.config.js` 代理顺序 + 组件硬编码域名），
容器版已经用容器内 nginx 代理规避掉了，但**验收仍然要照浏览器真实点击路径跑一遍**。

---

## 6. 改完代码怎么重新上线

**核心原则：先在本机重新构建产物，再传到虚拟机，最后重建对应容器。**

### 6.1 只改了后端 Java 代码

```bash
# Windows
cd backend && mvn -q package -DskipTests
scp -i .ssh/petmall_deploy backend/target/pet-travel-station-1.0.0.jar \
    root@<SERVER_IP>:/opt/pet-mall/backend/pet-travel-station-1.0.0.jar

# 虚拟机
ssh root@<SERVER_IP> 'cd /opt/pet-mall && docker compose up -d --build petmall-backend'
```

### 6.2 只改了前端（商城 / 后台）

```bash
# Windows（只重建改动的那一个：frontend / merchant / admin）
cd frontend && npm run build     # 商家端是 cd merchant；后台是 cd admin

# 传 dist 并重建对应容器（以商城为例）
tar -czf /tmp/web-dist.tgz -C frontend dist
scp -i .ssh/petmall_deploy /tmp/web-dist.tgz root@<SERVER_IP>:/tmp/
ssh root@<SERVER_IP> '
  cd /opt/pet-mall/frontend && rm -rf dist && tar -xzf /tmp/web-dist.tgz
  cd /opt/pet-mall && docker compose up -d --build petmall-web'

# 商家中心 / 后台管理把路径和容器名换掉即可：
#   merchant → /opt/pet-mall/merchant → petmall-merchant
#   admin    → /opt/pet-mall/admin    → petmall-admin
```

### 6.3 只改了 nginx.conf

配置文件也是打进镜像的，`restart` 没用，必须重新 build（命令同上，解包那步可省）。

### 6.4 只改了 AI 的 Python 代码

AI 是唯一还在容器里装依赖的服务，源码改了要重新上传 + 重建：

```bash
scp -i .ssh/petmall_deploy ai-service/xxx.py root@<SERVER_IP>:/opt/pet-mall/ai-service/
ssh root@<SERVER_IP> 'cd /opt/pet-mall && docker compose up -d --build petmall-ai'
```

> 改了 `requirements.txt`（比如新增 redis-py）**必须**重新 build；只 `restart` 不会装新依赖——
> 本次部署实测踩过：AI 容器里 `No module named 'redis'`，限流静默降级，重建镜像后恢复正常。

`git pull` 在这里不适用（虚拟机上的副本不带 `.git`）—— 按 §2 的方式传文件覆盖即可，已存在的容器数据卷不受影响。

---

## 7. 我预判你会遇到的麻烦（症状 → 原因 → 处理）

| # | 症状 | 原因 | 处理 |
|---|---|---|---|
| 1 | `docker-compose: command not found` | 这台机器只有 Compose 插件，没有独立的 `docker-compose` 可执行文件 | 一律用 `docker compose ...`（中间是空格） |
| 2 | `docker compose config` 报 `required variable DEEPSEEK_API_KEY is missing` | 根目录没有 `.env`，或没写 `DEEPSEEK_API_KEY=` | 回到 §4 |
| 3 | 启动报 `port is already allocated` | 80 被 native nginx 占（本项目没用到 80）；或你之前有残留容器 | `docker ps -a` 看谁占着；本项目映射的是 8081/8083/8084/8080/8082/19530，正常不冲突 |
| 4 | 报容器名冲突（`mysql` 已存在） | 虚拟机里有别的课程留下的同名容器 | 本项目全部叫 `petmall-*`，compose 里写死了 `container_name`，正常不会撞。真撞了就 `docker rm 那个名字`（先确认里面没有你要的数据） |
| 5 | ~~构建中途容器被 kill / `npm run build` 卡死~~（旧架构的坑，新架构已规避） | 以前 npm build 在容器里跑，3.3G 内存扛不住并发 | 现在前端 dist / 后端 jar 都在 Windows 本机构建，容器只 COPY 产物；六容器时实测可用内存 1.6G，加上 Milvus（约 644MiB）后的八容器仍够跑，**4G 够用不用加到 6G** |
| 6 | 磁盘写满 / 构建报 `no space left on device` | `/` 只剩 14G，构建缓存 + 镜像很吃空间 | 先看占用 `docker system df`；回收不用的：`docker system prune -a`（会删掉 tlias/milvus 那些不再用的镜像和构建缓存，**执行前看一眼 `docker images` 确认没有你要留的**） |
| 7 | ~~`npm ci` 报 lock 文件不匹配~~（旧架构的坑，新架构已规避） | 以前 `npm ci` 在容器里跑 | 现在 npm build 在 Windows 本机执行；真遇到 lock 不匹配，直接在 `frontend/` 或 `admin/` 里 `rm -rf node_modules && npm install` 后重新 build 出 dist |
| 8 | 传图返回 **413** | nginx 默认 `client_max_body_size 1m` | 已在前端 `nginx.conf` 里配了 `10m`。若你改过它，重建 `petmall-web`/`petmall-admin` 镜像 |
| 9 | 传图返回 **401 未登录**（而不是「图片过大」） | 老问题：Tomcat 在进 Controller 前抛 `MaxUploadSizeExceededException`，异常转发 `/error` 又被登录拦截器拦成 401 | 已修：`application.yml` 里 `servlet.multipart.resolve-lazily: true` + `WebConfig` 放行 `/error`。**别把这两处删了**，容器版同样依赖它 |
| 10 | AI 对话「卡住很久，然后一次性吐出来」 | SSE 被 nginx 缓冲 | 已在前端 `nginx.conf` 的 `/ai/` 里配了 `proxy_buffering off` + `proxy_read_timeout 300s`。改了别漏 |
| 11 | 图片 404 / 裂图 | ①`.env` 里没填 `ALIYUN_OSS_KEY_ID/SECRET`，上传失败；②库里存的是旧的相对路径 `/upload/xxx.png`；③OSS 上的对象被删 | ①补 AK/SK 后重建 backend；②`select id,image from product where image not like 'http%'` 找出漏改的；③OSS 已配置 `chat/` 前缀 30 天自动过期，会话图过期属预期 |
| 12 | 刷新 `/product/1` 这类子路由变 404 | Vue Router 是 history 模式，磁盘上没有该文件 | 已在三个前端（web / merchant / admin）的 `nginx.conf` 里配 `try_files $uri $uri/ /index.html` |
| 13 | 订单/评价时间差 8 小时 | 虚拟机系统时区是 UTC，而 JDBC 写死了 `serverTimezone=Asia/Shanghai` | 已在 compose 给 MySQL 钉了 `--default-time-zone=+08:00`。若你改了 MySQL 时区，两边必须一致 |
| 14 | 中文变成 `???` | 建库/导入时用了非 utf8mb4 字符集 | compose 已配 `--character-set-server=utf8mb4`；手工导入时加 `--default-character-set=utf8mb4`；已乱码就重新导入一次 |
| 15 | 改了 `sql/petmall.sql` 但重启动没生效 | 数据卷已存在，`docker-entrypoint-initdb.d` 只在**首次空卷**时执行 | 要么手动导：`docker compose exec -T petmall-mysql mysql -uroot -pyour_mysql_password pet_mall < xxx.sql`；要么清库重来 `docker compose down -v`（**会删掉数据库数据**，先备份！） |
| 16 | 后端日志报 `Communications link failure` / `Access denied` | 容器里的 `localhost` 是容器自己，不是数据库 | compose 已把 `SPRING_DATASOURCE_URL` 指向 `petmall-mysql:3306`；你手工加环境变量时也要用服务名 |
| 17 | 刚启动访问前端有短暂 **502** | `depends_on` 只保证启动顺序，不保证后端已经能服务 | 等 20 秒再刷；后端有 `condition: service_healthy`，MySQL 是稳的 |
| 18 | 改了 `nginx.conf` 却还是旧行为 | 前端容器的 nginx 配置是**打进镜像**的 | `docker compose up -d --build petmall-web`，`restart` 没用 |
| 19 | 从 Windows 打不开 `<SERVER_IP>:8081` | 网络/防火墙 | 先 `ping`；虚拟机目前没开 ufw，真开了就 `ufw allow 8081/tcp` 等 |
| 20 | `docker compose logs` 里看不到想要的日志 | 日志只保留在容器生命周期内 | `docker compose logs -f --tail=100 petmall-backend`；已重启过的老日志就没了（要看历史就加日志卷，非本次目标） |
| 21 | 首次构建拉基础镜像极慢（`python:3.11-slim` 29MB 拉了 10 分钟、`eclipse-temurin:8-jre` 105MB 拉了十几分钟） | Docker Hub blob 回源慢，与镜像源配置无关（manifest 响应都是 0.1~3 秒） | 耐心等一次，镜像永久缓存，后续 rebuild 秒级。**不要**为了加速反复改 `daemon.json` 重启 Docker——会中断正在进行的构建 |
| 23 | AI 容器日志出现 `Redis 不可用，AI 限流降级为不限流: No module named 'redis'` | 改了 `requirements.txt` 但没重建镜像——只 `restart` 不会装新依赖 | `docker compose up -d --build petmall-ai`。本次部署实测踩过，重建后 `redis-py 8.2.0` 正常加载 |
| 24 | AI 用量页显示空、Redis 里没有 `petmall:ai:*` 键 | `.env` 里 `REDIS_HOST` 填了宿主机 IP 或 `127.0.0.1`，容器连不到 Redis | 必须填 compose 服务名 `petmall-redis`；进容器 `python -c "import ratelimit; print(bool(ratelimit._redis()))"` 应输出 `True` |
| 25 | `docker compose build petmall-backend` 报 `"/target/pet-travel-station-1.0.0.jar": not found` | jar 放在了 `backend/target/`，但构建上下文是 `backend/`，Dockerfile 里 `COPY pet-travel-station-1.0.0.jar` 找的是根目录 | 把 jar 传到 `/opt/pet-mall/backend/pet-travel-station-1.0.0.jar`（见 §2） |
| 26 | **安全：任何人都能伪造管理员 token** | 早期 `docker-compose.yml` 没把 `JWT_SECRET` 传给后端容器，容器用 `application.yml` 的默认值 `pleaseChangeThisJwtSecretBeforeDeploy`（写在仓库里） | 已修：compose 加 `JWT_SECRET: ${JWT_SECRET:?...}`，`.env` 必填。压测实测发现并修复（2026-12-03）。部署后验证：`docker compose exec petmall-backend env | grep JWT_SECRET` 不应为空 |
| 27 | 支付宝付完跳回 `localhost:8081`，用户浏览器打开的是自己电脑的 8080 | `ALIPAY_RETURN_URL` 用了 compose 默认值 `http://localhost:8081/order-list`——容器化后浏览器不在虚拟机上，`localhost` 指向用户自己机器 | 已修（2026-12-03）：compose 默认值改为 `http://192.168.100.129:8081/order-list`，虚拟机 `.env` 显式写入同值。部署后验证：发起支付，表单里 `return_url` 应是虚拟机的 IP；换网络环境时改 `.env` 的 `ALIPAY_RETURN_URL` 并重建后端 |
| 22 | 想改端口（比如 80 冲突） | 端口在 compose 的 `ports:` 里 | 只改 `ports:` 左侧（如 `"9081:80"`），不用动镜像 |

---

## 8. 日常运维

```bash
cd /opt/pet-mall

# 看状态 / 日志
docker compose ps
docker compose logs -f --tail=100 petmall-backend
docker compose logs --tail=50 petmall-mysql

# 重启单个服务 / 全部
docker compose restart petmall-backend
docker compose restart

# 停掉（保留数据）与彻底清掉（连数据库一起删！）
docker compose down
docker compose down -v          # ⚠️ 删掉 petmall-mysql-data 卷，数据库数据全没

# 数据库备份（在虚拟机上存一份，重要操作前必做）
docker compose exec -T petmall-mysql mysqldump -uroot -pyour_mysql_password --default-character-set=utf8mb4 \
  pet_mall > /root/pet_mall-$(date +%F).sql
# 恢复
docker compose exec -T petmall-mysql mysql -uroot -pyour_mysql_password pet_mall < /root/pet_mall-2026-10-17.sql

# 图片不在虚拟机上：商品图全在阿里云 OSS（java-aichenshilin / oss-cn-beijing）
# 需要备份图就按 OSS 侧做（控制台或 ossutil），虚拟机不需要再 tar 任何图片目录
```

> 2026-12-29 起 `LocalImageStore` / `SftpImageStore` 已删除，后端只保留 OSS 一种存储；
> 早期文档里的 `/srv/petmall/upload` 共享目录、native nginx 直出、SFTP 配置均已不再使用。

---

## 9. 三个可选升级方向（历史记录：9.1 已废弃、9.3 已完成）

### 9.1 文件服务器在另一台机器（跨机，SFTP）— ❌ 已废弃

> 2026-12-29 统一到阿里云 OSS 后，`SftpImageStore` 与 `FILE_SFTP_*` 配置已从代码里删除，
> 下面保留原始写法仅供了解历史，不要再照着配。

把 backend 的这两个环境变量改掉即可，代码不用动：

```yaml
      FILE_STORAGE_TYPE: sftp
      FILE_SFTP_HOST: <SERVER_IP>
      FILE_SFTP_PORT: "22"
      FILE_SFTP_USER: petmall
      FILE_SFTP_KEY: /run/secrets/petmall_rsa        # 密钥用 compose 的 secrets 挂进容器，别打进镜像
      FILE_SFTP_KNOWN_HOSTS: /run/secrets/known_hosts
      FILE_SFTP_DIR: /srv/petmall/upload
```

同时把 web/admin 容器的 `volumes` 去掉（它们改成 `proxy_pass` 到那台文件服务器的 nginx，或者让浏览器直接访问那台机器）。
注意两点：**密钥必须是 RSA**（JSch 不认 ed25519，这是我实测踩过的坑）；**known_hosts 一定要给**（不给就是关闭主机校验 + 中间人风险）。

### 9.2 真正的「一个域名两个端」

再加一个 edge nginx 容器占 80，按域名分流：`mall.xxx` → `petmall-web:80`、`merchant.xxx` → `petmall-merchant:80`、
`admin.xxx` → `petmall-admin:80`。需要额外改三端的 `publicPath`、路由 base 与接口相对路径前缀，属于前端改造，
目前没做（三端仍按 8081 / 8084 / 8083 分端口访问）。

### 9.3 换成对象存储（MinIO / OSS）— ✅ 已完成

> 实际落地用的是**阿里云 OSS**（不是 MinIO）：`OssImageStore` 为唯一实现，
> 后端返回 `https://<bucket>.<endpoint>/upload/<uuid>.<ext>` 完整 URL。见 `docs/infra/oss-image-store-v1.md`。
> 下面是当初的预判，保留作背景。

代码里已经有 `ImageStore` 这道缝（`LocalImageStore` / `SftpImageStore` 两个实现），加一个 `S3ImageStore` 就够了。
`cgr.dev/chainguard/minio:latest` 这台虚拟机上已经有镜像，起个容器就是 S3 兼容服务。
详见 `docs/infra/upload-remote-storage-v1.md` §六。

---

## 10. 回滚：退回现在的形态

容器化不影响你现有的开发形态，两套可以并存（Windows 上 8080/8081/8082/8083/8084 那几个进程和虚拟机的容器不冲突）。

- 只想停掉容器、回到从前：`docker compose down`（不删卷，随时再 `up -d` 回来）。
- 想彻底不留痕迹：`docker compose down -v` + `docker rmi` 本项目构建出的镜像。
- 图片在阿里云 OSS，容器怎么删都不影响图片。
- 数据库：容器里的库是独立的一份；你 Windows 上的 MySQL 一点没动。真出问题，Windows 那套照样跑。

---

## 附录 A：这次一起加进仓库的文件

| 文件 | 作用 | 你可能需要改它的场景 |
|---|---|---|
| `docker-compose.yml` | 编排**八个**服务（五端 + MySQL + Redis + Milvus）、端口、卷、环境变量、健康检查 | 改端口、加/减服务、开 3306、调 AI 限流上限 |
| `backend/Dockerfile` | **单阶段**：`FROM eclipse-temurin:8-jre + COPY 本地打好的 jar` | 换 JRE 版本；改 jar 文件名 |
| `backend/.dockerignore` | 控制 `backend/` 构建上下文 | jar 在根目录，一般不用动 |
| `frontend/Dockerfile`、`merchant/Dockerfile`、`admin/Dockerfile` | **单阶段**：`FROM nginx:1.20.2 + COPY 本地构建的 dist` | 换 nginx 版本 |
| `backend/src/main/java/com/petmall/config/CpolarNotifyUpdater.java` | 定时读 cpolar 日志自动更新 `notify_url`（需 compose 挂载 `/var/log/cpolar`） | 换用其它穿透工具时改这里；日志路径可用 `alipay.cpolar-log` 配置 |
| `frontend/nginx.conf`、`merchant/nginx.conf`、`admin/nginx.conf` | 静态资源 + `/api`(+/ai) 转发，图片走 OSS 完整 URL | 改上传大小限制（商家传图要 10m）、加新的后端路径；**后台 nginx 的 `/ai/` 是给管理员用量页用的，别删** |
| `frontend/.dockerignore`、`merchant/.dockerignore`、`admin/.dockerignore` | 滤掉 `node_modules/`；**dist 必须保留**（它是构建产物） | 一般不用动 |
| `ai-service/Dockerfile` | python 依赖 + uvicorn 启动（唯一仍在容器里装依赖的服务） | pip 换源 |
| `ai-service/.dockerignore` | 滤掉 `.env`（密钥不进镜像）、`data/` | 一般不用动 |
| `ai-service/requirements.txt` | 含 `redis>=5.0`（AI 限流用）；**改了必须重建镜像** | 加 Python 依赖 |
| `.env.example` | `.env` 的模板（compose 读根目录 `.env`） | 加新的密钥；`REDIS_HOST` 必须是 `petmall-redis` |
| `docs/infra/docker-deploy-ubuntu-v1.md` | 本文档 | 部署架构有变时更新 |

## 附录 A2：2026-12-03 实际部署记录（与原始预判的差异）

本次是在已有 Windows 开发环境的基础上**整体迁移**，不是空机首次部署。几条实际经验：

1. **数据走路线 B**：Windows `mysqldump --databases pet_mall --single-transaction`（0.14MB）→ scp →
   `docker compose exec -T petmall-mysql mysql -uroot -p123456 < /tmp/pet_mall_migrate.sql`。
   导入后 167 商品 / 120 评价 / 50 订单 / 45 支付 / 3 宠物 / 2 券，中文与 `+08:00` 时区都正确。
   验证中文时客户端必须加 `--default-character-set=utf8mb4`，否则 mysql CLI 默认 latin1 会显示 `????`（假乱码）。

2. **构建架构改了**：原方案是两阶段 Dockerfile（容器里 Maven/npm build），实测拉 `maven:3.8.6-openjdk-8`
   基础镜像十几分钟还没拉完。改成「Windows 本机构建 → 传 jar/dist → 容器只 COPY」后，
   后端镜像 3.6 秒、两个前端各 0.5 秒构建完成。**这是本次最重要的架构调整**，§2/§5.2/§6 已全部同步。

3. **Docker 镜像源**：虚拟机原来的 `docker.mirrors.ustc.edu.cn` DNS 已失效（`no such host`），
   导致 `docker pull` 直接失败。已备份 `/etc/docker/daemon.json` 为 `.bak.petmall`，换成
   `docker.1ms.run` / `docker.m.daocloud.io` / `docker.1panel.live` 后重启 Docker。
   注意：manifest 快不代表 blob 快，`python:3.11-slim` 的 29MB 仍拉了约 10 分钟。

4. **compose 变量语法 bug（原文件自带）**：`${MYSQL_ROOT_PASSWORD:your_mysql_password}` 少一个横杠，
   `docker compose config` 直接报 `invalid interpolation format`。已改为 `${MYSQL_ROOT_PASSWORD:-...}`。

5. **独立的 `petmall-redis` 容器（6390）已删除**，由 compose 的 `petmall-redis` 服务（不映射宿主机端口）接管。
   迁移后宿主机 6379/6380/6381 上那三个原生 Redis 是别的项目的，不要动。

6. **支付宝沙箱回调已重新指向（2026-12-03 完成）**：cpolar 原来映射 Windows 本机 8080，迁移后本机服务停了会 404。
   已在虚拟机上用官方脚本安装 cpolar 3.3.12：`curl -L https://www.cpolar.com/static/downloads/install-release-cpolar.sh | bash`，
   `cpolar authtoken <你的token>`，写 `/usr/local/etc/cpolar/cpolar.yml`：

   ```yaml
   authtoken: <你的token>
   tunnels:
     petmall:
       proto: http
       addr: "8080"
       bind_tls: both
   ```

   `systemctl enable --now cpolar`，公网域名在 `/var/log/cpolar/access.log` 里搜 `NewTunnel` 的 `Url` 字段
   （本次是 `https://3f06cfc4.r43.cpolar.top`，**免费版域名重启会变**）。
   然后把 `ALIPAY_NOTIFY_URL=<域名>/api/pay/alipay/notify` 写进项目根目录 `.env`（compose 已把
   `ALIPAY_APP_ID` / `ALIPAY_PRIVATE_KEY` / `ALIPAY_PUBLIC_KEY` / `ALIPAY_GATEWAY` / `ALIPAY_NOTIFY_URL` /
   `ALIPAY_RETURN_URL` 六个变量注入后端容器），`docker compose up -d --build petmall-backend`。
   验证：经隧道 GET `/api/product/public/list` 应 200；伪造回调 POST `/api/pay/alipay/notify` 应返回 `failure`；
   发起支付返回的 form 里 `notify_url` 应是新域名。

   **域名变了会自动跟随（2026-12-03）**：`CpolarNotifyUpdater` 每 30 秒读一次宿主机
   `/var/log/cpolar/access.log`（compose 已只读挂进后端容器），从 `NewTunnel` 消息里解析公网 URL，
   直接更新内存里的 `AlipayProperties.notifyUrl`——**不写配置文件、不用重启后端**。
   所以 cpolar 重启换了域名，下一轮（≤30 秒）新发起的支付就会带新 `notify_url`，回调通道自动恢复。
   即使这 30 秒内有在途订单，还有下面的定时查单兜底（见下条），订单最终也会正确入账。
   日志里能看到：`cpolar 域名已更新: notify_url -> https://xxx.cpolar.top/api/pay/alipay/notify`。
   Windows 本机开发没有这个日志目录，读不到就保持 `application-local.yml` 的静态配置，不受影响。

7. **实测内存**：六容器运行时 `MemAvailable` 约 1.6G、swap 3.8G 几乎没用；后端容器 343MB、
   MySQL 476MB。4G 内存够用，无需加到 6G。

8. **支付宝回调丢失的兜底（2026-12-03 补）**：cpolar 免费域名每 24 小时会变，回调可能发到旧地址。
   后端已加 `reconcilePendingAlipayOrders()`（`@Scheduled(initialDelay=20s, fixedDelay=30s)`）：
   每 30 秒扫最近 2 小时内的支付宝待支付单（最多 50 条），逐条调 `alipay.trade.query`；
   查到 `TRADE_SUCCESS` 就走与回调**同一个** `confirmAlipayPayment`（幂等、金额校验、异常流水全复用）。
   加上前端轮询 `/pay/status`，形成三层保障：回调（最快）→ 前端轮询（2 分钟）→ 定时查单（最终一致）。
   所以域名变了忘改 `ALIPAY_NOTIFY_URL`，订单也不会“钱付了单没变”。
   注意：手工往 `payment` 表插的假待支付记录会让 SDK 打 `ACQ.TRADE_NOT_EXIST` 的 ERROR 日志，
   真实支付不会有——因为只有 `/pay/alipay/{orderId}` 会同时向支付宝下单并落记录。

9. **AI 限流在容器里的验证方式**：
   ```bash
   docker compose exec -T petmall-ai python -c "import ratelimit; print(bool(ratelimit._redis()))"
   # 期望 True；False 说明 redis-py 没装或 REDIS_HOST 填错
   docker compose exec -T petmall-redis redis-cli -a 123456 KEYS 'petmall:ai:*'
   # 对话后应出现 limit/usage/tokens/users 四类键
   ```

---

## 附录 B：地址速查

| 用途 | 地址 |
|---|---|
| 商城端（买家） | `http://<SERVER_IP>:8081` |
| 商家中心（商家） | `http://<SERVER_IP>:8084` |
| 后台管理（管理员） | `http://<SERVER_IP>:8083` |
| 后端 API | `http://<SERVER_IP>:8080/api/...` |
| AI 导购健康检查 | `http://<SERVER_IP>:8082/health` |
| 商品图 | `https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/<uuid>.png`（OSS 直链） |
| 种子账号 | admin/admin123（管理员，:8083）、merchant1/123456（商家，:8084）、123456 等普通用户（商城） |
