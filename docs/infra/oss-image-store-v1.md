# 图片存储切换到阿里云 OSS（2026-12-07）

> 状态：**已实现并通过端到端验证（2026-12-07）**。84 条单测全过（新增 3 条 OSS 测试）。
> **2026-12-29 更新：OSS 成为唯一实现，`local` / `sftp` 已删除，见 §8。**
> 验证：HTTP 上传返回 OSS 完整 URL、OSS 直接访问 HTTP 200、老图经 8081/8083 nginx 仍 200；
> 实测无免费额度、余额 0 的账号也能读写（先付费后扣款，上传 1KB 测试文件费用可忽略）。
> 现状：容器化部署后图片存宿主机共享目录 `/srv/petmall/upload`（LocalImageStore），
> 后端容器写、两个前端 nginx 只读直出 `/upload/`。单虚拟机够用，但：
> ① 图片占虚拟机磁盘（67 张已 10MB+）；② 图片流量走虚拟机带宽；③ 换机器要搬目录。
> 目标：新增 `OssImageStore` 实现，新图走 OSS；老图继续走本地，渐进迁移、零破坏。

## 0. 为什么可行：前端早就兼容了

`ImageStore.save()` 返回对外 URL，调用方只认这个返回值。前端所有图片组件
（`ProductDetail` / `Index` / `Search` / `Cart` / `OrderList` / 管理端 `ProductList` / `ProductForm`）
的 `getImageUrl()` 都已经有：

```js
if (imagePath.startsWith('http://') || imagePath.startsWith('https://')) return imagePath
return imagePath   // 相对路径走 nginx /upload
```

**结论**：OSS 返回完整 URL 直接显示，老图相对路径照旧走 nginx——**前端零改动**，
这是这次改造成本极低的关键。

## 1. 配置与凭据

来自 `D:\Dev\key\阿里云OSS对象存储key.txt`（AccessKey ID/Secret），加上截图确认的：

```
Bucket:   java-aichenshilin
Region:   oss-cn-beijing
Endpoint: https://oss-cn-beijing.aliyuncs.com
```

**不硬编码进代码/config**，写 `backend/src/main/resources/application-local.yml`（已 gitignore）：

```yaml
file:
  storage:
    type: oss          # local / sftp / oss 三选一
  oss:
    endpoint: ${ALIYUN_OSS_ENDPOINT:https://oss-cn-beijing.aliyuncs.com}
    bucket: ${ALIYUN_OSS_BUCKET:java-aichenshilin}
    access-key-id: ${ALIYUN_OSS_KEY_ID:}
    access-key-secret: ${ALIYUN_OSS_KEY_SECRET:}
    url-prefix: ${ALIYUN_OSS_URL_PREFIX:https://java-aichenshilin.oss-cn-beijing.aliyuncs.com}
```

`application.yml` 只放占位符和默认值，真实 key 通过环境变量/本地配置注入，不入库。
compose 的 backend environment 里加四个 `ALIYUN_OSS_*` 变量（从宿主机 `.env` 读）。

**依赖**：`com.aliyun.oss:aliyun-sdk-oss:3.18.4`（本地 Maven 仓库已有，离线能编译）。

## 2. 新增 OssImageStore

```java
@Component
@ConditionalOnProperty(name = "file.storage.type", havingValue = "oss")
public class OssImageStore implements ImageStore {
    // @PostConstruct 校验：endpoint/bucket/ak/sk 缺一不可，启动就炸，不等用户上传才发现

    @Override
    public String save(byte[] data, String extension) throws IOException {
        String key = "upload/" + UUID.randomUUID() + "." + extension;  // 与老路径同结构
        OSS oss = new OSSClientBuilder().build(endpoint, ak, sk);
        try {
            oss.putObject(bucket, key, new ByteArrayInputStream(data), new ObjectMetadata());
            return urlPrefix + "/" + key;   // 完整 URL，前端 startsWith(http) 直接显示
        } finally {
            oss.shutdown();
        }
    }
}
```

**Object key 用 `upload/<uuid>.<ext>`**——和老相对路径 `/upload/<uuid>.<ext>` 同名结构，
将来若要迁移老图，可以直接按同名 key 上传，不改 DB。

**元数据**：设 `Content-Type`（从 extension 推导 image/png/jpeg/webp）和 `Cache-Control: max-age=31536000`
（文件名是 UUID，内容不变，可永久缓存）——这比本地 nginx 默认缓存策略更优。

**上传失败**：SDK 抛 `OSSException` / `ClientException` → 包装成 `IOException` 给上层，
调用方（FileController）已有统一错误处理，不需要改。

## 3. 三种实现共存与切换

| `file.storage.type` | 实现 | 用途 |
|---|---|---|
| `local`（默认） | `LocalImageStore` | 本机开发，无 OSS key 也能跑 |
| `sftp` | `SftpImageStore` | 历史方案（跨机部署） |
| `oss` | `OssImageStore` | **容器化生产形态** |

三个类都用 `@ConditionalOnProperty` 互斥，同一时刻只有一个 Bean。
切换只改配置 + 重启，不改代码——这是 `ImageStore` 接口抽象的价值。

## 4. 历史数据兼容（核心决策）

**不迁移老图**（67 张存 `/upload/xxx.png`）。理由：

- 老图在虚拟机共享目录里，nginx 直出正常，用户访问无感；
- 迁移要写脚本 + 改 67 条 DB 记录 + 验证所有 URL，风险与收益不成正比；
- 前端 `getImageUrl()` 已经按 http/相对路径分流，天然支持新老共存。

**长期**：等哪天虚拟机要换、或 OSS 使用量起来后，再写个一次性迁移脚本
（读 `/srv/petmall/upload/` → 按同名 key 上传 OSS → 批量 UPDATE DB 改成完整 URL），
那是独立任务，本次不做。

## 5. 验证清单

- [ ] 单测：配置缺失时启动失败（OssImageStore 的 @PostConstruct 校验）；
- [ ] 单测：save() 返回 `https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/xxx.png`；
- [ ] 本机用真实 key 上传一张图 → OSS 控制台能看到、浏览器能访问；
- [ ] 前端上传商品图 → 商品页/首页/购物车都显示正常（验证 http 分支）；
- [ ] 老图（`/upload/xxx.png`）仍正常显示（验证相对路径分支）；
- [ ] 虚假 key → 上传失败有明确错误提示，不写出坏数据；
- [ ] 容器化：compose 传 `ALIYUN_OSS_*` 环境变量，容器内上传正常；
- [ ] 三种实现互斥：配 oss 时 LocalImageStore 的 Bean 不存在。

## 6. 明确不做

- 不迁移历史 67 张图（渐进共存，前端已兼容）；
- 不做图片处理（缩略图/水印）——OSS 有图片处理服务，但本项目没这个需求；
- 不做 CDN 加速（OSS 公网访问已经够快，且要额外配置域名）；
- 不做断点续传/大文件分片（商品图都是几 MB 以内）。

## 7. 工作量

| 阶段 | 内容 |
|---|---|
| 1 | pom 加 OSS SDK；`OssImageStore` + 配置 + `@ConditionalOnProperty` |
| 2 | 单测（配置校验、URL 格式、降级） |
| 3 | 本机真实 key 上传验证 + 前端回归 |
| 4 | compose 加环境变量，容器化验证 |
| 5 | README 更新（存储从"共享目录"改成"OSS + 老图共存"） |

---

## 8. 2026-12-29：统一到 OSS（删除 local / sftp）

### 8.1 为什么改

三套实现并存 = 三条图片 URL 契约，每条都要有人维护：

| 实现 | 产出 URL | 依赖 | 问题 |
|---|---|---|---|
| `local` | `/upload/<uuid>.png` | 后端 `/api/upload/**` 直出 | 换台机器就 404 |
| `sftp` | `/upload/<uuid>.png` | 另一台机器 nginx + 共享目录 + 私钥/known_hosts | 死代码（compose 早已用 oss），却仍带 jsch 依赖、启动自检、中间人 WARN |
| `oss` | `https://<bucket>.../upload/<uuid>.png` | 阿里云 | — |

代价在多处重复：前端 8 处 `getImageUrl` 要分流、两个 nginx 各抄一段 `/upload` location + deny 规则、
compose 里三份 `/srv/petmall/upload` 挂载、`application.yml` 里 `file.storage.type` + `file.upload.path` + 6 个 `file.sftp.*`。

更关键的是**功能层的反噬**：云端视觉模型取不到内网 `/upload/` 地址，
`_fetch_product_images` 会静默跳过 —— 「以图找同款」实际只覆盖 5/166 个商品（3%），
这次 v2 视觉召回设计（`visual-product-match-v2.md`）必须先把图片托管归一才谈得上召回。

### 8.2 改了什么

- 删除 `LocalImageStore`（30 行）、`SftpImageStore`（109 行）；`OssImageStore` 去掉 `@ConditionalOnProperty`，成为唯一实现；
- **凭据缺失的行为反转**：原来 `validateConfig()` 抛异常（起不来），现在只 WARN + `configured=false`，
  上传时返回「未配置阿里云 OSS 凭据」。理由：写路径静默降级到本机磁盘更坑（图在本机能看、换机器全裂），
  但也不该因为没配 AK 就把整个后端拦在门外；
- 删后端 `/upload/**` 资源映射与鉴权白名单项、`pom` 的 jsch 依赖、`file.storage`/`file.upload`/`file.sftp` 配置；
- 删两个 nginx 的 `/upload` location 与 deny 规则、compose 里三份共享目录挂载与 `FILE_STORAGE_TYPE`/`FILE_UPLOAD_PATH`；
- 前端 8 处 `getImageUrl` 简化成 `imagePath || '/images/default.jpg'`；dev 代理里的 `/upload` 一并删除。

### 8.3 老图迁移（70 张，按同名 key）

```bash
# 1) 一次性容器里装 oss2，把 /srv/petmall/upload 全部按 upload/<同名> 传上去（幂等）
docker run --rm --network host -v /srv/petmall/upload:/data:ro -v /tmp/mig:/out \
  -e OSS_AK=... -e OSS_SK=... python:3.11-slim \
  sh -c 'pip install -q oss2 -i https://pypi.tuna.tsinghua.edu.cn/simple && python /out/migrate.py'
# 2) 生成 UPDATE product SET image='<oss-url>' WHERE image='/upload/<同名>' 逐条执行
# 3) 备份：CREATE TABLE product_image_bak_20261229 AS SELECT id, image FROM product;
```

结果：

| 位置 | 迁移前 | 迁移后 |
|---|---|---|
| 虚拟机 `pet_mall.product`（172 行） | 161 条 `/upload/` | **0 条**，172 条 OSS |
| 本机开发库（167 行） | 167 条 `/upload/` | **0 条**，167 条 OSS（含 3 张本地独有图，也一并上传） |
| `sql/pet_mall.sql`（233 处引用 / 52 个文件名） | 全部相对路径 | **0 处**相对路径 |

### 8.4 验证记录

```
启动日志：图片存储：OSS bucket=java-aichenshilin endpoint=https://oss-cn-beijing.aliyuncs.com
上传接口：POST /api/file/upload → {"url":"https://.../upload/b07e5920-....png"} → 该 URL 200 image/png
老图商品：GET /api/product/public/170 → image 为 OSS 地址 → 200 image/png
nginx   ：GET :8081/upload/xxx.png → text/html（SPA 兜底，已不再直出图片）
回归    ：mvn test 112 条全绿（原 113 - 7 条 local/sftp 用例 + 6 条 OSS 用例）
```

### 8.5 遗留

- 宿主机 `/srv/petmall/upload` 目录**没有删**（45MB），留作回滚备份；确认稳定后可手动清理；
- `ImageStore` 接口只留了一个实现，但保留接口本身（上传/换存储的接缝还在，将来换云厂商只改一个类）。
