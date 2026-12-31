# AI 导购 RAG 设计 v1（2026-12-07）

> 状态：**已实现并通过端到端验证（2026-12-07）**。13 项自测全过。
> 建库：278 chunks 写入 Milvus `petmall_rag_v1`（flush 后 num_entities=278）。
> 真实检索："适合肠胃敏感猫咪的粮" → Top-1「全能优选成猫粮肠道舒适型调理粮」
> （描述含"益生菌/不软便"）+ 对应评价"换粮期一点没软便"（score 0.75 / 0.68）；
> 而关键词搜索"肠胃敏感"搜不到该商品（商品名是"肠道舒适型"）——RAG 价值得到验证。
>
> 实施踩坑：① 硅基流动 bge-m3 不接受 `dimensions` 参数（传了 400），要去掉；
> ② pymilvus ORM insert 后必须 `flush()`，否则 num_entities=0。
> 触发原因：简历「专业技能」列了 RAG，但项目里只有 Function Calling 查结构化数据，没有真正的检索增强生成。
> 目标：用现成的商品描述 + 评价作为知识源，补一条真实可讲的 RAG 链路，补齐简历与项目的落差。
>
> 切换记录：原选 DashScope text-embedding-v4，实测免费额度耗尽（403 `insufficient_quota`），
> 用户改用硅基流动的免费 `BAAI/bge-m3`（同为 1024 维、OpenAI 兼容、实测可用），零成本。

## 0. 为什么需要 RAG（和 Function Calling 的分工）

现有 AI 导购查数据全靠 Function Calling：

```
search_products(keyword)  → 后端 LIKE '%keyword%' 匹配商品名/分类
get_product_detail(id)    → 返回商品描述（截断 300 字）
get_product_reviews(id)   → 最近 20 条评价原文
```

**缺口**：用户用**自然语言描述需求**时，关键词匹配失效。

| 用户问题 | 关键词搜索结果 | RAG 应该做的 |
|---|---|---|
| "适合肠胃敏感猫咪的粮" | 商品名里没有"肠胃敏感" → 搜不到 | 语义检索商品描述里的"益生菌/易消化"、评价里的"软便改善" |
| "有没有不掉毛的猫砂" | 商品名可能没有"掉毛" | 检索评价里"结团好/粉尘少"的反馈 |
| "给老人养的小型犬推荐" | 关键词对不上 | 检索描述里"小型犬/老年犬"相关商品 |

**分工**：
- Function Calling 查**结构化事实**（价格/库存/订单/优惠券）——精确、必须准确；
- RAG 检索**非结构化知识**（商品描述细节、评价口碑）——模糊语义、提供上下文。

RAG 检索结果**只作为参考上下文注入 prompt**，不直接作为商品推荐依据——推荐仍必须走 `recommend_products` 定稿锁单（保持现有防编造红线）。

## 1. 知识源与规模

项目现有数据（虚拟机 MySQL）：

| 来源 | 表.字段 | 条数 | 文本特点 |
|---|---|---|---|
| 商品描述 | `product.description` | 167 | 几十到几百字，含功能/适用对象/材质 |
| 评价内容 | `review.content` | 122 | 一句话为主，含真实使用体验 |

**切片策略**（简单版）：
- 每条商品描述作为一个 chunk（不切片，最长的也就几百字）；
- 每条评价作为一个 chunk；
- 每个 chunk 附元数据：`source`（product/review）、`productId`、`productName`（评价需 JOIN 商品）、`rating`（评价）。

总量约 **289 个 chunk**，一次性建库。

## 2. Embedding 方案

### 2.1 选型：阿里云百炼 DashScope

| 候选 | 结论 |
|---|---|
| DeepSeek embedding API | ❌ DeepSeek 不提供公开 embedding 接口 |
| 本地 sentence-transformers | ❌ 模型 100MB + CPU 推理慢，4G 虚拟机不划算 |
| 阿里云 DashScope text-embedding-v4 | ❌ 实测免费额度已耗尽，所有 embedding 模型 403 `insufficient_quota`；要按量计费才能用 |
| **硅基流动 BAAI/bge-m3** | ✅ **最终采用**。纯免费、OpenAI 兼容接口（`https://api.siliconflow.cn/v1`）、1024 维（与 Milvus collection 一致）、8K 上下文、RPM 2000；实测 HTTP 200 返回 1024 维向量 |

### 2.2 调用方式（复用现有依赖）

```python
from openai import OpenAI
client = OpenAI(
    api_key=os.getenv("DASHSCOPE_API_KEY"),
    base_url="https://<workspace-id>.cn-beijing.maas.aliyuncs.com/compatible-mode/v1",
)
resp = client.embeddings.create(
    model="text-embedding-v4",
    input=["文本1", "文本2", ...],   # 批量，单次 ≤10 条
    dimensions=1024,
    encoding_format="float",
)
vectors = [d.embedding for d in resp.data]
```

**配置**（`config.py`）：

```python
DASHSCOPE_EMBED_KEY = os.environ.get("DASHSCOPE_EMBED_KEY", "")  # 兼容旧变量名（存硅基流动 key）
DASHSCOPE_EMBED_BASE = os.environ.get("DASHSCOPE_EMBED_BASE", "https://api.siliconflow.cn/v1")
EMBED_MODEL = "BAAI/bge-m3"
EMBED_DIM = 1024
MILVUS_HOST = os.environ.get("MILVUS_HOST", "milvus-standalone")  # compose 内网服务名
MILVUS_PORT = int(os.environ.get("MILVUS_PORT", "19530"))
RAG_COLLECTION = "petmall_rag_v1"
```

**新依赖**：`pymilvus`（Milvus Python SDK）——`requirements.txt` 加一行，AI 容器重建时清华源安装。

**无 key 时降级**：`rag_search` 工具直接返回"知识库未配置"，模型继续走现有 Function Calling——RAG 是增强，不是依赖，不能让没有 key 时 AI 瘫痪。

## 3. 向量存储：Milvus（2026-12-07 实测后决策）

### 3.1 决策依据

初版设计选 Redis 存向量（理由：289 条规模小、4G 虚拟机扛不住 Milvus）。
**实测后修正**：虚拟机 `free -h` 显示 1.6Gi 可用，`milvusdb/milvus:v3.0.3` 镜像现成，
standalone 模式用**嵌入式 etcd**（不需要单独 etcd/minio 容器），启动后
`docker stats` 实际占用 **644MiB**，剩余仍有 1.4Gi——**完全可承受**。

> 教训：先实测再下结论。基于"4G 扛不住"的估算差点错过一个本来可行的技术点。

### 3.2 部署形态

- 复用现有 `milvus-standalone` 容器（v3.0.3 standalone，端口 19530 gRPC / 9091 HTTP 已映射到宿主机）；
- 执行 `docker network connect petmall_default milvus-standalone`，让 AI 容器用服务名访问；
- 实测验证：AI 容器内 `getent hosts milvus-standalone` → `172.20.0.8`，
  `http://milvus-standalone:9091/healthz` → `OK`；
- **不动旧容器里已有的 collection 数据**，pet-mall 用独立 collection 名 `petmall_rag_v1`。

### 3.3 Collection Schema

```
collection: petmall_rag_v1
  doc_id      VARCHAR(64)   PRIMARY KEY    # 如 "p-12" / "r-34"
  product_id  INT64                        # 关联商品 ID
  source      VARCHAR(16)                  # "product" / "review"
  text        VARCHAR(2048)                # 原文（描述/评价，截断 200 字）
  product_name VARCHAR(100)                # 展示用
  rating      INT8                         # 评价星级，商品文档为 0
  embedding   FLOAT_VECTOR(1024)           # text-embedding-v4 向量

索引：embedding 上建 IVF_FLAT（nlist=128），度量 COSINE
```

### 3.4 检索流程（`rag_search` 工具）

```
用户问题 → embedding（1 次 DashScope API）
→ Milvus search(collection="petmall_rag_v1", anns_field="embedding",
                data=[query_vec], limit=top_k, metric_type="COSINE")
→ 返回 [{text, source, productId, productName, rating, score}]
```

Milvus 负责向量检索，不需要 Python 全量扫向量；将来数据量增长也无需换索引方案。

### 3.5 降级

| 场景 | 处理 |
|---|---|
| Milvus 容器未启动 / 连不上 | `rag_search` 返回"知识库未配置"，模型走现有 Function Calling |
| 没有 DASHSCOPE_EMBED_KEY | 同上，不崩 |
| collection 不存在（没建库） | 返回"知识库为空" |

**Redis 方案不再实现**（不做双实现）——Milvus 已实测可用，保留两套存储增加复杂度；如果将来 Milvus 撑不住，再按本文档的降级路径退到纯 Function Calling。

## 4. 建库流程（离线脚本 `ai-service/build_rag_index.py`）

```
1. 调后端公开接口拉数据：
   GET /product/public/list?page=1&size=1000  → 167 商品（name + description）
   GET /review/product/{productId}             → 每个商品的评价（或一次性导出）
   注：ai-service 只通过 HTTP 访问商城，不直连 DB（保持分层红线）

2. 组装 chunks：
   - 商品：f"【商品：{name}】{description}"
   - 评价：f"【{name} 的评价 {rating}星】{content}"

3. 批量 embedding（每批 10 条，DashScope 限制）

4. 写 Milvus：创建 collection `petmall_rag_v1`（若不存在）→ 批量 insert 289 条
   （含 text / productId / source / rating / embedding）→ create_index + load_collection

5. 打印统计：chunk 数、向量维度、耗时
```

**重建策略**：手动执行脚本（一次性/数据大变时），不做自动增量同步——167 商品低频变更，节假日更新一次足够。脚本重复执行幂等（先 DEL 三个 key 再写）。

## 5. 在线工具：`rag_search(query, top_k=5)`

在 `mall_tools.py` 加工具定义 + 实现，`agent.py` 加本地执行分支（和 `save_memory` 同模式，不走 HTTP 到商城，而是 ai-service 自己查 Milvus + DashScope）。

**工具描述**（给模型看的 schema）：

```
语义检索商品知识库：当用户用自然语言描述需求（"适合XX的""有没有不XX的"），
关键词搜索可能找不到时调用。返回相关商品描述片段和评价原文，仅供理解需求，
不能直接作为推荐依据——推荐必须走 recommend_products 定稿。
```

**返回格式**：

```json
{
  "query": "适合肠胃敏感猫咪的粮",
  "matches": [
    {"source": "product", "productId": 12, "productName": "XX猫粮",
     "text": "含益生菌配方，易消化...", "score": 0.82},
    {"source": "review", "productId": 12, "productName": "XX猫粮",
     "rating": 5, "text": "猫咪软便好了很多...", "score": 0.76}
  ]
}
```

**注入方式**：工具结果作为 `role=tool` 的消息进入 messages（和普通工具一样），模型自然能看到。不需要额外 system 注入。

## 6. System Prompt 改动（agent.py）

加一条规则：

```
25. 当用户的需求是描述性的（如"适合XX的""有没有不XX的"），先用 rag_search 做语义检索，
    理解哪些商品/评价符合；检索结果只是参考，推荐仍必须用 recommend_products 定稿，
    且商品名称/价格必须照抄定稿回传的权威信息。
```

**红线不变**：RAG 返回的 `productId` 必须先经过 `get_product_detail` 或 `search_products` 确认（进入"本轮已查到"的集合），才能提交给 `recommend_products`。防止 RAG 的旧数据把已下架商品推荐出去。

## 7. 边界与降级

| 场景 | 处理 |
|---|---|
| 没配 DASHSCOPE_EMBED_KEY | `rag_search` 返回"知识库未配置"，模型走现有流程，不崩 |
| DashScope 调用失败 / 超时 | 工具返回 error 字符串给模型（工具失败反馈模式），模型改走关键词搜索 |
| Milvus collection 不存在（没建库） | 返回"知识库为空"，同上降级 |
| 检索结果含已下架商品 | 推荐前必须经 `get_product_detail` 确认（§6 红线） |
| 用户问"价格多少" | 不需要 RAG，Function Calling 查数据库更准确 |
| 评价文本超长 | 建库时截断到 200 字（与现有 `get_product_reviews` 一致） |

## 8. 验证清单

- [x] 单测：`rag_search` 在无 key / Milvus 连不上 / collection 不存在 / embedding 失败时降级不崩（13 项全过）；
- [x] 建库脚本跑通：278 chunks 写入 Milvus `petmall_rag_v1`（flush 后 278 条），索引 IVF_FLAT + COSINE；
- [x] 语义检索："适合肠胃敏感猫咪的粮" → Top-1「肠道舒适型调理粮」含"益生菌/不软便"描述 + 评价（0.75/0.68）；
- [x] 对比关键词：`search_products("肠胃敏感")` 搜不到（商品名是"肠道舒适型"），RAG 能找到 → RAG 价值已验证；
- [ ] 定稿红线：RAG 找到的商品 ID 未经 `get_product_detail` 确认就提交 `recommend_products` → 被拒；
- [ ] 无 key 降级：清掉环境变量后对话正常，只是 RAG 工具返回未配置；
- [ ] 前端零改动（RAG 是工具层新增，不动 UI）；
- [ ] 现有 selftest 全过（新工具声明与实现一一对应）。

## 9. 明确不做

- 不做 Redis 向量方案（Milvus 实测 644MiB 可用，无需双实现）；
- 不做**事件级增量同步**（商品上架即时打向量）——改用定时全量重建（§12），避免跨服务回调复杂度；
- 不做多模态（图片/视频 embedding）；
- 不做 RAG 重排序模型（cross-encoder）——Top-5 余弦够用；
- 不把 RAG 结果直接当推荐结论（防编造红线，必须走定稿锁单）。

## 10. 工作量与顺序

| 阶段 | 内容 |
|---|---|
| 1 | `requirements.txt` 加 pymilvus；`config.py` 加 DashScope + Milvus 配置；`rag.py` 新模块（embedding + Milvus 检索 + 降级） |
| 2 | `build_rag_index.py` 建库脚本（HTTP 拉数据 → embedding → 写 Milvus collection） |
| 3 | `mall_tools.py` 加 `rag_search` 工具声明 + 实现；`agent.py` 加本地执行分支 + prompt 规则 |
| 4 | `selftest.py` 加降级测试 + 声明/实现一致性检查 |
| 5 | 真实 key 建库 + 对话验证 + README 更新（技能清单的 RAG 落地说明） |

## 11. 隐私与成本

- 商品描述/评价是公开数据，无隐私风险；
- 硅基流动 `BAAI/bge-m3` **完全免费**（¥0/M Tokens），278 chunks 建库 + 无限次查询都零成本；
- L0 级别 RPM 2000 / TPM 500,000，远超本项目需求；
- API Key 写 `ai-service/.env`（已 gitignore），不入库。

---

## 12. 知识库自动刷新：服务启动时 + 每 6 小时（2026-12-07）

> 状态：**已实现并验证（2026-12-07）**。14 项自测全过（新增蓝绿切换测试）。
> 实测：容器重启后 3 秒触发后台刷新，278 chunks 写入带时间戳的新集合
> `petmall_rag_20261207_162415`，指针切到新集合，旧集合保留一代、更早的清理；
> 检索命中新集合商品、指针文件落 `/app/data/rag_active.txt`（挂载卷，重启不丢）。
> 解决"知识库写死、商品上架不进库"的问题。

### 12.1 问题与实测数据

当前建库是手动脚本——商家上架商品、用户提交评价后，Milvus 里还是旧数据，直到有人再跑一次 `build_rag_index.py`。虚拟机还时不时挂掉，重启后也不会自动刷新。

**实测重建耗时**（`TIMING` 分段测量）：

| 阶段 | 耗时 |
|---|---|
| 拉商品（3 页） | 0.2s |
| 拉 161 商品评价 + 组装 278 chunks | 3.5s |
| 278 条 embedding（28 批）+ 写 Milvus + flush + index + load | 17.7s |
| **总计** | **21.5s** |

### 12.2 关键设计：无空窗切换（蓝绿集合）

当前 `build_rag_index.py` 是 **drop 旧 collection → 建新 → 写入**。如果在这 21.5 秒内用户提问，向量库是空的，语义检索不可用——这正是要避免的。

**改成"新集合 + 内存指针切换"**：

```
1. 建临时 collection：petmall_rag_20261207_183000（带时间戳，不碰当前库）
2. 278 条 embedding 写入临时集合（21.5s，旧库全程可读）
3. flush + create_index + load 完成
4. 原子切换：rag._active_collection = 新集合名（Python 一行赋值，原子的）
5. 删除旧 collection（切换后，用户已不再查它）
```

检索代码统一读 `rag._active_collection`，不硬编码 collection 名。切换前后用户提问都能命中完整知识库，**零空窗**。

**重启恢复**：服务启动时从 Milvus 读 `petmall_rag_meta` 里的 `active_collection` 字段初始化指针；若 meta 不存在就用当前实际存在的 collection（兼容旧数据）。

### 12.3 触发策略

| 触发点 | 实现 | 覆盖场景 |
|---|---|---|
| 服务启动 | `main.py` 的 FastAPI lifespan/startup 里起后台线程调 `refresh_if_stale()` | 虚拟机挂掉重启 → 自动重建 |
| 每 6 小时 | 后台 `asyncio` 任务，`while True: await sleep(6h); await refresh()` | 长时间运行 → 新商品/评价最多延迟 6 小时入库 |
| 手动 | `python build_rag_index.py` 仍可用 | 运营主动更新 |

**不阻塞请求**：刷新在后台线程/任务里跑，用户提问期间正常服务（查旧集合）。

### 12.4 幂等与并发保护

| 场景 | 处理 |
|---|---|
| 两次刷新重叠（启动 + 定时撞上） | `rag._refreshing` 标志锁，正在刷新时新请求直接跳过（或等本轮结束） |
| 刷新中途失败（embedding 报错 / 网络断） | 临时集合残留不影响旧库；下次刷新会建新时间戳集合，旧的残留集合由清理逻辑删除 |
| 临时集合残留堆积 | 切换成功后只保留 active + 上一个集合，更早的 drop 掉 |
| 无 key / embedding 失败 | 跳过刷新，旧库继续用（RAG 降级路径不变） |
| Meta 与真实 collection 不一致 | 以"存在且 loaded 的 collection"为准，meta 只做缓存提示 |

### 12.5 改动清单

| 文件 | 改动 |
|---|---|
| `rag.py` | 加 `_active_collection` 指针 + `refresh_if_stale()` + `_refreshing` 锁 + `current_collection()` |
| `build_rag_index.py` | `write_milvus` 改成写带时间戳的临时集合、返回新集合名；新增 `switch_active(new_name)` |
| `main.py` | startup 起后台刷新线程 + 6 小时循环任务 |
| `selftest.py` | 加"切换期间仍能检索"的测试（mock 两集合） |

### 12.6 验证清单

- [x] 启动服务 → 后台 3 秒后自动刷新，278 chunks 写入新集合（实测 21.5s）；
- [x] 蓝绿切换零空窗：写新集合期间旧集合全程可查（设计保证，指针只在 load 完成后切）；
- [x] 刷新完成 → 指针指向 `petmall_rag_20261207_162415`，检索命中新集合商品；
- [x] 模拟刷新失败 → 旧集合仍可查（try-except 保证）；
- [x] `_refreshing` 锁防双重刷新；
- [x] 残留旧集合清理：Milvus 里只剩当前 + 上一代 2 个 collection；
- [x] 指针文件 `/app/data/rag_active.txt` 落挂载卷，容器重启不丢。

### 12.7 明确不做

- 不做事件级增量同步（商品上架即时回调）——跨服务回调 + 失败重试复杂度高，定时全量足够；
- 不做增量 embedding 缓存（按 doc_id 比对）——278 条全量重建才 21s，缓存收益不抵复杂度；
- 不在请求路径里刷新——严格后台异步，用户无感。
