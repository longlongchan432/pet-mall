"""RAG 建库脚本（docs/ai/rag-v1.md §4）：HTTP 拉商品/评价 → embedding → 写 Milvus。

运行：python build_rag_index.py [--dry-run]
- --dry-run 只统计 chunk 数，不调 embedding / 不写 Milvus（验证数据拉取）
- 重复执行幂等：先 drop 旧 collection 再重建
- ai-service 只通过 HTTP 访问商城，不直连 DB（分层红线）
"""
import os
import sys
import time

import httpx

import config
import rag

DRY_RUN = "--dry-run" in sys.argv


def fetch_products():
    """分页拉全部上架商品（后端 size 上限 60，需翻页）。"""
    products, page = [], 1
    while True:
        resp = httpx.get(config.MALL_API_BASE + "/product/public/list",
                         params={"page": page, "size": 60, "status": 1},
                         timeout=20, trust_env=False)
        data = resp.json().get("data") or {}
        batch = data.get("list") or []
        products.extend(batch)
        total = data.get("total") or 0
        if len(batch) < 60 or len(products) >= total:
            break
        page += 1
        if page > 20:
            break
    return products


def fetch_reviews(product_id):
    """拉某商品评价（公开接口，只含审核通过）。"""
    try:
        resp = httpx.get(config.MALL_API_BASE + f"/review/product/{product_id}",
                         timeout=10, trust_env=False)
        return resp.json().get("data") or []
    except Exception:
        return []


def build_chunks(products):
    """组装 chunk：商品描述 + 评价原文。"""
    chunks = []
    for p in products:
        pid = p.get("id")
        name = (p.get("name") or "").strip()
        desc = (p.get("description") or "").strip()
        if desc:
            chunks.append({
                "doc_id": f"p-{pid}", "product_id": int(pid), "source": "product",
                "text": f"【商品：{name}】{desc}"[:2000],
                "product_name": name, "rating": 0,
            })
        for r in fetch_reviews(pid):
            content = (r.get("content") or "").strip()
            if not content:
                continue
            chunks.append({
                "doc_id": f"r-{r.get('id')}", "product_id": int(pid), "source": "review",
                "text": f"【{name} 的评价 {r.get('rating', 0)}星】{content[:200]}",
                "product_name": name, "rating": int(r.get("rating") or 0),
            })
    return chunks


def build_image_chunks(products, cache=None):
    """商品图的视觉特征卡 chunk（docs/ai/visual-product-match-v2.md §5.1）。

    `i-{pid}` + `source=image` + `text=card_to_text(卡)`。
    同一张图被多个商品复用时只标注一次（按 URL 缓存），失败的商品直接跳过、不阻断建库。
    """
    import image_card

    cache = image_card.load_cache() if cache is None else cache
    chunks, described = [], 0
    for p in products:
        pid = p.get("id")
        img = (p.get("image") or "").strip()
        if not pid or not img.startswith(("http://", "https://")):
            continue
        card = image_card.describe_with_cache(img, cache)
        if card is None:
            continue
        described += 1
        chunks.append({
            "doc_id": f"i-{pid}", "product_id": int(pid), "source": "image",
            "text": image_card.card_to_text(card)[:2000],
            "product_name": (p.get("name") or "").strip(), "rating": 0,
        })
    print(f"图片特征卡: {described} 个商品有卡，共 {len(chunks)} 个 image chunk（缓存 {len(cache)} 张图）", flush=True)
    return chunks


def write_milvus(chunks, collection_name=None):
    """批量 embedding + 写入 Milvus collection。

    collection_name=None 时走旧行为（drop 默认集合重建，手动脚本用）；
    传名字时写新集合、不碰旧库（§12 蓝绿刷新用）。
    """
    from pymilvus import connections, Collection, CollectionSchema, FieldSchema, DataType, utility

    alias = "petmall_rag_build"
    connections.connect(alias=alias, host=config.MILVUS_HOST, port=config.MILVUS_PORT, timeout=10)
    name = collection_name or config.RAG_COLLECTION
    if utility.has_collection(name, using=alias):
        utility.drop_collection(name, using=alias)

    fields = [
        FieldSchema("doc_id", DataType.VARCHAR, max_length=64, is_primary=True),
        FieldSchema("product_id", DataType.INT64),
        FieldSchema("source", DataType.VARCHAR, max_length=16),
        FieldSchema("text", DataType.VARCHAR, max_length=2048),
        FieldSchema("product_name", DataType.VARCHAR, max_length=100),
        FieldSchema("rating", DataType.INT8),
        FieldSchema("embedding", DataType.FLOAT_VECTOR, dim=config.EMBED_DIM),
    ]
    col = Collection(name, schema=CollectionSchema(fields, "pet-mall 商品/评价知识库"), using=alias)

    # 批量 embedding（DashScope 单次 ≤10 条）
    vectors = []
    batch = 10
    for i in range(0, len(chunks), batch):
        part = chunks[i:i + batch]
        vecs = rag.embed([c["text"] for c in part])
        if not vecs:
            raise RuntimeError("embedding 失败（未配置 key 或额度不足），建库中止")
        vectors.extend(vecs)
        print(f"  embedding {min(i + batch, len(chunks))}/{len(chunks)}", flush=True)

    col.insert([
        [c["doc_id"] for c in chunks],
        [c["product_id"] for c in chunks],
        [c["source"] for c in chunks],
        [c["text"] for c in chunks],
        [c["product_name"] for c in chunks],
        [c["rating"] for c in chunks],
        vectors,
    ])
    # flush 把 buffer 里的数据刷到 segment，否则 create_index/load 后 num_entities 可能是 0
    col.flush()
    col.create_index("embedding", {"index_type": "IVF_FLAT", "metric_type": "COSINE", "params": {"nlist": 128}})
    col.load()
    print(f"写入完成: {col.num_entities} 条 → {name}")


def main():
    print("拉取商品...")
    products = fetch_products()
    print(f"商品数: {len(products)}")
    print("拉取评价 + 组装 chunks...")
    chunks = build_chunks(products)
    n_product = sum(1 for c in chunks if c["source"] == "product")
    n_review = sum(1 for c in chunks if c["source"] == "review")
    print("生成图片特征卡...")
    chunks += build_image_chunks(products)
    n_image = sum(1 for c in chunks if c["source"] == "image")
    print(f"chunks: {len(chunks)}（商品描述 {n_product} / 评价 {n_review} / 图片特征卡 {n_image}）")

    if DRY_RUN:
        print("[dry-run] 跳过 embedding 和 Milvus 写入")
        return
    if not chunks:
        print("无数据，跳过")
        return
    write_milvus(chunks)
    # 手动重建后也切指针到新集合（write_milvus drop 重建的是同一名字，切不切都一样，保持一致）
    if hasattr(config, "RAG_COLLECTION"):
        try:
            import rag
            rag.switch_active(config.RAG_COLLECTION)
        except Exception:
            pass


if __name__ == "__main__":
    main()
