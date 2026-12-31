# 慢 SQL 分析：EXPLAIN 实测与索引决策（2026-12-09）

> 结论先行：**当前数据量下（商品 167 / 订单 88 / 评价 135），EXPLAIN 显示的
> "全表扫描 + filesort"全部是优化器的正确决策**——表太小，走索引回表反而更贵。
> 本次工作不是"加索引让查询变快"，而是用 EXPLAIN 证明现状合理、并为数据量增长预留索引。

## 1. 分析方法

线上 MySQL 8.0，对 4 条最高频查询执行 `EXPLAIN`，看 `type / key / rows / Extra`：

```sql
EXPLAIN SELECT p.*, c.name, u.username,
  (SELECT COUNT(*) FROM review r WHERE r.product_id=p.id AND r.status=1) AS review_count
FROM product p
LEFT JOIN category c ON p.category_id=c.id
LEFT JOIN user u ON p.merchant_id=u.id
WHERE p.status=1
ORDER BY p.create_time DESC, p.id DESC LIMIT 12 OFFSET 0;
```

## 2. 四条查询的 EXPLAIN 结果

### 2.1 商品列表分页（首页最高频）

| 列 | 值 |
|---|---|
| type | `ALL`（全表扫描） |
| possible_keys | `idx_status, idx_status_create` |
| key | **NULL**（没用索引） |
| rows | 167（表里就 167 行） |
| Extra | `Using where; Using filesort` |

**为什么不用索引**：`WHERE status=1` 命中 166/167 行（filtered 99.4%）。
优化器算过账：走 `idx_status_create` 要回表 166 次，不如顺序扫全表 + 内存排序 167 行。
**这是正确决策**。

### 2.2 订单按用户分页

| 列 | 值 |
|---|---|
| type | `ref` |
| key | `uk_user_activity`（不是 idx_user_id） |
| rows | 1 |
| Extra | `Using filesort` |

该用户只有 1 单。优化器选哪个索引都一样，filesort 1 行成本为 0。

### 2.3 评价分页（商品详情页）

| 列 | 值 |
|---|---|
| type | `ref` |
| key | `idx_product_id` |
| rows | 19 |
| Extra | `Using filesort` |

一个商品 19 条评价，排序成本可忽略。

### 2.4 支付定时查单

| 列 | 值 |
|---|---|
| type | `ref` / `eq_ref` |
| key | `idx_status` → `uk_order_id` |
| rows | 1 |
| Extra | `Using index; Using temporary` |

待支付订单 0~1 条，定时任务每 30 秒扫一次，成本可忽略。

## 3. 索引决策：为什么还是加了三个联合索引

```sql
ALTER TABLE product ADD INDEX idx_status_create (status, create_time, id);
ALTER TABLE review  ADD INDEX idx_product_status_time (product_id, status, create_time);
ALTER TABLE payment ADD INDEX idx_method_status_time (payment_method, status, create_time);
```

**现在不会被用**（数据量小，优化器故意不用），但：

| 索引 | 什么时候开始生效 |
|---|---|
| `idx_status_create` | 商品数上千、且 `status=1` 只占一小部分时（比如大量下架商品） |
| `idx_product_status_time` | 单个商品评价上百条时 |
| `idx_method_status_time` | 待支付订单堆积、定时查单扫描变慢时 |

这是**面向增长的索引设计**：提前建好，数据涨上来后优化器自动切换，不需要线上ALTER（大表加索引会锁表/耗时）。

**加了索引的副作用**：每次 INSERT/UPDATE 多维护 3 个 B+Tree。当前写入量极低（演示项目），可忽略。

## 4. 真正的性能优化不在这里

这个项目用户感知的瓶颈从来不是 SQL：
- 首页慢 → 是 OSS 公网图片下载（已加 `loading="lazy"`）；
- 列表查询 → 已加 Redis 缓存 + SQL 分页（`CacheListHelper`，见 `docs/infra/list-pagination-cache-v1.md`）；
- 秒杀并发 → 已用 Redis Stream 削峰 + 三层幂等（见 `docs/trade/seckill-design-v1.md`）。

**SQL 索引是"未来保险"，不是当前瓶颈的解药**。面试时能说清这个区别，比"我加了索引所以变快了"更有说服力——后者经不起 EXPLAIN 追问。

## 5. 面试话术（可直接用）

> "我用 EXPLAIN 分析了高频查询，发现商品列表走了全表扫描 + filesort。但我没有直接说'加索引优化'——
> 先看 rows：status=1 命中 166/167 行，说明优化器判断全表扫描比索引回表更便宜，这是正确决策。
> 我仍然加了 `(status, create_time, id)` 联合索引，但定位是**面向数据量增长的预备索引**，
> 而不是当前的性能修复。当前真正的性能手段是 Redis 缓存 + 分页 + 图片懒加载。"
