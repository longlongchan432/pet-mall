"""RAG 检索层：DashScope embedding + Milvus 向量检索（docs/rag-v1.md）。

设计要点：
- 上层 rag_search(query, top_k) 一个函数，失败一律返回带 error 的 dict，不抛异常；
- 没配 key / 额度不足 / Milvus 连不上 / collection 不存在 → 都降级，模型走 Function Calling；
- embedding 用 OpenAI 兼容接口（项目已有 openai SDK），向量检索用 pymilvus。
"""
import logging

import config

log = logging.getLogger(__name__)

_embed_client = None
_embed_failed = False
_milvus_failed = False


def _get_embed_client():
    """DashScope 的 OpenAI 兼容客户端（懒加载，失败后不再重试）。"""
    global _embed_client, _embed_failed
    if not config.DASHSCOPE_EMBED_KEY or _embed_failed:
        return None
    if _embed_client is None:
        try:
            from openai import OpenAI
            _embed_client = OpenAI(
                api_key=config.DASHSCOPE_EMBED_KEY,
                base_url=config.DASHSCOPE_EMBED_BASE,
                timeout=10,
                max_retries=0,
            )
        except Exception as e:
            log.warning("embedding 客户端初始化失败: %s", e)
            _embed_failed = True
            return None
    return _embed_client


def embed(texts: list) -> list:
    """调 DashScope 生成向量；失败返回 []（调用方降级）。"""
    global _embed_failed
    client = _get_embed_client()
    if client is None:
        return []
    try:
        # 不传 dimensions：BAAI/bge-m3 固定 1024 维，硅基流动不接受该参数（传了报 400）。
        # 若将来换回支持维度的模型，可在 config 加开关再传。
        resp = client.embeddings.create(
            model=config.EMBED_MODEL,
            input=texts,
            encoding_format="float",
        )
        return [d.embedding for d in resp.data]
    except Exception as e:
        # 额度不足 403 是长期状态，标记后不再每轮重试
        msg = str(e)
        if "quota" in msg.lower() or "403" in msg:
            _embed_failed = True
        log.warning("embedding 调用失败，RAG 降级: %s", msg[:200])
        return []


def _milvus_collection(connect_only=False):
    """连接 Milvus 并返回 collection；不存在/失败返回 None。"""
    global _milvus_failed
    if _milvus_failed:
        return None
    try:
        from pymilvus import connections, Collection, utility
        alias = "petmall_rag"
        if alias not in connections.list_connections():
            connections.connect(alias=alias, host=config.MILVUS_HOST, port=config.MILVUS_PORT,
                                timeout=3)
        if connect_only:
            return True
        if not utility.has_collection(config.RAG_COLLECTION, using=alias):
            return None
        return Collection(config.RAG_COLLECTION, using=alias)
    except Exception as e:
        log.warning("Milvus 连接失败，RAG 降级: %s", str(e)[:200])
        _milvus_failed = True
        return None


def rag_search(query: str, top_k: int = 5) -> dict:
    """语义检索商品知识库。返回 {query, matches} 或 {error}——永不抛异常。"""
    top_k = max(1, min(int(top_k or 5), 10))

    if not config.DASHSCOPE_EMBED_KEY:
        return {"error": "知识库未配置（缺少 DASHSCOPE_EMBED_KEY）"}

    vecs = embed([query])
    if not vecs:
        return {"error": "知识库暂不可用（向量化失败，可能额度不足）"}

    col = _milvus_collection()
    if col is None:
        return {"error": "知识库未建立（Milvus collection 不存在或不可达）"}

    try:
        col.load()
        res = col.search(
            data=[vecs[0]],
            anns_field="embedding",
            param={"metric_type": "COSINE", "params": {"nprobe": 8}},
            limit=top_k,
            output_fields=["text", "source", "product_id", "product_name", "rating"],
        )
        matches = []
        for hit in res[0]:
            e = hit.entity
            matches.append({
                "text": e.get("text"),
                "source": e.get("source"),
                "productId": e.get("product_id"),
                "productName": e.get("product_name"),
                "rating": e.get("rating"),
                "score": round(float(hit.distance), 4),
            })
        return {"query": query, "matches": matches}
    except Exception as e:
        log.warning("Milvus 检索失败: %s", str(e)[:200])
        return {"error": "知识库检索失败，请稍后再试"}


def health() -> dict:
    """调试用：embedding 与 Milvus 的连通状态。"""
    return {
        "embed_key_configured": bool(config.DASHSCOPE_EMBED_KEY),
        "embed_failed": _embed_failed,
        "milvus": "ok" if _milvus_collection(connect_only=True) else "unavailable",
        "collection": config.RAG_COLLECTION,
    }


def _reset_for_test():
    """仅供自测：重置失败标志和客户端缓存。"""
    global _embed_client, _embed_failed, _milvus_failed
    _embed_client = None
    _embed_failed = False
    _milvus_failed = False
