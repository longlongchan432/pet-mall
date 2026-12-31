"""AI 导购服务入口：FastAPI + SSE 流式输出。

接口：
  GET    /health              健康检查
  POST   /api/rag/index       单商品增量索引（后端 RocketMQ 消费者调用，docs/ai/rag-event-index-v1.md）
  GET    /api/usage            AI 用量统计（管理员）
  GET    /api/ai/usage/mine    我自己的 AI 额度与最近 7 天用量（登录用户）
  POST   /api/chat/stream     SSE 流式对话（body: {session_id, message, token?}）
  GET    /api/chat/history    回放某会话历史（过滤内部附注）
  GET    /api/memory/list     当前用户长期记忆
  DELETE /api/memory/clear     清空当前用户长期记忆
  GET    /api/sessions        当前用户会话列表（含从前三个问题提取的标题）
  DELETE /api/sessions/{id}   物理删除某会话（校验归属）
"""
import asyncio
import base64
import hmac
import json
import re
import uuid

from fastapi import FastAPI, Header, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse, StreamingResponse
from pydantic import BaseModel
from sse_starlette.sse import EventSourceResponse

import config
import image_card
import memory
import notify
import ratelimit
import rag
from agent import run_agent
from mall_tools import fetch_order, fetch_product_card, resolve_user_id, resolve_user_role

app = FastAPI(title="宠旅驿站 AI 导购服务")


@app.on_event("startup")
async def _rag_background_refresh():
    """启动 + 每 RAG_FULL_REBUILD_HOURS 小时做一次**兜底**全量重建（不阻塞请求）。

    增量索引已由 RocketMQ 事件驱动（docs/ai/rag-event-index-v1.md），这里只负责补漏掉的事件，
    所以间隔从 6 小时降到 24 小时；蓝绿集合切换逻辑不变。
    """
    async def loop():
        # 启动后先等 3 秒，让 Milvus/后端都就绪
        await asyncio.sleep(3)
        while True:
            ok = False
            try:
                ok = await asyncio.to_thread(rag.refresh_if_stale)
            except Exception as e:
                print(f"[rag-refresh] 后台刷新异常: {e}")
            # 失败（Milvus 还没起来、embedding 抖动）等 10 分钟再试；
            # 成功才睡到下一个周期——否则一次启动期失败就要等 24 小时才重试
            await asyncio.sleep(600 if not ok else config.RAG_FULL_REBUILD_HOURS * 3600)

    asyncio.create_task(loop())

# 前端独立端口（8081）访问，开发期全放行
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["*"],
    allow_headers=["*"],
)

class ChatRequest(BaseModel):
    message: str
    session_id: str = ""
    token: str = ""  # 商城 JWT，用于查询订单；未登录则为空
    image: str = ""  # 可选：data:image/<type>;base64,...（视觉模型用，不落历史）


class RagIndexRequest(BaseModel):
    productId: int


def _is_private_ip(ip: str) -> bool:
    """内网/回环地址判定（未配置 RAG_INDEX_TOKEN 时用它兜底放行）。"""
    if not ip:
        return False
    if ip in ("::1", "localhost"):
        return True
    if ip.startswith("127.") or ip.startswith("10.") or ip.startswith("192.168."):
        return True
    if ip.startswith("172."):
        try:
            return 16 <= int(ip.split(".")[1]) <= 31
        except (IndexError, ValueError):
            return False
    return False


def _index_auth_ok(request: Request) -> bool:
    """增量索引接口鉴权。

    - 配了 RAG_INDEX_TOKEN：必须带对（8082 发布到宿主机，这接口不能裸奔）；
    - 没配：只放行内网来源，保证本地开发不用配密钥也能联调。
    """
    token = config.RAG_INDEX_TOKEN
    if token:
        return hmac.compare_digest(request.headers.get("x-rag-index-token", ""), token)
    return _is_private_ip(_client_ip(request))


async def _reupload_image(data_url: str) -> str:
    """把前端上传失败时退化的 data URL 转存 OSS，返回公网 URL；失败返回空串。

    为什么要这一步：`persist()` 会把 image 原样写进 Redis，而 data URL 动辄几百 KB，
    直接违反「Redis 只存 URL」的约定（docs/ai/ai-vision-v1.md §3.1）。
    走内网的 `/file/upload?scene=chat`，让图片落 `chat/` 前缀（30 天生命周期,§3.2），
    AI 服务不引 OSS SDK、不新增凭据。
    转存失败不影响本轮回答——只是刷新后这条消息没有图，即设计里的 B 兜底。
    """
    try:
        header, b64 = data_url.split(",", 1)
        if "jpeg" in header or "jpg" in header:
            mime, ext = "image/jpeg", "jpg"
        elif "webp" in header:
            mime, ext = "image/webp", "webp"
        else:
            mime, ext = "image/png", "png"
        raw = base64.b64decode(b64)
    except Exception as e:
        print(f"[chat-image] data URL 解析失败，不写历史图: {e}")
        return ""
    if len(raw) > config.VISION_MAX_IMAGE_BYTES:
        print(f"[chat-image] 图片过大（{len(raw)} 字节），不转存")
        return ""
    try:
        import httpx
        async with httpx.AsyncClient(timeout=5, trust_env=False) as client:
            resp = await client.post(
                config.MALL_API_BASE + "/file/upload?scene=chat",
                files={"file": (f"chat.{ext}", raw, mime)},
            )
        body = resp.json()
    except Exception as e:
        print(f"[chat-image] 转存 OSS 失败，历史不留图: {str(e)[:160]}")
        return ""
    url = ((body or {}).get("data") or {}).get("url") or ""
    if not url.startswith("http"):
        print(f"[chat-image] 转存返回异常，历史不留图: {str(body)[:160]}")
        return ""
    print(f"[chat-image] 兜底转存成功 key={url.split('/')[-1]}")
    return url


@app.post("/api/rag/index")
async def rag_index(req: RagIndexRequest, request: Request):
    """单商品增量索引：后端 RocketMQ 消费者命中事件后调用（docs/ai/rag-event-index-v1.md §5.1）。

    只收单个 productId，不提供全量入口，避免被刷爆免费 embedding 额度。
    """
    if not _index_auth_ok(request):
        return JSONResponse(status_code=401, content={"code": 401, "message": "无权限访问"})
    result = await asyncio.to_thread(rag.index_product, req.productId)
    if result.get("error"):
        # 5xx 让后端的消费者重试；成功/跳过一律 200，避免无意义重试把消息打进 DLQ
        return JSONResponse(status_code=503, content={"code": 503, "message": result["error"]})
    return {"code": 200, "data": result}


@app.get("/health")
async def health():
    return {"status": "ok", "model": config.LLM_MODEL, "rag": rag.index_stats(),
            "image_cards": image_card.stats()}


@app.get("/api/ai/usage/mine")
async def my_ai_usage(days: int = 7, authorization: str = Header(default=None)):
    """我自己的 AI 额度视图（docs/trade/in-site-notification-v1.md §1.5）。

    仅登录用户可查：token 解析不出 userId 一律 401。
    只读自己的 `u{userId}` 计数，看不到别人的用量。
    """
    token = (authorization or "").removeprefix("Bearer ").strip()
    if not token:
        return {"code": 401, "message": "请先登录"}
    try:
        user_id = await resolve_user_id(token)
    except Exception:
        user_id = None
    if not user_id:
        return {"code": 401, "message": "登录已过期，请重新登录"}
    return {"code": 200, "data": ratelimit.my_usage(user_id, days)}


@app.get("/api/usage")
async def usage_stats(days: int = 1, authorization: str = Header(default=None)):
    """管理员看板：最近 N 天 AI 用量（按身份聚合）。"""
    token = (authorization or "").removeprefix("Bearer ").strip()
    if not token or await resolve_user_role(token) != 2:
        return {"code": 403, "message": "无权限访问"}
    days = max(1, min(days, 7))
    return {
        "code": 200,
        "data": {
            "dailyLimit": config.AI_RATE_LIMIT_DAILY,
            "rows": ratelimit.today_usage(days),
        },
    }


def _client_ip(request: Request):
    """前端经 /ai 代理访问，真实 IP 在 X-Forwarded-For。"""
    xff = request.headers.get("x-forwarded-for", "")
    if xff:
        return xff.split(",")[0].strip()
    return request.client.host if request.client else ""


@app.post("/api/chat/stream")
async def chat_stream(req: ChatRequest, request: Request):
    if not config.DEEPSEEK_API_KEY:
        return EventSourceResponse(
            _error_stream("AI 服务未配置 DEEPSEEK_API_KEY，请在 ai-service/.env 中填写后重启。")
        )

    session_id = req.session_id or str(uuid.uuid4())
    history = memory.get_history(session_id)

    # 用户身份：每个 token 都解析一次，以 token 为准（避免 session_id 跨账号复用泄漏记忆）
    user_id = None
    if req.token:
        try:
            user_id = await resolve_user_id(req.token)
        except Exception:
            user_id = None
    facts = memory.get_facts(user_id) if user_id else []

    # 每日对话限流：按登录用户或 IP 计数；Redis 故障会在 ratelimit 内部降级放行
    client_ip = _client_ip(request)
    allowed, used, limit = ratelimit.check_and_incr(user_id, client_ip)
    # 额度提醒（docs/trade/in-site-notification-v1.md §1.5）：到 80% / 用尽各发一次站内信。
    # 放在限流之后、回答之前，超时 3s；失败只记日志，绝不影响本次对话。
    await notify.notify_quota(user_id, used, limit)
    if not allowed:
        msg = (
            f"今天的 AI 对话次数已用完（{used}/{limit}）。"
            "这是为了避免公开环境被刷爆、保护模型额度；明天 0 点自动恢复，"
            "您也可以登录后再试（登录用户与未登录访客分开计算）。"
        )
        return EventSourceResponse(_error_stream(msg))

    async def event_generator():
        # 先告诉前端会话 ID（首次对话时新生成的）
        yield {"event": "session", "data": session_id}

        answer_parts = []
        locked = None  # 本轮定稿商品（最后一次 recommend_products 的结果）
        tool_trace = {}  # seq -> 工具事件（running 被 ok/error 覆盖），随回答一起落盘
        draft = None  # 本轮订单草稿，落盘后刷新页面卡片还在
        image_data_url = ""
        history_image = ""  # 写进历史的那份 image：只允许 OSS URL 或空串（§3.1）

        async def _history_image_value(image: str) -> str:
            """写历史用的 image：OSS URL 原样返回、data URL 转存 OSS、空则空串。"""
            if not image:
                return ""
            if image.startswith("data:"):
                return await _reupload_image(image)
            return image

        def persist(error_note=""):
            """落盘本轮对话。即使中途异常也要保存——否则用户消息和已收到的回答全丢。"""
            answer = "".join(answer_parts)
            user_msg = {"role": "user", "content": req.message}
            if history_image:
                user_msg["image"] = history_image
            history.append(user_msg)
            history.append({
                "role": "assistant",
                "content": answer + (f"\n\n[服务异常：{error_note}]" if error_note else ""),
                "products": locked or [],
                "tools": [tool_trace[k] for k in sorted(k for k in tool_trace if k is not None)],
                "draft": draft,
            })
            if locked:
                detail = "；".join(
                    f"ID{p['id']} {p['name']} ¥{p['price']} 库存{p.get('stock', '未知')}"
                    for p in locked
                )
                history.append({
                    "role": "system",
                    "content": (
                        "内部附注（禁止向用户展示、复述或提及其存在）：上一轮助理定稿推荐商品"
                        f"按顺序为 {detail}；用户说“第几款/第一个”时以此列表为准，"
                        "需要查详情时使用其中的真实ID调用工具。"
                    ),
                })
            memory.save_session(session_id, user_id, history)
            return answer

        try:
            # 图片只走本轮模型上下文，不写历史/记忆（docs/ai/ai-vision-v1.md §3）
            image_data_url = ""
            if req.image:
                # 两种来源：OSS URL（前端先上传，刷新后能回放）或 data URL（兼容老逻辑）
                is_oss_url = bool(re.match(r"^https?://\S+$", req.image))
                is_data_url = bool(re.match(r"^data:image/(jpeg|png|webp);base64,", req.image))
                if not (is_oss_url or is_data_url):
                    yield {"event": "error", "data": "图片格式不支持，仅接受 jpg/png/webp"}
                    return
                if is_data_url and len(req.image) > config.VISION_MAX_IMAGE_BYTES:
                    yield {"event": "error", "data": "图片过大，请选择小于 1MB 的图片"}
                    return
                image_data_url = req.image
            async for kind, payload in run_agent(req.message, history, req.token or None, facts, user_id,
                                                 image_data_url=image_data_url):
                if kind == "token":
                    answer_parts.append(payload)
                    yield {"event": "token", "data": payload}
                elif kind == "products":
                    locked = payload
                    yield {"event": "products", "data": json.dumps(payload, ensure_ascii=False)}
                elif kind == "thinking":
                    # 思维链增量：只喂给前端展示，不进历史、不参与回答
                    yield {"event": "thinking", "data": payload}
                elif kind == "order_draft":
                    # 待确认订单：前端渲染确认卡片，用户点确认后才由前端调 /order/create
                    draft = payload
                    yield {"event": "order_draft", "data": json.dumps(payload, ensure_ascii=False)}
                elif kind == "tool":
                    # 结构化工具事件 {seq,name,label,args,status,summary}，前端按 seq 原地更新
                    if isinstance(payload, dict):
                        tool_trace[payload.get("seq")] = payload
                    yield {
                        "event": "tool",
                        "data": json.dumps(payload, ensure_ascii=False)
                        if isinstance(payload, dict)
                        else json.dumps({"label": str(payload), "status": "running"}, ensure_ascii=False),
                    }
                elif kind == "memory":
                    yield {"event": "memory", "data": payload}
        except asyncio.CancelledError:
            raise
        except Exception as e:
            history_image = await _history_image_value(image_data_url)
            persist(str(e)[:120])   # 异常也保存：用户消息 + 已收到的回答不丢
            yield {"event": "error", "data": f"AI 服务出错：{e}"}
            return

        # 回答已经吐完，再来处理历史图：不占首字延迟预算（§3.1）
        history_image = await _history_image_value(image_data_url)
        answer = persist()
        # 用量统计：token 为估算值（DeepSeek 不回传 usage），只作趋势参考
        ratelimit.record_tokens(user_id, client_ip, req.message, answer, len(tool_trace))
        yield {"event": "done", "data": ""}

    return EventSourceResponse(event_generator())


@app.get("/api/chat/history")
async def chat_history(session_id: str = ""):
    """回放某会话的可见对话（剔除内部附注 system 消息）。

    顺带把商品卡片和工具轨迹一起返回 —— 只回正文的话，刷新页面卡片就没了。
    早期会话没存这两项，这里按内部附注里的商品 ID 回商城补一次，补完写回记忆，只补一次。
    """
    raw = memory.get_history(session_id)
    if await _enrich_legacy_messages(raw):
        memory.save_session(session_id, memory.get_session_user(session_id), raw)
    return {"code": 200, "data": [
        {
            "role": m.get("role"),
            "content": m.get("content"),
            "image": m.get("image"),
            "products": m.get("products") or [],
            "tools": m.get("tools") or [],
            "draft": m.get("draft"),
            "order": m.get("order"),
        }
        for m in raw if m.get("role") != "system"
    ]}


# 内部附注里的定稿商品：「…按顺序为 ID33 狗狗玩具耐咬磨牙球 ¥17.8 库存99；ID107 …」
_NOTE_ITEM_RE = re.compile(r"ID(\d+)\s+(\S+)\s+¥([\d.]+)")


async def _enrich_legacy_messages(msgs: list) -> bool:
    """给没有 products 字段的老 assistant 消息补卡片数据；有改动返回 True。"""
    changed = False
    for i, m in enumerate(msgs):
        if m.get("role") != "assistant" or m.get("products"):
            continue
        nxt = msgs[i + 1] if i + 1 < len(msgs) else {}
        note = nxt.get("content") or ""
        if nxt.get("role") != "system" or "定稿推荐商品" not in note:
            continue
        cards = []
        for pid, _name, _price in _NOTE_ITEM_RE.findall(note):
            card = await fetch_product_card(pid)
            if card:
                cards.append(card)
        if cards:
            m["products"] = cards[:6]
            changed = True
    return changed


class OrderRecordRequest(BaseModel):
    session_id: str
    order_id: int
    token: str = ""


class DraftDiscardRequest(BaseModel):
    session_id: str
    token: str = ""


async def _check_session_owner(session_id: str, token: str):
    """校验 token 对应用户是否拥有该会话，返回 (user_id, 错误响应)。"""
    if not token:
        return None, {"code": 401, "message": "未登录或 token 无效"}
    try:
        user_id = await resolve_user_id(token)
    except Exception:
        user_id = None
    if not user_id:
        return None, {"code": 401, "message": "未登录或 token 无效"}
    if memory.get_session_user(session_id) != str(user_id):
        return None, {"code": 403, "message": "无权修改该会话"}
    return user_id, None


@app.post("/api/chat/record-order")
async def record_order(req: OrderRecordRequest):
    """前端下单成功后回写订单，挂到产生草稿的那条消息上。

    订单信息不信前端传值，一律用 token 从 /order/{id} 重新取（后端会校验归属），
    这样刷新后卡片显示的是「已下单」以及真实订单号。
    """
    user_id, err = await _check_session_owner(req.session_id, req.token)
    if err:
        return err
    order = await fetch_order(req.token, req.order_id)
    if not order:
        return {"code": 404, "message": "订单不存在或不属于当前用户"}
    msgs = memory.get_history(req.session_id)
    target = next((m for m in reversed(msgs)
                   if m.get("role") == "assistant" and m.get("draft") and not m.get("order")), None)
    if target is None:
        target = next((m for m in reversed(msgs) if m.get("role") == "assistant"), None)
    if target is None:
        return {"code": 404, "message": "会话里没有可挂载的消息"}
    target["order"] = order
    memory.save_session(req.session_id, user_id, msgs)
    return {"code": 200, "message": "已记录", "data": order}


@app.post("/api/chat/discard-draft")
async def discard_draft(req: DraftDiscardRequest):
    """用户点了卡片上的「取消」：把草稿从历史里摘掉，刷新后不再出现。"""
    user_id, err = await _check_session_owner(req.session_id, req.token)
    if err:
        return err
    msgs = memory.get_history(req.session_id)
    target = next((m for m in reversed(msgs)
                   if m.get("role") == "assistant" and m.get("draft") and not m.get("order")), None)
    if target is None:
        return {"code": 200, "message": "没有待取消的草稿"}
    target["draft"] = None
    memory.save_session(req.session_id, user_id, msgs)
    return {"code": 200, "message": "已取消草稿"}


@app.get("/api/sessions")
async def sessions_list(authorization: str = Header(default=None)):
    """当前用户的历史会话列表（标题从会话前三个用户问题提取）。"""
    user_id = await _resolve_user_from_header(authorization)
    return {"code": 200, "data": memory.list_sessions(user_id)}


@app.delete("/api/sessions/{session_id}")
async def session_delete(session_id: str, authorization: str = Header(default=None)):
    """物理删除某会话；仅允许删自己的（归属校验）。"""
    user_id = await _resolve_user_from_header(authorization)
    result = memory.delete_session(session_id, user_id)
    if not result["ok"]:
        code = 404 if result["reason"] == "not_found" else 403
        return {"code": code, "message": "无权限或会话不存在"}
    return {"code": 200, "message": "已删除会话", "data": result}


async def _resolve_user_from_header(authorization: str = Header(default=None)):
    """从 Authorization header 解析商城 token 到 user_id；失败返回 None。"""
    token = (authorization or "").removeprefix("Bearer ").strip()
    if not token:
        return None
    try:
        return await resolve_user_id(token)
    except Exception:
        return None


@app.get("/api/memory/list")
async def memory_list(authorization: str = Header(default=None)):
    user_id = await _resolve_user_from_header(authorization)
    if not user_id:
        return {"code": 401, "message": "未登录或 token 无效"}
    facts = memory.get_facts(user_id)
    return {"code": 200, "data": [{"text": f.get("text"), "created_at": f.get("created_at")} for f in facts]}


@app.delete("/api/memory/clear")
async def memory_clear(authorization: str = Header(default=None)):
    user_id = await _resolve_user_from_header(authorization)
    if not user_id:
        return {"code": 401, "message": "未登录或 token 无效"}
    result = memory.clear_user(user_id)
    return {"code": 200, "message": f"已清空 {result['removed']} 条记忆", "data": result}


async def _error_stream(msg: str):
    yield {"event": "error", "data": msg}
