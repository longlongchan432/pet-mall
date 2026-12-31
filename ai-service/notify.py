"""AI 对话额度的站内信提醒（docs/trade/in-site-notification-v1.md §1.5）。

为什么这条通知放在 AI 侧：额度的计数本来就在 `ratelimit`（Redis）里，
再绕回业务侧反而多一跳；但 AI 服务的分层红线是**不直连 MySQL**，
所以这里只负责判断阈值，落库由后端 `/notification/internal` 完成。

两条铁律：
1. **不走 MQ**：限流发生在对话请求里，MQ 抖动会连提醒一起丢；直调更可靠。
2. **幂等键带日期**：`AI_QUOTA_WARNING:{uid}:{yyyyMMdd}`，天然每天最多各一条；跨天自动重置。
"""
import datetime as dt
import logging
import math

import config

log = logging.getLogger(__name__)

WARNING = "AI_QUOTA_WARNING"
EXHAUSTED = "AI_QUOTA_EXHAUSTED"


def quota_event(used: int, limit: int) -> str | None:
    """纯函数：根据用量判断该发哪条提醒（不碰 Redis、不碰网络，便于单测）。

    返回 None / WARNING / EXHAUSTED。用尽优先于预警 —— 到 100% 时只发"用尽"，
    否则用户一次收到两条，观感很差。
    """
    if limit <= 0:
        return None
    if used >= limit:
        return EXHAUSTED
    warn_at = max(1, math.ceil(limit * config.AI_QUOTA_WARN_RATIO))
    if used >= warn_at:
        return WARNING
    return None


def _copy(event_type: str, used: int, limit: int) -> tuple:
    remaining = max(0, limit - used)
    if event_type == EXHAUSTED:
        return ("今天的 AI 额度已用完",
                f"今日的 AI 对话额度（{limit} 次）已用完，明天 0 点自动恢复。"
                "额度仅用于避免公开环境被刷，登录用户与访客分开计算。")
    return ("AI 额度即将用完",
            f"今日 AI 对话已用 {used}/{limit} 次，还剩 {remaining} 次。"
            "用完今天就不能再问了，明天 0 点自动重置。")


async def notify_quota(user_id, used: int, limit: int) -> dict | None:
    """到阈值就写一条站内信（幂等）。

    返回 {type, sent} 或 None；任何失败都只记日志——**提醒失败绝不能影响对话本身**。
    """
    if not user_id:
        # 未登录访客只有 IP，没有站内信载体（见文档 §1.5 的已知边界）
        return None
    event_type = quota_event(int(used), int(limit))
    if not event_type:
        return None
    day = dt.datetime.now().strftime("%Y%m%d")
    title, content = _copy(event_type, int(used), int(limit))
    payload = {
        "userId": int(user_id),
        "type": event_type,
        "eventId": f"{event_type}:{user_id}:{day}",
        "title": title,
        "content": content,
        "bizType": "ai",
        "bizId": None,
    }
    try:
        import httpx
        headers = {"Content-Type": "application/json"}
        if config.NOTIFY_INTERNAL_TOKEN:
            headers["X-Notify-Token"] = config.NOTIFY_INTERNAL_TOKEN
        async with httpx.AsyncClient(timeout=3, trust_env=False) as client:
            resp = await client.post(config.MALL_API_BASE + "/notification/internal",
                                     json=payload, headers=headers)
        body = resp.json() if resp.status_code == 200 else {}
        sent = body.get("code") == 200
        if not sent:
            log.warning("AI 额度提醒写入未成功 used=%s/%s resp=%s", used, limit, str(body)[:160])
        return {"type": event_type, "sent": sent}
    except Exception as e:
        log.warning("AI 额度提醒写入失败（不影响对话）: %s", str(e)[:160])
        return {"type": event_type, "sent": False}
