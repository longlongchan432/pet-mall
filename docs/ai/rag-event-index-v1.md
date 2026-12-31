# RAG 知识库事件驱动增量索引 v1（2026-12-29）

> 状态：**已实现，虚拟机容器部署并端到端验证通过（2026-12-29）**。
> 前置文档：[`rag-v1.md`](rag-v1.md)（RAG 本体与 §12 蓝绿刷新）、[`docker-deploy-ubuntu-v1.md`](../infra/docker-deploy-ubuntu-v1.md)（容器化）。
> 触发原因：RAG 原来只在**服务启动 + 每 6 小时**全量重建（[`ai-service/main.py#L34-L47`](../ai-service/main.py#L34-L47)），
> 商家新上架的商品、用户刚审核通过的评价，最长 6 小时内语义检索不到；
> 而且每次全量都把 **278 条 chunk 全部重新 embedding**，实际可能只变了 1 条。
> 目标：用 RocketMQ 把「商品/评价变更」变成事件，做到**秒级入库 + 只算变的那一条**。
>
> 实测结果（2026-12-29，`.129` 上七个容器 + 两台机器 2 主 2 从集群）：
> ① 商家改商品描述 → 8 秒内 `rag_search` 命中新描述（score 0.8778 / 0.9218），`consumerProgress` diff=0；
> ② 商品下架 → 8 秒内不再被召回；还原描述后旧标记不再命中；
> ③ **停掉 `petmall-ai` 改商品仍 166ms 成功**，恢复后消息自动重试补消费；
> ④ 故意把 `ROCKETMQ_NAME_SERVER` 写成 `127.0.0.1:9876` → 只 WARN 降级，应用正常 `Started`（不 crash loop）；
> ⑤ 非法消息体 `garbage-not-json` → WARN 丢弃、不进 DLQ、积压 diff=0；
> ⑥ 无 token 从宿主机 curl `:8082/api/rag/index` → 401；
> ⑦ **评价侧全链路**：已完成订单提交评价（自动审核 status=1）→ 8 秒内 Milvus 出现 `doc_id=r-186`，语义检索命中 0.7854；
> 管理员删除评价 → 8 秒内 `doc_id=r-186` 消失（按 doc_id 精确查，不靠"搜不到"这种弱断言）；
> ⑧ 回归单测 113 条全绿（104 原有 + 9 新增），`petmall-backend` RSS 720MB、`.129` 可用内存 2038MB。

---

## 0. 现状与问题

### 0.1 代码现状

| 位置 | 行为 |
|---|---|
| [`main.py#L34-L47`](../ai-service/main.py#L34-L47) | 启动后 3 秒跑一次，之后 `asyncio.sleep(6 * 3600)` 死循环全量刷新 |
| [`rag.py#refresh_if_stale`](../ai-service/rag.py#L158-L213) | 拉全部上架商品 → 组装 278 chunks → 全部 embedding → 写新集合 → 原子切换 → 删旧集合（保留 2 代） |
| [`build_rag_index.py`](../ai-service/build_rag_index.py) | 建库脚本，schema 主键是 `doc_id`（`p-{productId}` / `r-{reviewId}`） |
| MySQL | 167 上架商品 / 122 评价；21.5 秒重建一次 |

### 0.2 三个具体问题（不是"性能不够"，是"根本不实时"）

1. **新商品进不了语义检索**。用户问"过敏猫吃什么"，商品名叫"低敏处方粮"还能被关键词命中；
   但商品名是"肠胃舒适型调理粮"这类反例（[`rag-v1.md`](rag-v1.md) 里实测关键词 0 件的那个案例），
   新上架后 6 小时内 `rag_search` 里根本不存在这条 chunk —— 用户问得再准也搜不到。
2. **全量重算浪费**。278 条里变 1 条，也要把 278 条全部重新 embedding。免费额度不限量，
   但每次刷新要占着 embedding 接口跑十几秒，且商品越多线性变慢。
3. **没有反馈闭环**。商家改完描述、跑去 AI 里问一句，答的还是旧描述 —— 用户会认为"这系统数据是错的"。

### 0.3 为什么不是"把 6 小时改成 5 分钟"

那只是把轮询频率调高，问题 2 会**变严重**（全量重算从每 6 小时一次变成每 5 分钟一次），
embedding 调用量与延迟压力成倍放大，问题 1 依然存在（只是窗口从 6 小时缩到 5 分钟）。
正确解法是**把触发源从"时间"换成"数据变更"**。

---

## 1. 设计目标与非目标

### 目标

| 编号 | 目标 |
|---|---|
| G1 | 商品增删改、上下架，评价发布/审核通过/拒绝/删除后，**秒级**进入向量库（正常链路 P99 < 10s） |
| G2 | 只重算受影响商品的 chunk，不再全量重算（单次变更 embedding 调用量从 278 条降到 ≤ 该商品 chunk 数） |
| G3 | 事件链路可重试、可观测、可回放（积压能看、失败进 DLQ、位点可重放） |
| G4 | 不破坏现有红线：无 key / Milvus 挂了照样降级到纯 Function Calling；推荐仍必须 `recommend_products` 定稿 |
| G5 | **本地开发直连虚拟机上那套集群**（`192.168.100.129/132:9876`，两台常开），不做"本地假实现"；但集群**暂时**不可达时（虚拟机重启、容器自启顺序、本机脱网）不能把后端起不来 |

### 非目标

- 不删掉全量重建（它是漏事件的最终兜底），只是降频；
- 不做"删除索引的强一致"（Milvus 删是软删 + 定期全量重建清理）；
- 不改前端、不改秒杀、不动 Redis Stream；
- 不做多集合/多租户隔离。

---

## 2. 关键决策：Python 不直连 RocketMQ

这是本设计最重要的一条，有实测依据：

```bash
$ docker exec petmall-ai pip download rocketmq-client-python -d /tmp/rmqtest --no-deps
Downloading rocketmq-client-python-2.0.0.tar.gz (8.8 kB)   ← 只有源码包，没有 wheel
```

8.8 KB 的源码包意味着它只是个 wrapper，编译要拉 `librocketmq` C++ 客户端；
`python:3.11-slim` 里没有 gcc/cmake，要现编就得往镜像里塞整套 C++ 工具链 + 依赖，
为了一个消费端把 AI 镜像撑大几十倍，不划算。
RocketMQ 5.x 官方的 Python SDK 目前仍是 alpha（gRPC 协议），不值得为一条索引事件押上去。

三方案对比：

| 方案 | 做法 | 结论 |
|---|---|---|
| **A（采用）** | 后端 Java 侧消费 RocketMQ，命中后调 AI 服务新增的 `POST /api/rag/index` | ✅ Java 客户端成熟（JDK8 可用 remoting 客户端）；AI 侧零新依赖；重试/积压/DLQ 全由 RocketMQ 承担 |
| B | AI 侧用 `rocketmq-client-python` 直连消费 | ❌ 需在容器里编译 C++ 客户端，见上面实测 |
| C | AI 侧定时轮询后端"变更表" | ❌ 又回到轮询，且要新增一张表维护水位线 |

**为什么 A 不是"脱裤子放屁"（自己发自己收）**：
直接 `@Async` 调 AI 也能跑通，但进程重启就丢、AI 服务不可用就失败且无重试、
多实例部署时谁发谁不发说不清、也没有积压可观测。MQ 这四件事是白送的。

> 副作用提醒：消息多了一跳（producer → broker → consumer → HTTP → AI），
> 好处是**商品保存事务彻底不受 AI 服务可用性影响**：AI 挂了商家照样能改商品，恢复后消息补上。

---

## 3. 架构与消息设计

```
商家/管理员改商品 ─┐
用户发布评价 ─────┼→ RagEventPublisher（事务 afterCommit）
管理员审核评价 ───┘        │
                           ▼
                  RocketMQ  PETMALL_RAG_INDEX
                  key=productId   （2 主 2 从，SYNC_MASTER）
                           │
                           ▼
              RagIndexConsumer（petmall-backend 进程内，并发 1）
                           │  POST http://petmall-ai:8082/api/rag/index
                           ▼
                 AI 服务 index_product(productId)
                    ├─ 拉商品详情 + 该商品评价（HTTP，保持"不直连 DB"红线）
                    ├─ 商品已删除 / status!=1（下架） → 只删不建
                    └─ Milvus: delete(product_id == X) → embedding → insert
```

### 3.1 Topic / Tag / Key / Body

| 项 | 值 | 理由 |
|---|---|---|
| Topic | `PETMALL_RAG_INDEX` | 一个 topic 够了，别按事件类型拆 |
| Tag | `PRODUCT` / `REVIEW` | 仅用于过滤与排障，处理逻辑完全一致 |
| Key | `String.valueOf(productId)` | 同一商品的事件进同一队列 → **天然串行**，不会并发重建同一商品 |
| Body | `{"productId":123,"eventType":"PRODUCT_UPDATED","ts":1798467000000}` | **只放 productId**，不放文本内容。数据永远由 AI 侧回源拉最新，避免"消息里的旧描述覆盖新索引" |
| 消费组 | `petmall-rag-index-consumer` | 单消费组，`consumeThreadNumber = 1` |

### 3.2 为什么事件粒度是「商品」而不是「评价」

收到评价事件时，AI 侧不是"只插入这一条评价"，而是**重建这个商品的全部 chunk**
（`p-{id}` + 该商品的 `r-*`）。

- 评价可能被**拒绝 / 删除**，单条 upsert 处理不了"删除"；
- 一个商品的 chunk 数量很小（1 条描述 + 几十条评价），重建成本可接受；
- 商品描述被改了，它下面所有评价的 chunk 文本里都嵌着商品名，也必须跟着更新。

代价：一次商品编辑会产生"该商品全部评价重新 embedding"的额外成本。量级可控（最大单商品 20 条评价）。

---

## 4. 后端改动

### 4.1 依赖：只用原生 client，不用 starter

```xml
<!-- backend/pom.xml -->
<dependency>
    <groupId>org.apache.rocketmq</groupId>
    <artifactId>rocketmq-client</artifactId>
    <version>5.3.2</version>
</dependency>
```

**为什么不用 `rocketmq-spring-boot-starter`**：它的自动装配在 `afterPropertiesSet` 里直接 `producer.start()`，
连不上 broker 会抛异常 → **整个 Spring 上下文启动失败**。

两台虚拟机确实常开，但"暂时连不上"仍是必然会遇到的情况，而且**最典型的正是虚拟机重启**：
`/opt/rocketmq-cluster` 和 `/opt/pet-mall` 两套 compose 都是 `restart: unless-stopped`，
开机后谁先就绪不确定 —— 后端抢在 broker 之前起来，starter 就会 **crash loop，直到 broker 起来**，
容器日志刷满、`docker compose ps` 一片 Restarting。一条"索引旁路"的功能不该有这个副作用
（项目里 Redis / OSS / 短信都是"故障降级不阻断"，这条要对齐）。
自己 new `DefaultMQProducer` 就能把 `start()` 包在 try/catch 里，启动失败只降级。

顺带说明：starter 本身是能用的，`2.3.6` 的 parent pom 实测写着 `spring.boot.version=2.7.18`、
`rocketmq.version=5.3.2`、`fastjson=1.2.83`、`java=1.8`，和本项目逐项对上——所以"将来要加第二个 topic、
想用 `@RocketMQMessageListener` 注解"时可以直接换过去，不存在版本地雷。

### 4.2 配置（`application.yml` + 环境变量）

本地和容器**共用同一份地址**，不搞两套：

```yaml
petmall:
  rag-event:
    enabled: ${RAG_EVENT_ENABLED:true}                                   # 总开关，故障时可一键关掉
    name-server: ${ROCKETMQ_NAME_SERVER:192.168.100.129:9876;192.168.100.132:9876}
    topic: PETMALL_RAG_INDEX
    producer-group: petmall-rag-index-producer
    consumer-group: petmall-rag-index-consumer
    # 本地直连 AI 服务的 8082；容器里用服务名
    ai-index-url: ${AI_INDEX_URL:http://127.0.0.1:8082/api/rag/index}
    ai-index-token: ${RAG_INDEX_TOKEN:}
```

- **默认值就是集群地址**，本机 `mvn spring-boot:run` 直接连上，不需要改配置、不需要本地装 MQ；
- 容器里也不改 name-server（broker 是 host 网络，容器经宿主 IP 一样可达），只换 `ai-index-url` 为 `http://petmall-ai:8082/...`；
- `enabled=false` 是**配置级回滚开关**：关掉后不建 producer/consumer，行为回到今天的"6 小时全量重建"。

实测（本机 `192.168.100.1` → 两台虚拟机）：

```
192.168.100.129:9876  True    192.168.100.132:9876  True
192.168.100.129:10911 True    192.168.100.132:10911 True
192.168.100.129:11011 True    192.168.100.132:11011 True
```

> 注意 **9876 通不等于能发消息**：客户端先从 NameServer 拿路由，再**直连 broker 的 10911** 发消息。
> 只放通 NameServer 的 9876 会出现"能拿到路由、发消息超时"这种迷惑现象。

### 4.3 发布点（复用现有 `invalidate("product")` 的位置）

| 文件 | 位置 | 事件 |
|---|---|---|
| [`ProductServiceImpl#addProduct`](../backend/src/main/java/com/petmall/service/impl/ProductServiceImpl.java#L92-L99) | `if (ok) cacheListHelper.invalidate("product")` 旁 | `PRODUCT` / `productId` |
| [`ProductServiceImpl#updateProduct`](../backend/src/main/java/com/petmall/service/impl/ProductServiceImpl.java#L102-L107) | 同上 | `PRODUCT` |
| [`ProductServiceImpl#updateProductStatus`](../backend/src/main/java/com/petmall/service/impl/ProductServiceImpl.java#L110-L114) | 同上（上下架） | `PRODUCT` |
| [`ProductServiceImpl#deleteProduct`](../backend/src/main/java/com/petmall/service/impl/ProductServiceImpl.java#L117-L121) | 同上 | `PRODUCT` |
| [`ReviewController#addReview`](../backend/src/main/java/com/petmall/controller/ReviewController.java#L126-L134) | 自动审核结果 status=1（直接发布）时 | `REVIEW` |
| [`ReviewController#passReview`](../backend/src/main/java/com/petmall/controller/ReviewController.java#L206-L219) | `updateStatus(id,1)` 成功后 | `REVIEW` |
| [`ReviewController#rejectReview`](../backend/src/main/java/com/petmall/controller/ReviewController.java#L227-L240) | `updateStatus(id,2)` 成功后 | `REVIEW` |
| [`ReviewController#removeReview`](../backend/src/main/java/com/petmall/controller/ReviewController.java#L245-L255) | 删除成功后（先查出 productId 再删） | `REVIEW` |

评价侧要注意的两点：

1. 消息 key 需要 `productId`，现有 `Review` 实体已有该字段，**无需改表**；
2. `passReview` / `rejectReview` / `removeReview` 三个接口入参只有评价 id，
   必须在改状态/删除**之前**先 `reviewMapper.selectById(id)` 把 `productId` 取出来——
   尤其 `deleteReview`（[`ReviewController#removeReview`](../backend/src/main/java/com/petmall/controller/ReviewController.java#L245-L255)）
   删完就查不到了。

### 4.4 发送时机：事务提交之后

```java
// RagEventPublisher 内部
if (TransactionSynchronizationManager.isSynchronizationActive()) {
    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override public void afterCommit() { doSend(productId, eventType); }
    });
} else {
    doSend(productId, eventType);   // 无事务上下文（如 Controller 直接调）立即发
}
```

**为什么必须 afterCommit**：`updateProduct` 在事务里，若在事务内发消息、随后 DB 回滚，
AI 侧已经按"新数据"重建了索引 → 索引与库不一致，且**没有任何机制会自愈**（下一次全量重建才会纠正）。
这是最容易写错的一处，单测要专门覆盖。

发送失败（broker 不可达）只 `log.warn`，**绝不让商品保存失败** —— 索引是旁路，不能反压主链路。

### 4.5 消费者

```java
// 原生 client：自己 new，自己 start，失败只降级
public class RagIndexConsumer implements MessageListenerConcurrently {
    public ConsumeConcurrentlyStatus consumeMessage(List<MessageExt> msgs, ...) {
        Long productId = parse(msgs.get(0).getBody());
        ragIndexClient.post(productId);      // RestTemplate，连接/读取超时各 5s
        return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        // 失败返回 RECONSUME_LATER → RocketMQ 重试（16 次，退避）→ 仍失败进 %DLQ%
    }
}
```

- 用 `RestTemplate`（spring-web 已在依赖里，不引新库）；不用现有 `UnionpayGateway` 里的 `HttpURLConnection` 写法，
  因为这里需要超时配置和异常语义更清晰。
- 消费线程数固定 1：数据量小，串行换"实现简单 + 顺序确定"。

### 4.6 启动降级与自动重连

```java
@PostConstruct
void start() {
    if (!props.isEnabled()) return;
    try {
        producer.setNamesrvAddr(props.getNameServer());
        producer.start();
        consumer.start();                 // DefaultMQPushConsumer
        available = true;
    } catch (Exception e) {
        log.warn("RocketMQ 不可达，RAG 索引事件暂时降级（60s 后重连）: {}", e.getMessage());
    }
}

@Scheduled(fixedDelay = 60_000L)          // 复用项目已有的 @EnableScheduling
void reconnectIfNeeded() { if (!available && props.isEnabled()) start(); }
```

`available=false` 时 `RagEventPublisher` 直接 return（只记一条 debug 日志，不刷屏），
**绝不阻塞商品保存、也绝不让 Spring 启动失败**。这条是 G5 的落地方式，也是"虚拟机重启中 / 本机脱网"的兜底。

> 半启动要回收：`catch` 里必须把已经 `start()` 成功的 producer/consumer `shutdown()`，
> 否则 60 秒一轮的重连会不断创建新实例、泄漏线程和连接。

---

## 5. AI 服务改动

### 5.1 新增接口

```
POST /api/rag/index
Header: Authorization: Bearer <RAG_INDEX_TOKEN>
Body:   {"productId": 123}
```

- 返回 `{"code":200,"data":{"chunks":N,"deleted":true|false}}`；
- `productId` 非法 / 未配置 embedding key → 返回 200 + `skipped` 原因（**不要返回 5xx 触发重试**，否则 DLQ 会被永久失败刷满）；
- 只接受单个 productId，**不提供"全量重建"入口**（防被刷爆 embedding 额度，全量只走内部定时任务）。

### 5.2 增量逻辑 `rag.index_product(product_id)`

```python
def index_product(product_id: int) -> dict:
    name = current_collection()                    # 蓝绿：永远写"当前生效"的那个集合
    detail = GET /product/public/{product_id}      # 公开接口，返回 raw 商品
    # 注意：/product/public/{id} 不按状态过滤（ProductServiceImpl#getProductById 直接 selectById），
    # 所以「下架」拿得到数据，必须自己判 status，不能靠"拿不到详情"来判断下架
    if not detail or int(detail.get("status", 0)) != 1:
        delete_by_expr(f"product_id == {product_id}")    # 已删除或已下架 → 只删不建
        return {"deleted": True, "chunks": 0}
    chunks = build chunks for this product only    # 复用 build_rag_index.build_chunks 的思路
    if not chunks:                                 # 描述为空且无评价
        delete_by_expr(...); return
    delete_by_expr(f"product_id == {product_id}")  # 先删后插
    vectors = rag.embed([c["text"] for c in chunks])
    col.insert(...); col.flush()
```

要点：

1. **复用同一个 `doc_id` 主键规则**（`p-{id}` / `r-{id}`），不新增字段，schema 零改动；
2. 先 `delete` 后 `insert`，而不是纯 `upsert` —— 因为评价可能变少（被删），upsert 删不掉多余 chunk；
3. **保持"AI 服务只通过 HTTP 访问商城"的分层红线**（`build_rag_index.py` 顶部注释），消息体只给 id，数据回源拉；
4. 每次 `col.flush()`（`rag-v1.md` 已记过这个坑：不 flush 则 `num_entities` 为 0）。

### 5.3 与蓝绿全量重建的关系（为什么不会互相打架）

| 场景 | 结果 |
|---|---|
| 增量写的是"当前生效集合" | 与全量重建写"新集合"互不干扰 |
| 全量重建正好完成、指针已切走，增量消息才到时 | 增量写进旧集合（即将被删）→ 这一条更新"看起来丢了"，但全量重建刚拉的是 DB 最新数据，**内容本就已经包含**这条更新 → 实际无损 |
| 增量写时集合已被删（drop 掉了） | Milvus 抛异常 → 5xx → RocketMQ 重试；重试时会拿到新的 `current_collection()` → 成功 |

> 结论：**不需要为增量和全量之间做锁**。前提是"全量重建永远从 DB 拉最新数据"，这一点现有实现已经满足。

### 5.4 Milvus 软删与膨胀

`delete` 在 Milvus 是打墓碑，segment 不会立刻缩小；`delete + insert` 反复对同一商品操作会累积墓碑。
本项目量级（278 chunk）完全无感，且**定时全量重建每次都是新集合 + 删旧集合**，天然把墓碑清干净。
这条写进"明确不做"：不做手动 compact。

### 5.5 全量重建降频

`main.py` 的 `6 * 3600` 改为 `config.RAG_FULL_REBUILD_HOURS * 3600`（默认 24），
仍保留"启动即重建"，并在启动日志里标注这是兜底而非主路径。

**实测踩到的坑**：容器刚起来时 Milvus 还没完全就绪，启动 3 秒后的第一次全量重建直接
`Connection refused` 失败；而原逻辑是"无论成败都睡满一个周期"——降频到 24 小时后，
这一次失败就意味着**一整天不会重试**。已改成：失败 10 分钟后再试，成功才睡到下一个周期。

```python
ok = await asyncio.to_thread(rag.refresh_if_stale)
await asyncio.sleep(600 if not ok else config.RAG_FULL_REBUILD_HOURS * 3600)
```

---

## 6. 一致性与故障处理

| 故障 | 行为 | 兜底 |
|---|---|---|
| 同一条消息重复投递 | 「按商品重建」本身幂等（先删后插），重复消费结果一致 | — |
| 同一商品的事件乱序 | key=productId，同队列串行，消费并发 1 | — |
| **集群暂不可达（虚拟机重启 / 自启顺序 / 本机脱网）** | 启动只 warn、`available=false`，商品照常保存；60s 重连 | 恢复后新事件补齐；期间丢的靠 24h 全量重建 |
| 消息在积压期间超过 `fileReservedTime=48h` | 会被清理（本项目 commitlog 48 小时） | 全量重建 |
| 消息丢失（生产端发送失败） | 只 warn 日志，商品照常保存 | 24h 全量重建 |
| AI 服务短暂不可用 | 消费抛异常 → RocketMQ 重试 16 次（退避） | 重试期间链路恢复即补齐 |
| AI 服务长期不可用 | 消息进 `%DLQ%petmall-rag-index-consumer` | 人工 / 补跑全量 |
| Milvus 挂 | `index` 返回 5xx → 重试 | 全量重建 |
| 未配置 embedding key | 返回 200 + skipped，不重试 | 维持现状（RAG 本就整体降级） |
| 商品保存事务回滚 | afterCommit 才发 → 不发 | — |

---

## 7. 可观测性

| 手段 | 内容 |
|---|---|
| 日志 | `rag-event send productId=123 type=PRODUCT` / `rag-index ok productId=123 chunks=6` / `rag-index skip productId=123 reason=no-collection`；已有 `TraceIdFilter` 会自动串起同一请求链路 |
| 积压 | `mqadmin consumerProgress -g petmall-rag-index-consumer`（Dashboard 也可看 `http://192.168.100.129:18080`） |
| DLQ | 同 Dashboard 的 DLQ 页；`topics` 里能看到 `%DLQ%petmall-rag-index-consumer` |
| 新鲜度自检 | AI `/health` 增加 `rag.last_index_at` / `rag.last_full_rebuild_at`，人工核对是否落后 |

---

## 8. 安全

- `petmall-ai` 的 8082 是**发布到宿主机**的（`docker-compose.yml` 的 `ports: 8082:8082`），
  所以 `/api/rag/index` 不能裸奔：用 `RAG_INDEX_TOKEN` 共享密钥校验，写进宿主机 `.env`，不入库。
- 前端 nginx 的 `/ai` 只代理对话相关路径；`/api/rag/*` 不对外暴露（这条在部署验证时要 curl 确认外网拿不到）。
- 接口只收单个 productId，拒绝批量/全量，避免一次刷爆免费 embedding 额度（RPM 2000）。

---

## 9. 本地开发与验证

本地**不装** RocketMQ，直接连虚拟机那套集群（本机 `192.168.100.1`，两台虚拟机在 `192.168.100.129/132`）：

1. 什么都不配就能跑：`application.yml` 的 `name-server` 默认就是 `192.168.100.129:9876;192.168.100.132:9876`；
2. AI 服务本机跑在 8082，`AI_INDEX_URL` 默认 `http://127.0.0.1:8082/api/rag/index`，无需改动；
3. **集群暂时不可达时**（虚拟机重启中、本机脱网）：producer/consumer 启动失败只 warn，后端照常起来，
   商品照常能改（索引事件丢弃），集群恢复后由 60 秒一次的重连任务自动接上 —— 这是 §4.1 选原生 client 的直接原因；
4. 单元测试**不连 broker**（Mockito），沿用现有 104 条回归的写法：

| 新增测试 | 覆盖 |
|---|---|
| `RagEventPublisherTest` | 有事务时 afterCommit 才发、事务回滚不发、broker 异常不抛出 |
| `RagIndexConsumerTest` | 正常转发、非 2xx 抛异常（触发重试）、body 非法不抛（避免毒消息反复重试） |
| `ai-service/selftest.py` 增补 | `index_product` 新增商品、下架商品删索引、token 鉴权失败 |

---

## 10. 部署（本机构建 → 虚拟机容器运行）

沿用项目规矩：**构建在本机做，容器只运行**。

```bash
# 1) 本机打产物（第一次跑会验证 rocketmq-client 5.3.2 与现有依赖是否打架）
(cd backend && mvn -q package -DskipTests)

# 2) 传到虚拟机（jar 落在 /opt/pet-mall/backend/）
scp backend/target/pet-travel-station-1.0.0.jar root@192.168.100.129:/opt/pet-mall/backend/

# 3) 宿主机 .env 追加（不入库）
#    AI_INDEX_URL=http://petmall-ai:8082/api/rag/index   ← 本地默认值是 127.0.0.1，容器里必须换服务名
#    RAG_INDEX_TOKEN=<随机串>
#    RAG_FULL_REBUILD_HOURS=24
#    ROCKETMQ_NAME_SERVER 一般不写：默认值就是集群地址，本机/容器通用

# 4) 重建两个容器（backend 换 jar、ai 换代码）
cd /opt/pet-mall && docker compose up -d --build petmall-backend petmall-ai
```

注意点：

- backend 容器在 `petmall_default` 网桥里，通过**宿主机 IP** 访问 host 网络的 broker；
  broker 的 `brokerIP1` 已经是 `192.168.100.129` / `192.168.100.132`，容器侧可达，无需额外网络改造。
  **这就是"统一 IP 和端口"的好处**：本地 `mvn spring-boot:run` 和容器用的是同一份 name-server，没有 profile 分支。
- **内存**：.129 已加到 6G（`free -m` 实测 `total 5360 / available 1746`，差额是留给 `buff/cache` 和内核），
  producer + consumer 多占的 100~150MB 完全放得下，不需要再收 JVM 堆。参照现有容器 RSS：
  `petmall-backend 564MB`、`rmqbroker-a 611MB`、`petmall-ai 117MB` —— 加完后 backend 预计 700MB 上下，仍在余量内。
- 顺带记一笔：两台虚拟机重启后，`/opt/rocketmq-cluster` 与 `/opt/pet-mall` 两套 compose 各自自启，
  谁先就绪不确定；后端因为走降级重连（§4.6），不会像 starter 那样 crash loop，这也是这版选型要保住的属性。
- 回滚：`.env` 里 `RAG_EVENT_ENABLED=false` + 重启 backend，即回到"6 小时全量重建"，不改代码、不删消息。

---

## 11. 验证清单

**本地（直连虚拟机集群）**

- [x] `mvn -q package -DskipTests` 通过（rocketmq-client 5.3.2 无依赖冲突）
- [x] `mvn test` 全绿：**113 条**（104 原有 + `RagEventPublisherTest` 5 + `RagIndexClientTest` 4）
- [~] 本机 `mvn spring-boot:run`：本机缺少指向虚拟机的 Redis 配置，联调改在容器里做（下面这些已覆盖同一条链路）
- [x] 把 `ROCKETMQ_NAME_SERVER` 故意写成 `127.0.0.1:9876` → 应用仍 `Started`、只有一条 WARN、不 crash loop
      （用 backend 镜像起了一次性容器验证，验完即删）

**虚拟机端到端**

- [x] `mqadmin clusterList` 四节点在线
- [x] 商家改商品描述 → `consumerProgress` diff=0，8 秒内完成消费
- [x] 随即 `rag_search("超敏冻干三文鱼配方幼猫低敏")` → Top-1 就是该商品（score 0.8778）
- [x] 把商品下架 → 同一查询不再召回该商品（Top-5 里已消失）
- [x] 发布一条评价并通过审核 → 评价原文可被语义检索：
      订单 691/690（已完成）+ 商品 173 提交评价 → 自动审核直接发布 → 8 秒内 `query(doc_id=='r-186')` 命中，检索 score 0.7854；
      管理员删除该评价 → 8 秒内 `doc_id=r-186` 查不到（按 doc_id 精确验证，不看"Top5 里还有没有 review"——那个商品本来就有 4 条旧评价）；
- [x] 停掉 `petmall-ai` → 改商品 166ms 成功（主链路不受影响）→ 恢复后消息被补消费，检索命中 0.9218
- [x] 非法消息体（`mqadmin sendMessage -p garbage-not-json`）→ WARN 丢弃、不进 DLQ、积压 diff=0
- [ ] 真·消费失败进 DLQ：需要让 AI 持续失败 16 次才能触发，验证成本高，暂未构造（链路已由"停服 90s 后自动补消费"覆盖）
- [x] **重启 backend 容器（broker 已就绪）→ 6 秒起来、不 crash loop**
- [x] **`docker stats`：`petmall-backend` 720MB（< 800MB）、`free -m` available 2038MB（> 1G）**
- [x] 从宿主机（`192.168.100.1`）curl `http://192.168.100.129:8082/api/rag/index` 无 token → **401**

---

## 12. 明确不做

| 不做 | 理由 |
|---|---|
| Python 直连 RocketMQ | 只有 C++ 源码包（实测 8.8KB sdist），容器里编译不现实 |
| 增量消息携带商品文本 | 文本会过期，索引必须回源拉最新 |
| 商品编辑时顺带"全量重建" | 一次编辑触发 278 条 embedding，等于把 MQ 当同步调用用 |
| 为增量/全量切换加分布式锁 | 全量永远从 DB 拉最新，增量写旧集合也无损（§5.3） |
| 消息里带 reviewId 做单条 upsert | 处理不了"评价被拒/删除"，也处理不了商品改名后评价 chunk 里的旧商品名 |
| 秒杀链路改 RocketMQ | Redis Stream 的 Lua 原子回滚与资格校验强耦合，换掉反而丢能力（`README` 已有论证） |
| 手动 Milvus compact | 定时全量重建换新集合，墓碑自然清掉 |

---

## 13. 实施顺序

1. pom 引 `rocketmq-client:5.3.2`，`application.yml` 加配置，`RagEventPublisher`（含启动降级 + 60s 重连），
   此时**还没接发布点，行为与今天完全一致**，可先单独验证"集群通不通、连不上会不会拖垮启动"
2. AI 侧 `POST /api/rag/index` + `rag.index_product()` + 鉴权（可用 curl 单独验证）
3. 后端 `RagIndexConsumer` + `RestTemplate` 客户端（先手动 `mqadmin sendMessage` 灌一条消息验证闭环）
4. 接上 8 个发布点（先商品 4 处，验证通过再加评价 4 处）
5. 全量重建降频到 24h + `/health` 新鲜度字段
6. 本机编译、单测、传 jar、`docker compose up -d --build`，按 §11 逐条验收
7. 回写 `TODO.md` 第 6 项状态 + 本文件顶部“状态：已实现” + 实测数据（消费延迟、embedding 调用量对比）
