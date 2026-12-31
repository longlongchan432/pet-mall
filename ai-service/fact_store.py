"""L2 长期记忆的永久存档层：Milvus petmall_user_facts（docs/ai/longterm-memory-milvus-v1.md）。

职责：insert / delete / load_all。永不抛异常，失败返回 False/[]——
上层 memory.py 的 Redis 热路径照常工作，Milvus 只是永久保险柜。
复用 rag.py 的 embedding 客户端（同一个 bge-m3），但 collection 独立。
"""
import logging
import time
import uuid

import config

log = logging.getLogger(__name__)

_collection = None
_failed = False
_initialized = False
_disabled = False   # 自测时置 True：完全跳过 Milvus，只走 Redis 热路径（绝不污染真实 collection）


def _client():
    """Milvus collection，懒加载 + 失败熔断。"""
    global _collection, _failed, _initialized
    if _failed or _disabled:
        return None
    if _initialized:
        return _collection
    _initialized = True
    try:
        from pymilvus import connections, utility, Collection, FieldSchema, DataType, CollectionSchema
        alias = "petmall_facts"
        if alias not in connections.list_connections():
            connections.connect(alias=alias, host=config.MILVUS_HOST,
                                port=config.MILVUS_PORT, timeout=3)
        name = config.MEMORY_FACTS_COLLECTION
        if not utility.has_collection(name, using=alias):
            fields = [
                FieldSchema(name="fact_id", dtype=DataType.VARCHAR, max_length=64, is_primary=True),
                FieldSchema(name="user_id", dtype=DataType.VARCHAR, max_length=32),
                FieldSchema(name="fact_text", dtype=DataType.VARCHAR, max_length=512),
                FieldSchema(name="created_at", dtype=DataType.INT64),
                FieldSchema(name="embedding", dtype=DataType.FLOAT_VECTOR, dim=config.EMBED_DIM),
            ]
            schema = CollectionSchema(fields, description="用户长期记忆事实（永久存档）")
            col = Collection(name, schema=schema, using=alias)
            col.create_index("embedding", {"metric_type": "COSINE", "index_type": "IVF_FLAT",
                                           "params": {"nlist": 128}}, using=alias)
            log.info("创建事实集合 %s", name)
        else:
            col = Collection(name, using=alias)
        col.load()
        _collection = col
        return col
    except Exception as e:
        log.warning("Milvus 事实库连接失败，降级为仅 Redis: %s", str(e)[:200])
        _failed = True
        return None


def _embed(text):
    """复用 rag.py 的 embedding（同一个客户端，共享额度/熔断）。"""
    try:
        import rag
        vecs = rag.embed([text])
        return vecs[0] if vecs else None
    except Exception as e:
        log.debug("事实向量化失败: %s", e)
        return None


def insert(user_id, text, created_at=None):
    """插入一条事实。成功 True，失败 False（不抛异常）。"""
    col = _client()
    if col is None:
        return False
    vec = _embed(text)
    if vec is None:
        return False
    try:
        # pymilvus insert 按列传：每个字段一个列表，不是按行传
        col.insert([
            [str(uuid.uuid4())],
            [str(user_id)],
            [text[:512]],
            [int(created_at or time.time())],
            [vec],
        ])
        col.flush()
        return True
    except Exception as e:
        log.warning("事实写入 Milvus 失败 user=%s: %s", user_id, str(e)[:200])
        return False


def delete_by_texts(user_id, texts):
    """按 user_id + fact_text 精确删除。texts 为空时删该用户全部。"""
    col = _client()
    if col is None:
        return False
    escaped = lambda s: str(s).replace("\\", "\\\\").replace('"', '\\"')
    try:
        if texts:
            values = ",".join('"' + escaped(t) + '"' for t in texts)
            expr = f'user_id == "{escaped(str(user_id))}" && fact_text in [{values}]'
        else:
            expr = f'user_id == "{escaped(str(user_id))}"'
        col.delete(expr)
        col.flush()
        return True
    except Exception as e:
        log.warning("事实删除失败 user=%s: %s", user_id, str(e)[:200])
        return False


def load_all(user_id):
    """按 user_id 拉全部事实（回灌用）。返回 [{text, created_at}]，失败 []。"""
    col = _client()
    if col is None:
        return []
    escaped = lambda s: str(s).replace("\\", "\\\\").replace('"', '\\"')
    try:
        rows = col.query(
            expr=f'user_id == "{escaped(str(user_id))}"',
            output_fields=["fact_text", "created_at"],
            limit=200,
        )
        return [{"text": r["fact_text"], "created_at": int(r["created_at"])} for r in rows]
    except Exception as e:
        log.warning("事实回灌失败 user=%s: %s", user_id, str(e)[:200])
        return []


def _reset_for_test():
    """仅供自测：重置连接缓存和失败标志。"""
    global _collection, _failed, _initialized
    _collection = None
    _failed = False
    _initialized = False
