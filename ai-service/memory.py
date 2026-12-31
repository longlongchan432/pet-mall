"""记忆层：L1 会话记忆 + L2 用户长期记忆，存储后端为 Redis（docs/ai/ai-memory-v1.md §11）。

对外函数签名与旧版 JSON 实现完全一致，agent.py / main.py / 前端零改动。

Redis key（统一前缀 petmall:ai:mem:，与限流 petmall:ai:rate:* 隔离）：
  session:{session_id}   Hash   messages(JSON)/user_id/updated_at，TTL 7 天（对话时续期）
  sessions:{user_id}     ZSet   session_id → updated_at，用于会话列表和 LRU 裁剪
  facts:{user_id}        List   每条一个 fact JSON，最多 20 条，TTL 30 天

降级：Redis 不可用时退回进程内 dict（当前进程对话照常，重启丢失），日志 warn 一次，
      不像限流那样"每次重试卡 2 秒"——_failed 标志一次判定后不再重试。
"""
import json
import logging
import time

import config

log = logging.getLogger(__name__)

_client = None
_failed = False          # Redis 判定不可用后不再反复重试
_fallback = {"sessions": {}, "users": {}}   # 降级用的进程内存储


def _redis():
    """Redis 客户端（复用 ratelimit.py 的同款配置）；不可用时返回 None。"""
    global _client, _failed
    if not config.REDIS_HOST or _failed:
        return None
    if _client is None:
        try:
            import redis
            _client = redis.Redis(
                host=config.REDIS_HOST, port=config.REDIS_PORT,
                password=config.REDIS_PASSWORD, db=config.REDIS_DB,
                decode_responses=True,
                socket_connect_timeout=2, socket_timeout=2,
            )
            _client.ping()
        except Exception as e:
            log.warning("Redis 不可用，记忆层降级为进程内缓存: %s", e)
            _failed = True
            _client = None
    return _client


def _k(name):
    return config.MEMORY_KEY_PREFIX + name


def _tombstone_key(uid):
    return _k("tombstone:" + str(uid))


def _add_tombstone(uid, texts):
    """删除事实但 Milvus 删除失败时留墓碑，防止 30 天后回灌把已删事实拉回来。"""
    r = _redis()
    if r is None or not texts:
        return
    try:
        pipe = r.pipeline()
        for t in texts:
            pipe.sadd(_tombstone_key(uid), t)
        pipe.expire(_tombstone_key(uid), config.MEMORY_TTL_TOMBSTONE)
        pipe.execute()
    except Exception as e:
        log.debug("写墓碑失败 user=%s: %s", uid, e)


def _get_tombstones(uid):
    r = _redis()
    if r is None:
        return set()
    try:
        return r.smembers(_tombstone_key(uid)) or set()
    except Exception:
        return set()


def _remove_tombstone(uid, text):
    r = _redis()
    if r is None:
        return
    try:
        r.srem(_tombstone_key(uid), text)
    except Exception:
        pass


def _rehydrate_facts(uid):
    """Redis 缓存空时从 Milvus 永久存档回灌，重建 30 天 TTL。返回事实列表。"""
    if not uid:
        return []
    try:
        import fact_store
        rows = fact_store.load_all(uid)
        if not rows:
            return []
        tombstones = _get_tombstones(uid)
        facts = [{"text": r["text"], "created_at": r["created_at"]}
                 for r in rows if r["text"] not in tombstones][-config.MAX_FACTS:]
        r = _redis()
        if r is not None and facts:
            pipe = r.pipeline()
            key = _k("facts:" + str(uid))
            pipe.delete(key)
            for f in facts:
                pipe.rpush(key, json.dumps(f, ensure_ascii=False))
            pipe.expire(key, config.MEMORY_TTL_FACTS)
            pipe.execute()
            log.info("长期记忆从 Milvus 回灌 user=%s 条数=%d", uid, len(facts))
        return facts
    except Exception as e:
        log.debug("长期记忆回灌失败 user=%s: %s", uid, e)
        return []


# ---- L1 会话记忆 ----


def get_history(session_id: str) -> list:
    """取某会话历史（无则空表）。"""
    if not session_id:
        return []
    r = _redis()
    if r is None:
        return list(_fallback["sessions"].get(session_id, {}).get("messages", []))
    try:
        raw = r.hget(_k("session:" + session_id), "messages")
        return json.loads(raw) if raw else []
    except Exception as e:
        log.debug("读会话历史失败 session=%s: %s", session_id, e)
        return []


def save_session(session_id: str, user_id, messages: list) -> None:
    """写入会话历史（裁剪 MAX_HISTORY + 会话数 LRU 裁剪 + TTL 续期）。"""
    if not session_id:
        return
    messages = messages[-config.MAX_HISTORY:]
    uid = str(user_id) if user_id else ""
    now = int(time.time())
    r = _redis()
    if r is None:
        sessions = _fallback["sessions"]
        sessions[session_id] = {"user_id": uid, "messages": messages, "updated_at": now}
        if len(sessions) > config.MAX_SESSIONS:
            oldest = sorted(sessions.items(), key=lambda kv: kv[1].get("updated_at", 0))
            for sid, _ in oldest[: len(sessions) - config.MAX_SESSIONS]:
                sessions.pop(sid, None)
        return
    try:
        pipe = r.pipeline()
        key = _k("session:" + session_id)
        pipe.hset(key, mapping={
            "user_id": uid,
            "messages": json.dumps(messages, ensure_ascii=False),
            "updated_at": str(now),
        })
        pipe.expire(key, config.MEMORY_TTL_SESSION)
        # 未登录会话用空 uid 索引（sessions:），与旧版 JSON 行为一致
        idx = _k("sessions:" + uid)
        pipe.zadd(idx, {session_id: now})
        # LRU：先查出要淘汰的最旧 session_id，删它们的 key，再删 ZSet 成员
        overflow = max(0, r.zcard(idx) - config.MAX_SESSIONS)
        if overflow:
            victims = r.zrange(idx, 0, overflow - 1)
            for victim in victims:
                pipe.delete(_k("session:" + victim))
            pipe.zremrangebyrank(idx, 0, overflow - 1)
        pipe.execute()
    except Exception as e:
        log.debug("写会话历史失败 session=%s: %s", session_id, e)


def get_session_user(session_id: str):
    """该会话绑定的 user_id（未登录/未知返回 None）。"""
    if not session_id:
        return None
    r = _redis()
    if r is None:
        return _fallback["sessions"].get(session_id, {}).get("user_id") or None
    try:
        uid = r.hget(_k("session:" + session_id), "user_id")
        return uid or None
    except Exception:
        return None


def _clean_title(text) -> str:
    """压缩空白 + 去掉首尾标点/引号。"""
    t = " ".join((text or "").split())
    return t.strip(' \u3000，。！？!?.,;；:：、\'"“”‘’()（）[]【】<>《》')


def _session_title(messages: list, limit: int = None) -> str:
    """会话标题：前三个用户问题摘要，首问太短才借后两问。"""
    limit = limit or config.SESSION_TITLE_LEN
    qs = [_clean_title(m.get("content")) for m in messages if m.get("role") == "user"]
    qs = [q for q in qs[:3] if q]
    if not qs:
        return ""
    title = qs[0]
    if len(title) < 6:
        for q in qs[1:]:
            title = (title + " " + q).strip()
            if len(title) >= 6:
                break
    return title[:limit] + "…" if len(title) > limit else title


def list_sessions(user_id) -> list:
    """当前用户的会话列表，按 updated_at 倒序。"""
    uid = str(user_id) if user_id else ""
    r = _redis()
    if r is None:
        out = []
        for sid, s in _fallback["sessions"].items():
            if (s.get("user_id") or "") != uid:
                continue
            msgs = s.get("messages", [])
            out.append({"session_id": sid, "title": _session_title(msgs),
                        "updated_at": s.get("updated_at", 0), "message_count": len(msgs)})
        out.sort(key=lambda x: x["updated_at"], reverse=True)
        return out
    try:
        idx = _k("sessions:" + uid)
        sids = r.zrevrange(idx, 0, -1)
        out = []
        for sid in sids:
            raw = r.hget(_k("session:" + sid), "messages")
            if raw is None:
                r.zrem(idx, sid)   # 惰性清理：会话 key 已过期，索引也删掉
                continue
            msgs = json.loads(raw)
            out.append({"session_id": sid, "title": _session_title(msgs),
                        "updated_at": int(r.hget(_k("session:" + sid), "updated_at") or 0),
                        "message_count": len(msgs)})
        return out
    except Exception as e:
        log.debug("列会话失败 user=%s: %s", uid, e)
        return []


def delete_session(session_id: str, user_id) -> dict:
    """物理删除；校验归属。返回 {ok, reason}。"""
    owner = get_session_user(session_id) or ""
    expected = str(user_id) if user_id else ""
    if owner != expected:
        # 区分 not_found / forbidden
        r = _redis()
        exists = (r is not None and r.exists(_k("session:" + session_id))) or (
            r is None and session_id in _fallback["sessions"])
        return {"ok": False, "reason": "not_found" if not exists else "forbidden"}
    r = _redis()
    if r is None:
        _fallback["sessions"].pop(session_id, None)
    else:
        try:
            r.delete(_k("session:" + session_id))
            r.zrem(_k("sessions:" + owner), session_id)
        except Exception as e:
            log.debug("删会话失败 session=%s: %s", session_id, e)
    return {"ok": True, "removed": 1}


# ---- L2 用户长期记忆 ----


def get_facts(user_id) -> list:
    """取用户全部长期记忆（原始 dict 列表，注入层只取 text）。"""
    if not user_id:
        return []
    r = _redis()
    if r is None:
        return list(_fallback["users"].get(str(user_id), {}).get("facts", []))
    try:
        facts = [json.loads(x) for x in r.lrange(_k("facts:" + str(user_id)), 0, -1)]
        if facts:
            return facts
        # Redis 缓存空（首次/过期/丢失）→ 从 Milvus 永久存档回灌
        return _rehydrate_facts(str(user_id))
    except Exception:
        return []


def _normalize(text: str) -> str:
    return " ".join((text or "").split()).lower()


def add_fact(user_id, text: str) -> dict:
    """存一条长期记忆；重复（规范化相同或互为子串且短句≥6字）不新增。"""
    text = (text or "").strip()
    if not user_id or not text:
        return {"saved": False, "message": "参数不完整"}

    r = _redis()
    if r is None:
        entry = _fallback["users"].setdefault(str(user_id), {"facts": [], "updated_at": int(time.time())})
        facts = entry["facts"]
    else:
        try:
            facts = [json.loads(x) for x in r.lrange(_k("facts:" + str(user_id)), 0, -1)]
        except Exception:
            facts = []

    norm = _normalize(text)
    for f in facts:
        old = _normalize(f.get("text", ""))
        if not old:
            continue
        if old == norm:
            return {"saved": False, "message": "这条信息之前已经记过了", "total": len(facts)}
        if len(old) >= 6 and len(norm) >= 6 and (old in norm or norm in old):
            return {"saved": False, "message": "这条信息之前已经记过了", "total": len(facts)}

    fact = {"text": text, "created_at": int(time.time())}
    # 去重校验时若 Redis 为空但 Milvus 有（回灌刚触发），facts 已是回灌结果，正常判断
    facts.append(fact)
    evicted = []
    if len(facts) > config.MAX_FACTS:
        evicted = [f.get("text") for f in facts[:-config.MAX_FACTS]]
        facts = facts[-config.MAX_FACTS:]   # 超限丢最旧
        # 同步删除被淘汰 facts 的永久存档，否则 30 天后回灌把它们拉回来
        if evicted:
            try:
                import fact_store
                fact_store.delete_by_texts(str(user_id), evicted)
            except Exception as e:
                log.debug("淘汰事实删除 Milvus 失败 user=%s: %s", user_id, e)
                _add_tombstone(str(user_id), evicted)

    if r is None:
        entry["facts"] = facts
        entry["updated_at"] = int(time.time())
    else:
        try:
            key = _k("facts:" + str(user_id))
            pipe = r.pipeline()
            pipe.delete(key)
            for f in facts:
                pipe.rpush(key, json.dumps(f, ensure_ascii=False))
            pipe.expire(key, config.MEMORY_TTL_FACTS)
            pipe.execute()
        except Exception as e:
            log.debug("写长期记忆失败 user=%s: %s", user_id, e)

    # 永久存档双写（失败不阻断 Redis 主路径）
    try:
        import fact_store
        if fact_store.insert(str(user_id), text, fact["created_at"]):
            _remove_tombstone(str(user_id), text)   # 重新添加相同事实 → 移出墓碑
    except Exception as e:
        log.debug("事实写入 Milvus 失败 user=%s: %s", user_id, e)

    return {"saved": True, "message": "已记住", "total": len(facts)}


def forget_facts(user_id, keyword: str = "", clear_all: bool = False) -> dict:
    """删除长期记忆：关键词模糊匹配或全部清空。"""
    if not user_id:
        return {"removed": 0, "message": "未登录，无记忆可删"}
    facts = get_facts(user_id)
    if not facts:
        return {"removed": 0, "message": "该用户没有记忆"}
    if clear_all:
        removed, kept = len(facts), []
    else:
        kw = (keyword or "").strip().lower()
        if not kw:
            return {"removed": 0, "message": "请提供关键词或 all=true"}
        kept = [f for f in facts if kw not in (f.get("text", "") or "").lower()]
        removed = len(facts) - len(kept)
        if not removed:
            return {"removed": 0, "message": f"没有找到包含“{keyword}”的记忆"}
    removed_texts = [f.get("text") for f in facts if f not in kept] if not clear_all else [f.get("text") for f in facts]
    # 同步删 Milvus 永久存档；失败则留墓碑防回灌复活
    try:
        import fact_store
        if not fact_store.delete_by_texts(str(user_id), removed_texts):
            _add_tombstone(str(user_id), removed_texts)
    except Exception as e:
        log.debug("删 Milvus 事实失败 user=%s: %s", user_id, e)
        _add_tombstone(str(user_id), removed_texts)
    r = _redis()
    if r is None:
        if clear_all:
            _fallback["users"].pop(str(user_id), None)
        else:
            _fallback["users"].setdefault(str(user_id), {})["facts"] = kept
    else:
        try:
            key = _k("facts:" + str(user_id))
            r.delete(key)
            for f in kept:
                r.rpush(key, json.dumps(f, ensure_ascii=False))
            if kept:
                r.expire(key, config.MEMORY_TTL_FACTS)
        except Exception as e:
            log.debug("删长期记忆失败 user=%s: %s", user_id, e)
    return {"removed": removed, "message": f"已删除 {removed} 条记忆"}


def clear_user(user_id) -> dict:
    """清空某用户长期记忆（REST 用）。"""
    if not user_id:
        return {"removed": 0}
    all_facts = get_facts(user_id)
    removed = len(all_facts)
    try:
        import fact_store
        if not fact_store.delete_by_texts(str(user_id), []):  # 空列表 = 删该用户全部
            _add_tombstone(str(user_id), [f.get("text") for f in all_facts])
    except Exception as e:
        log.debug("清空 Milvus 事实失败 user=%s: %s", user_id, e)
        _add_tombstone(str(user_id), [f.get("text") for f in all_facts])
    r = _redis()
    if r is None:
        _fallback["users"].pop(str(user_id), None)
    else:
        try:
            r.delete(_k("facts:" + str(user_id)))
            r.delete(_tombstone_key(user_id))   # 全清时墓碑也清掉
        except Exception:
            pass
    return {"removed": removed}


def stats() -> dict:
    """调试用：会话数 / 用户数 / 事实数（Redis 用 SCAN，降级用 dict）。"""
    r = _redis()
    if r is None:
        d = _fallback
        return {"sessions": len(d["sessions"]), "users": len(d["users"]),
                "facts": sum(len(u.get("facts", [])) for u in d["users"].values())}
    try:
        sessions = sum(1 for _ in r.scan_iter(match=_k("session:*"), count=100))
        fact_keys = list(r.scan_iter(match=_k("facts:*"), count=100))
        facts = sum(r.llen(k) for k in fact_keys)
        return {"sessions": sessions, "users": len(fact_keys), "facts": facts}
    except Exception:
        return {"sessions": 0, "users": 0, "facts": 0}


def _reset_for_test(clear_keys=False):
    """仅供自测：重置客户端缓存。默认绝不清 key——
    以前默认 True，_restore_memory() 切回真实前缀后调用会删光所有用户会话（2026-12-09 事故）。
    只有切到 test 前缀准备隔离测试数据时，才显式传 clear_keys=True。"""
    global _client, _failed
    _fallback.clear()
    _fallback.update({"sessions": {}, "users": {}})
    _failed = False
    if clear_keys and _client is not None:
        try:
            for k in _client.scan_iter(match=config.MEMORY_KEY_PREFIX + "*", count=100):
                _client.delete(k)
        except Exception:
            pass
    _client = None
    try:
        import fact_store
        fact_store._reset_for_test()
    except Exception:
        pass
