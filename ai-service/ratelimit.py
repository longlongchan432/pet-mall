"""AI 对话限流与用量统计（Redis）。

设计：
- 登录用户按 user_id 计数，未登录按客户端 IP 计数（前端经 /ai 代理，取 X-Forwarded-For）；
- 每日一次窗口：key 到当天 23:59:59 自动过期，不留历史垃圾；
- token 用「回答字符数 / 2 + 提问字符数 / 2」粗估（DeepSeek 不回传 usage，估算即可）；
- Redis 故障一律降级放行，绝不因为统计组件挂了挡住用户；
- 所有 key 带 config.REDIS_PREFIX，和虚拟机上其它系统的键隔离。

对外只暴露 3 个函数：check_and_incr / record_tokens / today_usage。
"""
import datetime as dt
import logging

import config

log = logging.getLogger(__name__)

_client = None
_failed = False  # 一旦连不上就不再反复重试，避免每轮对话都卡 5 秒


def _redis():
    global _client, _failed
    if not config.REDIS_HOST or _failed:
        return None
    if _client is None:
        try:
            import redis
            _client = redis.Redis(
                host=config.REDIS_HOST,
                port=config.REDIS_PORT,
                password=config.REDIS_PASSWORD,
                db=config.REDIS_DB,
                decode_responses=True,
                socket_connect_timeout=2,
                socket_timeout=2,
            )
            _client.ping()
        except Exception as e:
            log.warning("Redis 不可用，AI 限流降级为不限流: %s", e)
            _failed = True
            _client = None
    return _client


def _today():
    return dt.datetime.now().strftime("%Y%m%d")


def _seconds_to_midnight():
    now = dt.datetime.now()
    tomorrow = (now + dt.timedelta(days=1)).replace(hour=0, minute=0, second=0, microsecond=0)
    return max(60, int((tomorrow - now).total_seconds()))


def _identity(user_id, client_ip):
    """身份键：优先登录用户，否则 IP。IP 为空时用 unknown，避免撞在一起。"""
    if user_id:
        return f"u{user_id}"
    return f"ip{(client_ip or 'unknown').replace(':', '_')}"


def check_and_incr(user_id, client_ip):
    """检查并递增今日对话次数。

    返回 (allowed: bool, used: int, limit: int)。
    Redis 不可用时返回 (True, 0, limit)（降级放行）。
    """
    limit = config.AI_RATE_LIMIT_DAILY
    r = _redis()
    if r is None:
        return True, 0, limit
    key = f"{config.REDIS_PREFIX}limit:{_identity(user_id, client_ip)}:{_today()}"
    try:
        used = r.incr(key)
        if used == 1:
            r.expire(key, _seconds_to_midnight())
        return used <= limit, used, limit
    except Exception as e:
        log.warning("Redis 限流计数失败，放行本轮: %s", e)
        return True, 0, limit


def record_tokens(user_id, client_ip, question, answer, tool_rounds=0):
    """累计今日 token 估算与对话次数明细。失败静默。"""
    r = _redis()
    if r is None:
        return
    day = _today()
    who = _identity(user_id, client_ip)
    est = max(1, (len(question or "") + len(answer or "")) // 2 + tool_rounds * 20)
    try:
        pipe = r.pipeline()
        pipe.hincrby(f"{config.REDIS_PREFIX}usage:{day}", who, 1)
        pipe.hincrby(f"{config.REDIS_PREFIX}tokens:{day}", who, est)
        pipe.sadd(f"{config.REDIS_PREFIX}users:{day}", who)
        pipe.expire(f"{config.REDIS_PREFIX}usage:{day}", 7 * 86400)
        pipe.expire(f"{config.REDIS_PREFIX}tokens:{day}", 7 * 86400)
        pipe.expire(f"{config.REDIS_PREFIX}users:{day}", 7 * 86400)
        pipe.execute()
    except Exception as e:
        log.warning("Redis 用量记录失败: %s", e)


def today_usage(days=1):
    """管理员看板用：返回最近 N 天按用户聚合的 {day, who, chats, est_tokens}。"""
    r = _redis()
    if r is None:
        return []
    out = []
    try:
        for d in range(days):
            day = (dt.datetime.now() - dt.timedelta(days=d)).strftime("%Y%m%d")
            usage = r.hgetall(f"{config.REDIS_PREFIX}usage:{day}") or {}
            tokens = r.hgetall(f"{config.REDIS_PREFIX}tokens:{day}") or {}
            for who, chats in usage.items():
                out.append({
                    "day": day,
                    "who": who,
                    "chats": int(chats),
                    "estTokens": int(tokens.get(who, 0)),
                })
        out.sort(key=lambda x: (x["day"], x["chats"]), reverse=True)
    except Exception as e:
        log.warning("Redis 用量查询失败: %s", e)
    return out


def my_usage(user_id, days: int = 7) -> dict:
    """用户自己的额度视图（docs/trade/in-site-notification-v1.md §1.5）。

    与 `today_usage`（管理员看全站）严格分开：这里只读 `u{user_id}` 这一个身份，
    看不到别人的用量。Redis 不可用时返回上限与 0，不报错。
    """
    limit = config.AI_RATE_LIMIT_DAILY
    out = {"limit": limit, "used": 0, "remaining": limit, "days": []}
    r = _redis()
    if r is None or not user_id:
        return out
    who = f"u{user_id}"
    try:
        out["used"] = int(r.get(f"{config.REDIS_PREFIX}limit:{who}:{_today()}") or 0)
        out["remaining"] = max(0, limit - out["used"])
        for d in range(max(1, min(int(days or 7), 30))):
            day = (dt.datetime.now() - dt.timedelta(days=d)).strftime("%Y%m%d")
            chats = r.hget(f"{config.REDIS_PREFIX}usage:{day}", who) or 0
            toks = r.hget(f"{config.REDIS_PREFIX}tokens:{day}", who) or 0
            out["days"].append({"day": day, "chats": int(chats), "estTokens": int(toks)})
    except Exception as e:
        log.warning("个人用量查询失败: %s", e)
    return out


def reset_for_test():
    """仅供自检：重置连接状态。"""
    global _client, _failed
    _client = None
    _failed = False
