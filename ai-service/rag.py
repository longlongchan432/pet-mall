"""RAG 检索层：硅基流动 embedding + Milvus 向量检索（docs/rag-v1.md）。

设计要点：
- 上层 rag_search(query, top_k) 一个函数，失败一律返回带 error 的 dict，不抛异常；
- 没配 key / 额度不足 / Milvus 连不上 / collection 不存在 → 都降级，模型走 Function Calling；
- embedding 用 OpenAI 兼容接口（项目已有 openai SDK），向量检索用 pymilvus；
- 蓝绿集合：_active_collection 内存指针，重建写时间戳集合后原子切换，用户查询零空窗（§12）。
"""
import logging
import time

import config

log = logging.getLogger(__name__)

_embed_client = None
_embed_failed = False
_milvus_failed = False

# §12 蓝绿切换：当前生效的 collection 名（启动时从本地文件恢复）
_active_collection = None
_refreshing = False
from pathlib import Path
_ACTIVE_FILE = Path(__file__).parent / "data" / "rag_active.txt"   # /app/data 已在 compose 挂载卷


def _read_active_file() -> str:
    """从本地小文件读当前生效的 collection 名（容器重启不丢）。"""
    try:
        return _ACTIVE_FILE.read_text(encoding="utf-8").strip()
    except Exception:
        return ""


def current_collection() -> str:
    """当前生效的 collection 名（未初始化时从文件读，再回退到配置默认名）。"""
    return _active_collection or _read_active_file() or config.RAG_COLLECTION


def switch_active(new_name: str) -> None:
    """原子切换生效集合：先落盘再改内存指针。"""
    global _active_collection
    _ACTIVE_FILE.parent.mkdir(parents=True, exist_ok=True)
    _ACTIVE_FILE.write_text(new_name, encoding="utf-8")
    _active_collection = new_name
    log.info("RAG 生效集合切换为 %s", new_name)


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
        name = current_collection()
        if not utility.has_collection(name, using=alias):
            return None
        return Collection(name, using=alias)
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


def refresh_if_stale(force: bool = False) -> bool:
    """后台刷新知识库（§12）：写时间戳新集合 → 原子切换 → 删旧集合。

    返回是否完成刷新。正在刷新时直接跳过（防重叠）；失败时旧集合继续服务。
    """
    global _refreshing
    if _refreshing and not force:
        log.info("RAG 刷新正在进行，跳过本次触发")
        return False
    if not config.DASHSCOPE_EMBED_KEY:
        log.info("未配置 embedding key，跳过 RAG 刷新")
        return False
    _refreshing = True
    old = current_collection()
    new = f"petmall_rag_{time.strftime('%Y%m%d_%H%M%S')}"
    try:
        import build_rag_index as builder
        products = builder.fetch_products()
        chunks = builder.build_chunks(products)
        if not chunks:
            log.warning("RAG 刷新：无有效数据，跳过")
            return False
        builder.write_milvus(chunks, collection_name=new)   # 写新集合，不碰旧库
        switch_active(new)                                   # 原子切换（毫秒级）

        # 切完后清理旧集合（保留一个上一代，防误删）
        from pymilvus import connections, utility
        alias = "petmall_rag_cleanup"
        if alias not in connections.list_connections():
            connections.connect(alias=alias, host=config.MILVUS_HOST, port=config.MILVUS_PORT, timeout=3)
        cols = utility.list_collections(using=alias)
        rags = sorted([c for c in cols if c.startswith("petmall_rag_")])
        for stale in rags[:-2]:        # 只保留最新 2 个（当前 + 上一代）
            try:
                utility.drop_collection(stale, using=alias)
                log.info("清理旧 RAG 集合 %s", stale)
            except Exception as e:
                log.debug("清理旧集合失败 %s: %s", stale, e)
        log.info("RAG 刷新完成：%d chunks → %s（旧 %s）", len(chunks), new, old)
        return True
    except Exception as e:
        log.warning("RAG 刷新失败，旧集合 %s 继续服务: %s", old, str(e)[:200])
        # 新集合可能写了一部分，清掉避免残留
        try:
            from pymilvus import connections, utility
            alias = "petmall_rag_cleanup"
            if alias not in connections.list_connections():
                connections.connect(alias=alias, host=config.MILVUS_HOST, port=config.MILVUS_PORT, timeout=3)
            if utility.has_collection(new, using=alias):
                utility.drop_collection(new, using=alias)
        except Exception:
            pass
        return False
    finally:
        _refreshing = False


def health() -> dict:
    """调试用：embedding 与 Milvus 的连通状态。"""
    return {
        "embed_key_configured": bool(config.DASHSCOPE_EMBED_KEY),
        "embed_failed": _embed_failed,
        "milvus": "ok" if _milvus_collection(connect_only=True) else "unavailable",
        "collection": current_collection(),
        "refreshing": _refreshing,
    }


def _reset_for_test():
    """仅供自测：重置失败标志和客户端缓存。"""
    global _embed_client, _embed_failed, _milvus_failed, _active_collection, _refreshing
    _embed_client = None
    _embed_failed = False
    _milvus_failed = False
    _active_collection = None
    _refreshing = False
