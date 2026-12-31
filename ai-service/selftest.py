"""离线自检：不调真实 LLM、不依赖 Key，用假响应验证 Agent 工具循环逻辑。

运行：python selftest.py
"""
import asyncio
import json
import tempfile
from pathlib import Path

import agent
import config
import mall_tools
import memory
import rag


class FakeMessage:
    def __init__(self, content=None, tool_calls=None):
        self.content = content
        self.tool_calls = tool_calls

    def model_dump(self, exclude_none=False):
        out = {"role": "assistant", "content": self.content}
        if self.tool_calls:
            out["tool_calls"] = [
                {"id": c.id, "type": "function",
                 "function": {"name": c.function.name, "arguments": c.function.arguments}}
                for c in self.tool_calls
            ]
        return out


class FakeCall:
    def __init__(self, cid, name, arguments):
        self.id = cid
        self.function = type("F", (), {"name": name, "arguments": arguments})()


class FakeDelta:
    def __init__(self, content=None, tool_calls=None, reasoning_content=None):
        self.content = content
        self.tool_calls = tool_calls
        self.reasoning_content = reasoning_content


class FakeToolDelta:
    """流式 tool_calls 分片：index 标记第几个调用，id/name 只在首片给。"""

    def __init__(self, index, cid=None, name=None, arguments=None):
        self.index = index
        self.id = cid
        self.function = type("F", (), {"name": name, "arguments": arguments})()


class FakeChunk:
    def __init__(self, delta):
        self.choices = [type("C", (), {"delta": delta})()]


class FakeResponse:
    """非流式兜底：create(stream=False) 才会走到。"""

    def __init__(self, msg):
        self.choices = [type("C", (), {"message": msg})()]


def _chunks_from(msg):
    """把一条完整消息拆成 stream chunk：正文逐字，tool_calls 的 arguments 分两段。"""
    chunks = []
    for ch in msg.content or "":
        chunks.append(FakeChunk(FakeDelta(content=ch)))
    for i, call in enumerate(msg.tool_calls or []):
        args = call.function.arguments or "{}"
        chunks.append(FakeChunk(FakeDelta(tool_calls=[FakeToolDelta(i, call.id, call.function.name, "")])))
        mid = len(args) // 2  # 参数分两片，验证增量拼接
        for seg in (args[:mid], args[mid:]):
            if seg:
                chunks.append(FakeChunk(FakeDelta(tool_calls=[FakeToolDelta(i, None, None, seg)])))
    return chunks


class FakeStream:
    def __init__(self, msg):
        self._chunks = _chunks_from(msg)

    def __aiter__(self):
        return _aiter(self._chunks)


async def _aiter(items):
    for it in items:
        yield it


class FakeCompletions:
    def __init__(self, scripted, final_text):
        self._scripted = scripted
        self._final_text = final_text
        self._n = 0

    def _next(self):
        msg = self._scripted[min(self._n, len(self._scripted) - 1)]
        self._n += 1
        return msg

    async def create(self, **kw):
        if kw.get("stream"):
            return FakeStream(self._next())
        return FakeResponse(self._next())


class FakeClient:
    def __init__(self, scripted, final_text):
        self.chat = type("Chat", (), {"completions": FakeCompletions(scripted, final_text)})()


def test_tool_calling_loop():
    """第一轮模型要求搜商品 → 工具执行 → 第二轮模型给出最终答案。"""
    tool_call_msg = FakeMessage(
        tool_calls=[FakeCall("call_1", "search_products", json.dumps({"keyword": "狗粮"}))]
    )
    final_text = "为您找到3款狗粮，销量都不错，推荐第一款。"

    # 打桩：LLM 客户端
    original_client = agent.AsyncOpenAI
    agent.AsyncOpenAI = lambda **kw: FakeClient([tool_call_msg, FakeMessage(content=final_text)], final_text)

    # 打桩：商城工具
    called = {}

    async def fake_search(keyword):
        called["keyword"] = keyword
        return {"count": 3, "products": [{"id": 1, "name": "幼犬狗粮", "price": 89}]}

    # ponytail: agent 用的是 from import 绑定，必须打桩 agent 模块内的引用
    original_map = agent.build_tool_map
    agent.build_tool_map = lambda token: {
        **original_map(token), "search_products": fake_search
    }

    events = []

    async def run():
        async for kind, payload in agent.run_agent("想买狗粮", [], token=None):
            events.append((kind, payload))

    asyncio.run(run())

    agent.AsyncOpenAI = original_client
    agent.build_tool_map = original_map

    assert called.get("keyword") == "狗粮", "工具未被正确调用"
    tool_events = [p for k, p in events if k == "tool"]
    assert any(e.get("name") == "search_products" and e.get("status") == "running" for e in tool_events), \
        f"未上报工具 running 事件: {tool_events}"
    assert any(e.get("name") == "search_products" and e.get("status") == "ok" for e in tool_events), \
        f"未上报工具成功状态: {tool_events}"
    token_events = [p for k, p in events if k == "token"]
    text = "".join(token_events)
    assert text == final_text, f"最终回答不一致: {text!r}"
    assert len(token_events) > 1, f"回答未按增量流式下发: {token_events}"
    print("PASS: 工具调用循环（ReAct）正常，工具事件带状态，回答按增量真流式下发")


def test_fact_store_dual_write_and_rehydrate():
    """L2 双写/回灌/墓碑：用内存 mock 替代真实 Milvus，绝不碰真实 collection。"""
    import fact_store
    temp_prefix = config.MEMORY_KEY_PREFIX + "factstore:"
    old_prefix = config.MEMORY_KEY_PREFIX
    old_disabled = fact_store._disabled
    store = {}   # uid -> [(text, created_at)]

    def fake_insert(uid, text, created_at=None):
        store.setdefault(str(uid), []).append((text, int(created_at or 0)))
        return True

    def fake_delete(uid, texts):
        cur = store.get(str(uid), [])
        store[str(uid)] = [x for x in cur if (texts and x[0] not in texts)] if texts else []
        return True

    def fake_load(uid):
        return [{"text": t, "created_at": c} for t, c in store.get(str(uid), [])]

    fact_store._disabled = True
    fact_store.insert, fact_store.delete_by_texts, fact_store.load_all = fake_insert, fake_delete, fake_load
    config.MEMORY_KEY_PREFIX = temp_prefix
    memory._reset_for_test(clear_keys=False)
    try:
        r = memory.add_fact("501", "测试：对鸡肉过敏")
        assert r["saved"], f"add_fact 失败: {r}"
        assert "501" in store and len(store["501"]) == 1, "Milvus 双写未生效"
        print("PASS: 长期记忆双写 Redis + Milvus(mock)")

        # 删 Redis 缓存 → get_facts 从 Milvus 回灌
        r = memory._redis()
        r.delete(memory._k("facts:501"))
        facts = memory.get_facts("501")
        assert any("鸡肉过敏" in f["text"] for f in facts), f"回灌失败: {facts}"
        assert r.exists(memory._k("facts:501")), "回灌后 Redis 缓存未重建"
        print("PASS: Redis 缓存丢失后从 Milvus 回灌并重建")

        # 删除 → Redis 和 Milvus 都删
        memory.forget_facts("501", keyword="鸡肉过敏")
        assert store.get("501") == [], f"Milvus 删除失败: {store}"
        assert memory.get_facts("501") == [], "Redis 删除失败"
        print("PASS: 删除同步 Redis + Milvus")
    finally:
        config.MEMORY_KEY_PREFIX = old_prefix
        fact_store._disabled = old_disabled
        import importlib
        importlib.reload(fact_store)   # 恢复真实函数
        memory._reset_for_test(clear_keys=False)


def test_visual_inspect_tool():
    """商品图按需查看：验证工具声明的意图限定 + prompt 边界。"""
    names = {t["function"]["name"] for t in mall_tools.TOOL_SCHEMAS}
    assert "inspect_product_image" in names, "缺少商品图查看工具"
    schema = next(t["function"] for t in mall_tools.TOOL_SCHEMAS
                  if t["function"]["name"] == "inspect_product_image")
    assert "product_ids" in schema["parameters"]["required"], "应要求商品ID"
    assert "询问商品图片本身" in schema["description"], "工具描述缺少意图限定"
    assert "不要调用" in schema["description"], "工具描述缺少负向意图说明"
    src = open("agent.py", encoding="utf-8").read()
    assert "用户询问**商品图片本身的内容**" in src, "prompt 缺少看图意图规则"
    assert "_inspect_product_images" in src, "agent 未接入看图工具"
    assert "不对「正经/不正经」做主观价值判断" in src, "缺少客观描述约束"
    print("PASS: 商品图查看工具声明+意图限定+客观描述边界完整")


def test_visual_compare_tool():
    """以图找同款：验证 compare_product_images 工具声明 + ID 校验（用 mock 子调用）。"""
    names = {t["function"]["name"] for t in mall_tools.TOOL_SCHEMAS}
    assert "compare_product_images" in names, "缺少视觉对比工具声明"
    schema = next(t["function"] for t in mall_tools.TOOL_SCHEMAS
                  if t["function"]["name"] == "compare_product_images")
    assert "product_ids" in schema["parameters"]["required"], "视觉对比应要求候选ID"
    print("PASS: 视觉对比工具 schema 完整")

    # 验证 ID 白名单校验逻辑（从源码级 mock 消息里提取）
    import re
    src = open("agent.py", encoding="utf-8").read()
    assert "pool_ids = {c[\"id\"] for c in candidates}" in src, "缺少候选ID白名单校验"
    assert "compare_product_images" in src, "agent 未接入视觉对比分支"
    assert "用户发了图片并且想找货" in src, "prompt 缺少视觉找货流程"
    print("PASS: 视觉对比只重排候选（ID白名单）+ prompt流程已接入")


def test_visual_search_tool():
    """v2：视觉特征卡召回工具（docs/ai/visual-product-match-v2.md）。

    验三件事：工具声明存在且枚举闭集、agent 接了本地分支、
    card_to_text 对用户侧/商品侧输出同一种格式（这是两侧可比的前提）。
    """
    import image_card

    names = {t["function"]["name"] for t in mall_tools.TOOL_SCHEMAS}
    assert "visual_search" in names, "缺少 visual_search 工具声明"
    schema = next(t["function"] for t in mall_tools.TOOL_SCHEMAS
                  if t["function"]["name"] == "visual_search")
    props = schema["parameters"]["properties"]
    assert "is_product_shot" in props, "缺少 is_product_shot（无关图短路依赖它）"
    assert props["category"]["enum"] == image_card.CARD_ENUMS["category"], "工具枚举与 image_card 不同源"

    src = open("agent.py", encoding="utf-8").read()
    assert "_visual_search" in src and 'name == "visual_search"' in src, "agent 未接入 visual_search 分支"
    assert "是不是商品照" not in src.split("SYSTEM_PROMPT")[1][:200], "规则 13 不应再拦发图场景"
    # 回归门禁（173 案例）：检索不能被 is_product_shot 提前拦掉，只允许在高分时照常命中
    vis = src.split("async def _visual_search")[1].split("def collect(")[0]
    assert "search_images_by_card" in vis, "缺视觉召回调用"
    assert "config.VISUAL_CONFIDENT_SCORE" in vis, "缺相似度确信线：无关图判断只能靠分数兜底"
    assert vis.index("search_images_by_card") < vis.index("is_product_shot"), \
        "必须先检索再用 is_product_shot 弱化候选，否则又回到 v1 的入口拒答"

    # 两侧必须拼出同一种文本（同一个函数、同一套枚举）
    card = {"category": "图文素材", "colors": ["白", "粉"], "material": "布料",
            "subject": "动漫角色", "style": "动漫插画", "scene": "纯色背景", "text_on_image": "无"}
    assert image_card.card_to_text(card) == image_card.card_to_text(dict(card)), "拼接不稳定"
    assert "【图片特征】品类:图文素材" in image_card.card_to_text(card)
    assert image_card.normalize_card({"category": "瞎写", "colors": ["紫色"]})["category"] == "其他"
    print("PASS: visual_search 声明/分支/特征卡文本一致")


def test_tool_schemas_valid():
    # recommend_products / save_memory / forget_memory 由 agent 编排层本地执行（不走 HTTP）
    LOCAL_TOOLS = {"recommend_products", "save_memory", "forget_memory", "create_order_draft", "rag_search", "compare_product_images", "inspect_product_image", "visual_search"}
    names = {t["function"]["name"] for t in mall_tools.TOOL_SCHEMAS}
    impls = set(mall_tools.build_tool_map("fake-token").keys())
    # 声明 = 实现集合 ∪ 本地工具
    assert names == impls | LOCAL_TOOLS, f"声明与实现不一致: 声明{names} 实现{impls} 本地{LOCAL_TOOLS}"
    # 实现 ⊆ 声明
    assert impls <= names, f"实现不在声明中: {impls - names}"
    print(f"PASS: {len(impls)} 个 HTTP 工具一一对应 + {len(LOCAL_TOOLS)} 个编排层本地工具")


def test_compact_product():
    p = {"id": 1, "name": "x", "price": 10, "sales": 5, "stock": 2,
         "categoryName": "狗粮", "description": "很长" * 200, "image": "a.jpg"}
    small = mall_tools._compact_product(p)
    assert "description" not in small, "列表场景不应带描述"
    detail = mall_tools._compact_product(p, with_desc=True)
    assert len(detail["description"]) <= 300, "描述应被截断"
    print("PASS: 商品字段裁剪正常（控制 token）")


def test_coupon_desc():
    """券面额由工具算好再给模型，避免它自己算错满减/折扣。"""
    assert mall_tools._coupon_desc({"type": 1, "threshold": 199, "value": 20}) == "满199减20"
    assert mall_tools._coupon_desc({"type": 2, "threshold": 0, "value": 0.9}) == "9折"
    assert mall_tools._coupon_desc({"type": 2, "threshold": 100, "value": 0.85}) == "满100享8.5折"
    print("PASS: 优惠券面额文案计算正确")


def test_cart_pet_tools_schemas():
    """验证购物车和宠物档案工具 schema 存在且参数正确。"""
    names = {t["function"]["name"] for t in mall_tools.TOOL_SCHEMAS}
    assert "add_to_cart" in names, "缺少 add_to_cart 工具"
    assert "get_cart" in names, "缺少 get_cart 工具"
    assert "delete_cart_item" in names, "缺少 delete_cart_item 工具"
    assert "get_my_pet_profile" in names, "缺少 get_my_pet_profile 工具"
    assert "set_pet_profile" in names, "缺少 set_pet_profile 工具"
    assert "delete_pet_profile" in names, "缺少 delete_pet_profile 工具"

    # 验证参数
    schemas = {t["function"]["name"]: t["function"]["parameters"] for t in mall_tools.TOOL_SCHEMAS}
    assert "product_id" in schemas["add_to_cart"]["required"], "add_to_cart 应要求 product_id"
    assert "pet_type" in schemas["set_pet_profile"]["required"], "set_pet_profile 应要求 pet_type"
    assert "pet_id" in schemas["delete_pet_profile"]["required"], "delete_pet_profile 应要求 pet_id"
    print("PASS: 购物车和宠物档案工具 schema 完整且参数正确")


_temp_counter = [0]
import time as _time
_run_id = str(int(_time.time()))   # 每次进程启动唯一，避免跨次运行残留


def _use_temp_memory():
    """记忆测试用唯一隔离前缀，避免测试间串数据、更避免污染真实数据。"""
    original = config.MEMORY_KEY_PREFIX
    _temp_counter[0] += 1
    temp_prefix = original + f"test{_run_id}_{_temp_counter[0]}:"
    config.MEMORY_KEY_PREFIX = temp_prefix
    memory._reset_for_test(clear_keys=False)  # 唯一前缀天然干净，无需删任何 key
    return (original, temp_prefix)


def _restore_memory():
    # 必须 clear_keys=False：此时前缀已切回真实的 petmall:ai:mem:，
    # 用默认 clear_keys=True 会删光所有用户的真实会话和长期记忆（严重 bug）
    config.MEMORY_KEY_PREFIX = config.REDIS_PREFIX + "mem:"
    memory._reset_for_test(clear_keys=False)


def test_memory_roundtrip():
    """写会话 → 重置进程缓存（模拟重启）→ 读回一致。"""
    tmp = _use_temp_memory()
    try:
        memory.save_session("s1", 77, [{"role": "user", "content": "想买猫粮"}])
        assert memory.get_history("s1") == [{"role": "user", "content": "想买猫粮"}], "会话写读不一致"
        assert memory.get_session_user("s1") == "77", "会话归属用户未记录"
        memory._reset_for_test(clear_keys=False)  # 模拟进程重启：只断连接，不清 Redis 数据
        assert memory.get_history("s1") == [{"role": "user", "content": "想买猫粮"}], "重启后会话丢失"
        print("PASS: 会话记忆落盘，模拟重启后仍可读回")
    finally:
        _restore_memory()


def test_memory_dedupe_and_cap():
    """重复事实只存一条；超上限丢最旧。"""
    tmp = _use_temp_memory()
    try:
        r1 = memory.add_fact("7", "喜欢国产猫粮")
        r2 = memory.add_fact("7", "喜欢国产猫粮")          # 完全重复
        r3 = memory.add_fact("7", " 喜欢国产猫粮 ")        # 空白规范化后重复
        r4 = memory.add_fact("7", "我喜欢国产猫粮和猫砂")   # 互为子串 → 重复
        assert r1["saved"] is True
        assert r2["saved"] is False and r3["saved"] is False and r4["saved"] is False, "去重失效"
        assert len(memory.get_facts("7")) == 1, f"重复事实未去重: {memory.get_facts('7')}"
        for i in range(config.MAX_FACTS + 5):
            memory.add_fact("7", f"事实{i}")
        facts = memory.get_facts("7")
        assert len(facts) == config.MAX_FACTS, f"上限失效: {len(facts)}"
        assert facts[0]["text"] == "事实5", f"未丢最旧: {facts[0]}"
        assert facts[-1]["text"] == f"事实{config.MAX_FACTS + 4}", "最新事实不在末尾"
        print("PASS: 记忆去重与上限裁剪正常")
    finally:
        _restore_memory()


def test_memory_forget():
    """关键词删除 + 全清。"""
    tmp = _use_temp_memory()
    try:
        memory.clear_user("7")   # 先清干净，避免历史残留影响断言
        memory.add_fact("7", "养了一只3岁英短")
        memory.add_fact("7", "偏好国产粮")
        memory.add_fact("7", "住在上海")
        r = memory.forget_facts("7", keyword="英短")
        assert r["removed"] == 1, f"关键词删除条数不对: {r}"
        texts = {f["text"] for f in memory.get_facts("7")}
        assert "养了一只3岁英短" not in texts, "关键词删除未命中"
        r2 = memory.forget_facts("7", clear_all=True)
        assert r2["removed"] == 2, f"全清条数不对: {r2}"
        assert memory.get_facts("7") == [], "全清后仍有残留"
        print("PASS: 记忆关键词删除与全清正常")
    finally:
        _restore_memory()


def test_memory_injection_and_local_tools():
    """run_agent 传入 facts 时注入 messages；打桩 LLM 调 save_memory 后落盘。"""
    tmp = _use_temp_memory()
    try:
        captured = {}

        class RecordingCompletions(FakeCompletions):
            async def create(self, **kw):
                captured["messages"] = kw["messages"]
                return await super().create(**kw)

        class RecordingClient(FakeClient):
            def __init__(self, scripted, final_text):
                self.chat = type("Chat", (), {
                    "completions": RecordingCompletions(scripted, final_text)
                })()

        tool_call_msg = FakeMessage(
            tool_calls=[FakeCall("call_1", "save_memory", json.dumps({"fact": "偏好国产粮"}, ensure_ascii=False))]
        )
        final_text = "好的，已经记住啦。"

        original_client = agent.AsyncOpenAI
        agent.AsyncOpenAI = lambda **kw: RecordingClient([tool_call_msg, FakeMessage(content=final_text)], final_text)

        events = []

        async def run():
            async for kind, payload in agent.run_agent(
                "我喜欢国产粮", [], token=None,
                facts=[{"text": "养了一只3岁英短，名叫咪咪"}], user_id="99"):
                events.append((kind, payload))

        asyncio.run(run())
        agent.AsyncOpenAI = original_client

        # 注入断言：system 消息里应出现长期记忆文本
        sys_msgs = [m for m in captured.get("messages", []) if m.get("role") == "system"]
        assert any("咪咪" in m.get("content", "") for m in sys_msgs), "长期记忆未注入 system"
        # 落盘断言：save_memory 被本地执行
        facts = memory.get_facts("99")
        assert any("国产粮" in f.get("text", "") for f in facts), f"save_memory 未落盘: {facts}"
        # 事件断言：save_memory 成功会 yield memory 事件
        assert ("memory", "已记住") in events, f"未上报记忆事件: {events}"
        print("PASS: 长期记忆注入 + save_memory 本地执行落盘")
    finally:
        _restore_memory()


def test_session_title():
    """会话标题：从前三个用户问题提取（规则版，无 LLM 调用）。"""
    m = lambda role, text: {"role": role, "content": text}
    # 首问够长 → 直接作标题（首尾标点被剥离）
    assert memory._session_title([m("user", "我想买狗粮，有什么好的？")]) == "我想买狗粮，有什么好的"
    # 首问过短（寒暄）→ 借后两问补足
    t = memory._session_title([m("user", "你好"), m("user", "我的订单发货了吗")])
    assert t.startswith("你好") and "订单" in t, f"过短首问未兜底: {t!r}"
    # 限定前三个问题：第 4 问不得进标题
    t = memory._session_title([m("user", "帮我看看狗粮"), m("user", "第二问"),
                               m("user", "第三问"), m("user", "第四条问题XYZ")])
    assert t == "帮我看看狗粮", f"标题未限定前三问: {t!r}"
    # 超长截断到 SESSION_TITLE_LEN + 省略号
    t = memory._session_title([m("user", "我" * 40)])
    assert len(t) == config.SESSION_TITLE_LEN + 1 and t.endswith("…"), f"截断不对: {t!r}"
    # 无用户消息 → 空标题
    assert memory._session_title([m("assistant", "您好"), m("system", "内部附注")]) == "", "无用户消息应为空标题"
    print("PASS: 会话标题从前三个用户问题提取正常")


def test_session_ownership():
    """会话列表按归属过滤；跨用户删除被拒；未登录自洽；删除后列表收缩。"""
    tmp = _use_temp_memory()
    # 彻底清 test 前缀（scan 可能漏，直接删固定 id），避免上次残留影响数量断言
    r = memory._redis()
    if r:
        for sid in ("s-a1", "s-a2", "s-b1", "s-anon"):
            r.delete(memory._k("session:" + sid))
            for uid in ("", "12", "13"):
                r.zrem(memory._k("sessions:" + uid), sid)
    try:
        memory.save_session("s-a1", 12, [{"role": "user", "content": "第一个会话"}])
        memory.save_session("s-a2", 12, [{"role": "user", "content": "第二个会话"}])
        memory.save_session("s-b1", 13, [{"role": "user", "content": "第三个会话"}])
        memory.save_session("s-anon", None, [{"role": "user", "content": "未登录会话"}])

        assert len(memory.list_sessions("12")) == 2, "user12 会话数不对"
        assert len(memory.list_sessions("13")) == 1, "user13 会话数不对"
        assert {s["session_id"] for s in memory.list_sessions("12")} == {"s-a1", "s-a2"}, "user12 列表串号"
        assert [s["session_id"] for s in memory.list_sessions(None)] == ["s-anon"], "未登录用户列表不对"
        assert {s["title"] for s in memory.list_sessions("12")} == {"第一个会话", "第二个会话"}, "列表标题不对"

        # 越权删别人的 → forbidden，且不改变任何数据
        r = memory.delete_session("s-b1", "12")
        assert r["ok"] is False and r["reason"] == "forbidden", f"越权删除未被拒: {r}"
        assert len(memory.list_sessions("13")) == 1, "越权删除动了别人的会话"
        # 删不存在的 → not_found
        assert memory.delete_session("nope", "12")["reason"] == "not_found"

        # 删自己的 → 成功 + 列表收缩 + 历史物理消失
        assert memory.delete_session("s-a1", "12")["ok"] is True
        assert [s["session_id"] for s in memory.list_sessions("12")] == ["s-a2"], "删除后列表未收缩"
        assert memory.get_history("s-a1") == [], "物理删除后历史仍在"
        # 未登录用户能删自己的
        assert memory.delete_session("s-anon", None)["ok"] is True, "未登录用户删自己的会话失败"
        print("PASS: 会话归属过滤 + 越权删除被拒 + 物理删除生效")
    finally:
        _restore_memory()


def test_rate_limit_logic():
    """限流计数/身份隔离/用量查询（用假 Redis，离线可跑）。"""
    import ratelimit

    class FakeRedis:
        def __init__(self):
            self.counters = {}
            self.expirations = {}
            self.hashes = {}

        def incr(self, key):
            self.counters[key] = self.counters.get(key, 0) + 1
            return self.counters[key]

        def expire(self, key, secs):
            self.expirations[key] = secs

        def pipeline(self):
            return self

        def hincrby(self, key, field, amount):
            h = self.hashes.setdefault(key, {})
            h[field] = h.get(field, 0) + amount

        def sadd(self, key, member):
            pass

        def execute(self):
            return []

        def hgetall(self, key):
            return dict(self.hashes.get(key, {}))

    fake = FakeRedis()
    ratelimit._client = fake
    ratelimit._failed = False
    old_limit = config.AI_RATE_LIMIT_DAILY
    config.AI_RATE_LIMIT_DAILY = 3
    try:
        # 用户与访客分开计数，各自上限 3
        results = [ratelimit.check_and_incr("7", "1.2.3.4") for _ in range(4)]
        assert [r[0] for r in results] == [True, True, True, False], f"限流未生效: {results}"
        assert results[-1][1:3] == (4, 3), f"用量/上限错误: {results[-1]}"
        other = ratelimit.check_and_incr(None, "5.6.7.8")
        assert other[0] is True, "不同 IP 不应互相影响"
        # 过期时间必须设，否则计数永不清零
        assert fake.expirations, "INCR 后未设置 EXPIRE"

        # 用量统计可读
        ratelimit.record_tokens("7", "1.2.3.4", "你好", "您好", 1)
        rows = ratelimit.today_usage(1)
        assert any(r["chats"] == 1 and r["estTokens"] > 0 for r in rows), f"用量未落账: {rows}"
        print("PASS: Redis 限流计数、身份隔离与用量统计正常")
    finally:
        config.AI_RATE_LIMIT_DAILY = old_limit
        ratelimit._client = None
        ratelimit._failed = False


def test_rag_collection_switch():
    """蓝绿切换：current_collection 读文件/内存指针，切换后只读新名。"""
    old = rag._active_collection
    old_file = rag._ACTIVE_FILE.read_text(encoding="utf-8") if rag._ACTIVE_FILE.exists() else ""
    try:
        rag._active_collection = None
        assert rag.current_collection(), "应回退到配置默认集合"
        rag.switch_active("petmall_rag_test_switch")
        assert rag.current_collection() == "petmall_rag_test_switch", "切换后指针未更新"
        assert rag._ACTIVE_FILE.read_text(encoding="utf-8").strip() == "petmall_rag_test_switch"
        print("PASS: RAG 蓝绿集合切换（内存指针+落盘）正常")
    finally:
        rag._active_collection = old
        if old_file:
            rag._ACTIVE_FILE.write_text(old_file, encoding="utf-8")
        elif rag._ACTIVE_FILE.exists():
            rag._ACTIVE_FILE.unlink()


def test_rag_degrade():
    """RAG 降级：无 key / embedding 失败时不抛异常，返回 error 让模型走其它工具。"""
    old_key = config.DASHSCOPE_EMBED_KEY
    try:
        config.DASHSCOPE_EMBED_KEY = ""
        rag._reset_for_test()
        r = rag.rag_search("适合肠胃敏感的猫粮")
        assert "error" in r and "未配置" in r["error"], f"无 key 降级失败: {r}"
        print("PASS: RAG 无 key 优雅降级")
    finally:
        config.DASHSCOPE_EMBED_KEY = old_key
        rag._reset_for_test()


def test_image_inline():
    """用户图先内联成 base64：模型自己反复拉 OSS 图会 400 Failed to download images。"""
    import sys
    import types

    class FakeResp:
        status_code = 200
        headers = {"content-type": "image/jpeg"}
        content = b"\xff\xd8fake-jpeg"

    class FakeClient:
        def __init__(self, **kw):
            pass

        async def __aenter__(self):
            return self

        async def __aexit__(self, *a):
            return False

        async def get(self, url):
            return FakeResp()

    old = sys.modules.get("httpx")
    sys.modules["httpx"] = types.SimpleNamespace(AsyncClient=FakeClient)
    try:
        out = asyncio.run(agent._inline_image("https://x.aliyuncs.com/upload/a.jpg"))
        assert out.startswith("data:image/jpeg;base64,"), f"OSS 图未内联: {out[:40]}"
        same = "data:image/png;base64,AAAA"
        assert asyncio.run(agent._inline_image(same)) == same, "data URL 不该被二次处理"
        assert asyncio.run(agent._inline_image("")) == "", "空图应原样返回"
    finally:
        if old is None:
            sys.modules.pop("httpx", None)
        else:
            sys.modules["httpx"] = old
    print("PASS: 用户图先内联成 base64，data URL/空值原样透传")


def test_history_image_reupload():
    """§3.1：前端上传失败（data URL）时，由 AI 服务转存 OSS 再写历史；失败则留空串。"""
    import base64
    import sys
    import types

    import main

    posted = {}

    class OkResp:
        def json(self):
            return {"code": 200, "data": {"url": "https://x.aliyuncs.com/chat/a.jpg"}}

    class BadResp:
        def json(self):
            return {"code": 500, "message": "上传失败"}

    class FakeClient:
        def __init__(self, resp, **kw):
            self._resp = resp

        async def __aenter__(self):
            return self

        async def __aexit__(self, *a):
            return False

        async def post(self, url, files=None, **kw):
            posted["url"] = url
            posted["files"] = files
            return self._resp

    def run_with(resp):
        sys.modules["httpx"] = types.SimpleNamespace(
            AsyncClient=lambda **kw: FakeClient(resp, **kw)
        )
        data = "data:image/jpeg;base64," + base64.b64encode(b"\xff\xd8fake-jpeg").decode()
        return asyncio.run(main._reupload_image(data))

    old = sys.modules.get("httpx")
    try:
        url = run_with(OkResp())
        assert url == "https://x.aliyuncs.com/chat/a.jpg", f"转存结果不对: {url}"
        assert "scene=chat" in posted["url"], f"会话图必须落 chat 前缀: {posted['url']}"
        assert posted["files"]["file"][0].endswith(".jpg"), posted["files"]

        assert run_with(BadResp()) == "", "转存失败必须返回空串（B 兜底），不能让 base64 进 Redis"
    finally:
        if old is None:
            sys.modules.pop("httpx", None)
        else:
            sys.modules["httpx"] = old
    print("PASS: 会话图 data URL 由服务端转存 OSS(scene=chat)，失败降级为空串")


def test_ai_quota_notice():
    """§1.5：额度提醒的阈值与幂等（纯函数 + 假 HTTP，不烧 token）。"""
    import sys
    import types

    import notify

    # 阈值矩阵：limit=50 时 80% = 40
    assert notify.quota_event(39, 50) is None, "未到 80% 不该提醒"
    assert notify.quota_event(40, 50) == notify.WARNING, "恰好 80% 应预警"
    assert notify.quota_event(41, 50) == notify.WARNING, "80%~99% 每轮都算预警，靠幂等键去重"
    assert notify.quota_event(49, 50) == notify.WARNING
    assert notify.quota_event(50, 50) == notify.EXHAUSTED, "用尽优先于预警"
    assert notify.quota_event(51, 50) == notify.EXHAUSTED, "被拒后继续请求仍是已用尽"
    assert notify.quota_event(0, 0) is None, "limit 非法不发"

    posted = {}

    class FakeResp:
        status_code = 200

        def json(self):
            return {"code": 200, "data": "已写入"}

    class FakeClient:
        def __init__(self, **kw):
            pass

        async def __aenter__(self):
            return self

        async def __aexit__(self, *a):
            return False

        async def post(self, url, json=None, headers=None, **kw):
            posted["url"] = url
            posted["json"] = json
            posted["headers"] = headers
            return FakeResp()

    old = sys.modules.get("httpx")
    sys.modules["httpx"] = types.SimpleNamespace(AsyncClient=FakeClient)
    old_token = config.NOTIFY_INTERNAL_TOKEN
    config.NOTIFY_INTERNAL_TOKEN = "unit-test-token"
    try:
        r = asyncio.run(notify.notify_quota(12, 39, 50))
        assert r is None and "url" not in posted, "未到阈值不该发请求"

        r = asyncio.run(notify.notify_quota(12, 40, 50))
        assert r and r["type"] == notify.WARNING and r["sent"], r
        assert posted["url"].endswith("/notification/internal"), posted["url"]
        assert posted["headers"].get("X-Notify-Token") == "unit-test-token", "内部接口要带密钥"
        body = posted["json"]
        assert body["userId"] == 12 and body["type"] == notify.WARNING
        assert body["eventId"].startswith("AI_QUOTA_WARNING:12:"), f"幂等键必须带日期: {body['eventId']}"
        assert len(body["eventId"].split(":")) == 3, "event_id 形如 类型:uid:日期"
        assert "40/50" in body["content"], body["content"]

        r = asyncio.run(notify.notify_quota(None, 40, 50))
        assert r is None, "未登录（无 userId）不应写站内信"
    finally:
        config.NOTIFY_INTERNAL_TOKEN = old_token
        if old is None:
            sys.modules.pop("httpx", None)
        else:
            sys.modules["httpx"] = old
    print("PASS: AI 额度提醒阈值矩阵 + 幂等键带日期 + 未登录不发 + 内部密钥")


if __name__ == "__main__":
    # 自测绝不写真实 Milvus 事实集合：禁用永久存档，只测 Redis 热路径
    import fact_store
    fact_store._disabled = True
    test_tool_schemas_valid()
    test_visual_compare_tool()
    test_visual_search_tool()
    test_image_inline()
    test_history_image_reupload()
    test_ai_quota_notice()
    test_visual_inspect_tool()
    test_compact_product()
    test_tool_calling_loop()
    test_coupon_desc()
    test_cart_pet_tools_schemas()
    test_memory_roundtrip()
    test_memory_dedupe_and_cap()
    test_memory_forget()
    test_memory_injection_and_local_tools()
    test_fact_store_dual_write_and_rehydrate()
    test_session_title()
    test_session_ownership()
    test_rate_limit_logic()
    test_rag_degrade()
    test_rag_collection_switch()
    print("\n全部自检通过 [OK]")
