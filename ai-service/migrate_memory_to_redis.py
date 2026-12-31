"""一次性迁移：ai-service/data/memory.json → Redis（docs/ai/ai-memory-v1.md §11.5）。

运行方式（在 ai-service 目录下）：python migrate_memory_to_redis.py
- 读旧 JSON（不存在则退出）
- 逐条写 Redis：sessions Hash + sessions ZSet + facts List
- 迁移成功后把 JSON 改名 memory.json.bak（不删除，留底）
- 可重复运行：数据已存在时覆盖（幂等）
"""
import json
import os
import sys
from pathlib import Path

import config

SRC = Path(config.MEMORY_FILE)
if not SRC.exists():
    print("memory.json 不存在，无需迁移")
    sys.exit(0)

data = json.loads(SRC.read_text(encoding="utf-8") or "{}")
sessions = data.get("sessions", {})
users = data.get("users", {})

try:
    import redis
    r = redis.Redis(host=config.REDIS_HOST, port=config.REDIS_PORT,
                    password=config.REDIS_PASSWORD, db=config.REDIS_DB,
                    decode_responses=True, socket_connect_timeout=3)
    r.ping()
except Exception as e:
    print("Redis 连不上，迁移中止:", e)
    sys.exit(1)

P = config.MEMORY_KEY_PREFIX
migrated_sessions = 0
for sid, s in sessions.items():
    uid = str(s.get("user_id") or "")
    key = P + "session:" + sid
    r.hset(key, mapping={
        "user_id": uid,
        "messages": json.dumps(s.get("messages", []), ensure_ascii=False),
        "updated_at": str(s.get("updated_at", 0)),
    })
    r.expire(key, config.MEMORY_TTL_SESSION)
    if uid:
        r.zadd(P + "sessions:" + uid, {sid: s.get("updated_at", 0)})
    migrated_sessions += 1

migrated_facts = 0
for uid, u in users.items():
    facts = (u.get("facts") or [])[-config.MAX_FACTS:]
    key = P + "facts:" + str(uid)
    r.delete(key)
    for f in facts:
        r.rpush(key, json.dumps(f, ensure_ascii=False))
    if facts:
        r.expire(key, config.MEMORY_TTL_FACTS)
    migrated_facts += len(facts)

bak = SRC.with_suffix(".json.bak")
SRC.rename(bak)
print(f"迁移完成: {migrated_sessions} 个会话 / {migrated_facts} 条长期记忆")
print(f"原文件留底: {bak}")
