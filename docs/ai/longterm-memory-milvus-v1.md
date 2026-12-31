# 长期记忆（L2）落向量库（2026-12-09）

> 状态：**已实现并验证（2026-12-09）**。17 项自测全过（新增 3 条：双写/回灌/删除同步）。
> 真实 Milvus 端到端验证：写入 → Redis + Milvus entities=1；删 Redis 缓存 → 回灌重建 TTL；
> 删除 → Redis + Milvus 都清空。
>
> 实施踩坑：pymilvus `insert()` 必须**按列传**（5 个字段各一个列表），按行传 `[[row]]`
> 会报 `DataNotMatchException: expect 5 list, got 1`。
> 触发原因：L2 长期记忆现有 30 天 TTL 自动过期，"对鸡肉过敏""预算 200"这类应长期有效的偏好会丢。
> 项目已引入 Milvus（RAG 用），数据卷持久化，可承载长期记忆。

## 0. 现状与问题

| 维度 | 现状 |
|---|---|
| 存储 | Redis List `petmall:ai:mem:facts:{user_id}`，TTL 30 天 |
| 上限 | 每用户 20 条，超出丢最旧 |
| 注入 | 全量 20 条拼成 system 消息，每轮注入 |
| 写入 | 模型主动 `save_memory` / `forget_memory` |
| 问题 | **30 天一到，用户偏好全没了**；重启/故障redis丢失更彻底 |

## 1. 设计目标与非目标

**目标**：
1. L2 事实**永久保存**（除非用户主动删），不受 30 天 TTL 限制；
2. Redis 保留为热缓存，现有读取路径零改动、零延迟；
3. Milvus 挂了 / embedding 不可用时，记忆从 Redis 照常读，业务无感。

**非目标（明确不做）**：
- 不做语义检索注入——当前 20 条全量注入成本可控、零漏召回，语义检索有漏召回风险（漏掉"过敏"会推荐错商品）；等事实量真正涨上去再评估；
- 不改 L1 会话记忆（仍 Redis 7 天 TTL）；
- 不改提示词规则、工具 schema、前端接口。

## 2. 架构：Redis 热缓存 + Milvus 永久存档

```
写入 save_memory：
  ① 写 Redis（同步，现有逻辑不变，TTL 30 天）
  ② 异步写 Milvus（永久）：embed(fact_text) → insert 到 petmall_user_facts
     失败 → 记日志 + 本地待重试队列，不阻断主流程

读取 get_facts：
  → 仍从 Redis List 读（每轮注入不走 Milvus，零延迟、零漏召回）

用户主动 forget_memory：
  → 删 Redis + 删 Milvus（按 user_id + fact_text 精确删除）

Redis 数据过期/丢失后的恢复：
  → 用户下次对话时，从 Milvus 按 user_id 拉全部 facts 回灌 Redis（一次性）
  → 恢复后重建 TTL 30 天
```

**为什么读不直接走 Milvus**：
- 20 条事实全量注入，Redis `LRANGE` 微秒级，Milvus 查询 + embedding 要几十毫秒还依赖外部 embedding 服务；
- "过敏"这类关键事实**必须 100% 召回**，语义检索做不到 100%，Redis 全量读没有漏召回风险。

## 3. Milvus Collection 设计

```
collection: petmall_user_facts
schema:
  fact_id      VARCHAR(64)  主键（uuid，用于精确删除）
  user_id      VARCHAR(32)  用户 ID（商城 user_id 字符串）
  fact_text    VARCHAR(512) 事实原文
  embedding    FLOAT_VECTOR(1024)   bge-m3 向量
  created_at   INT64        时间戳（秒）

index:
  embedding → IVF_FLAT / COSINE（和 RAG 一致）
  user_id → 无需索引（用 expression 过滤，配合 fact_id 精确删）

partition: 不分区（用户量级小，单 collection 足够）
```

**删除逻辑**：`forget_memory(keyword, all)` 删除时：
- `all=true`：Milvus `delete(expr="user_id == '123'")` 一次删光；
- 关键词：先从 Redis 拿到被删的 fact_text 列表 → Milvus `delete(expr="user_id=='123' && fact_text in [...]")`。

## 4. 模块与函数改动

| 文件 | 改动 |
|---|---|
| `config.py` | 加 `MEMORY_COLLECTION=petmall_user_facts`；`MEMORY_TTL_FACTS` 保留（Redis 缓存 TTL，不再是数据寿命） |
| `rag.py` | 复用 `_get_embed_client()` / `embed()` / `_milvus_collection()` 的连接逻辑，但抽成通用函数（不能只服务 RAG collection） |
| `memory.py` | `add_fact` 末尾加异步写 Milvus；`forget_facts` / `clear_user` 同步删 Milvus；`get_facts` 加"Redis 空 → 从 Milvus 回灌"逻辑 |
| 新文件 `fact_store.py` | 封装 Milvus 事实集合的 init/insert/delete/load_all，失败降级，和 `rag.py` 共享 embedding 客户端 |
| `main.py` | 不动——`get_facts` 仍同步返回，回灌在 `memory.py` 内部完成 |
| `selftest.py` | 加 3 条测试：写入双写、删除同步、Redis 空回灌；沿用唯一测试前缀，绝不碰真实 collection |

## 5. 一致性与降级

| 场景 | 处理 |
|---|---|
| Milvus 不可达 | 写 Redis 成功即返回；Milvus 写入失败记日志，Redis 的 30 天 TTL 期内还有数据；Milvus 恢复后下次写入补上 |
| embedding 额度不足 | 同 Milvus 不可达；Redis 正常工作，用户无感 |
| Redis 过期但 Milvus 有 | `get_facts` 读 Redis 空 → 查 Milvus → 回灌 Redis（重建 30 天 TTL） |
| Redis 和 Milvus 都不可用 | `get_facts` 返回空（当前行为）；`add_fact` 仍写 Redis fallback dict |
| Milvus 有但 Redis 有旧数据 | 以 Redis 为准（热路径），不主动同步——避免引入双向同步复杂度 |
| **删除时 Milvus 挂了** | Redis 删除成功、Milvus 删除失败 → 用户以为删了，30 天后回灌又拉回来。修法：**墓碑机制**——删除失败时把 fact_text 写进 Redis Set `petmall:ai:mem:tombstone:{user_id}`（TTL 60 天，超过缓存 30 天），回灌时过滤掉墓碑中的事实；用户重新添加相同事实时从墓碑移除 |

## 6. 关键风险

| 风险 | 规避 |
|---|---|
| 异步写 Milvus 失败导致永久存档缺失 | 写失败时把事实写入本地 `data/pending_facts.jsonl`，下次对话启动时重放（简单可靠，不上消息队列） |
| 用户删了 Redis 但 Milvus 没删成功 | 删除时同步调用 Milvus delete（删除低频，可以同步等）；失败记日志并写 pending 删除队列 |
| Milvus collection 被 RAG 刷新误清理 | RAG 清理逻辑只匹配 `petmall_rag_*` 前缀；新集合叫 `petmall_user_facts`，天然隔离 ✓ |
| 向量维度变化（换 embedding 模型） | 记录当前维度到 config；若变更需重建 collection（迁移脚本，本次不做） |

## 7. 验证清单

- [ ] collection 创建 + insert 一条 fact → Milvus 能查到（entity 数 +1）；
- [ ] save_memory → Redis 有 + Milvus 有（双写）；
- [ ] forget_memory 关键词删 → Redis 和 Milvus 都少了对应事实；
- [ ] 手动 DEL Redis facts key → 下次 get_facts 从 Milvus 回灌，Redis key 重建、TTL 30 天；
- [ ] 停 Milvus → save_memory 仍能存 Redis、对话不报错；恢复后写入补上；
- [ ] embedding 额度耗尽 → 同上降级；
- [ ] RAG 刷新（写新集合+清理旧集合）→ 不碰 `petmall_user_facts`；
- [ ] 14 项现有自测全过 + 3 项新测试；
- [ ] 重启虚拟机 → Milvus 数据卷里的 facts 还在。

## 8. 工作量

| 阶段 | 内容 |
|---|---|
| 1 | `fact_store.py`：Milvus 事实集合 init/insert/delete/load_all + 降级 |
| 2 | `memory.py`：add_fact 双写、forget 同步删、get_facts 回灌、pending 重试 |
| 3 | `config.py` + 自测（3 条新测试，唯一前缀隔离） |
| 4 | 端到端验证 + README + 文档状态更新 |

## 9. 明确不做

- 不做语义检索注入（见 §1 非目标）；
- 不做用户可见的"记忆管理页"（现有 REST `/api/memory/list` / `clear` 够用）；
- 不在 L1 会话记忆上做向量化（短期记忆 TTL 7 天，够用）；
- 不做向量模型迁移（当前固定 bge-m3 1024 维）。
