"""视觉特征卡：把"一张图"变成固定术语的文本，供「以图找同款」做向量召回。

为什么需要：v1 靠文字粗筛找候选，而商城里有大量"商品名/描述与图片内容毫无关联"的商品
（例如 `173 狗狗雪糕` 的图是动漫人物腿部特写），用户说不出商品名就必然 0 结果。
把图片描述成结构化文本后，用户图和商品图都能落到同一个向量空间里比较。

三条铁律（docs/ai/visual-product-match-v2.md §3）：
1. **schema 只有一份**：用户侧（工具参数）和商品侧（批量生成）都从这里取，否则两侧术语会漂移；
2. **card_to_text() 只有一份**：检索和入库必须拼出完全一样格式的文本，否则向量不可比；
3. **枚举闭集**：自由描述会让模型各说各的，闭集才能保证可比性，也方便人肉排查。
"""
import json
import logging
import os
import re
import time
from pathlib import Path

import config

log = logging.getLogger(__name__)

CACHE_FILE = Path(config.IMAGE_CARD_CACHE).parent / "image_cards.json"

# 字段与枚举（顺序即拼文本顺序）
CARD_ENUMS = {
    "category": ["玩偶/公仔", "服饰", "食品/零食", "窝垫", "玩具", "清洁用品", "图文素材", "其他"],
    "colors": ["白", "黑", "红", "黄", "蓝", "绿", "粉", "紫", "棕", "灰", "金", "银"],
    "material": ["布料", "毛绒", "塑料", "金属", "食品", "纸", "未知"],
    "subject": ["猫", "狗", "人物", "动漫角色", "静物", "场景", "文字截图", "其他"],
    "style": ["写实摄影", "动漫插画", "卡通", "纯色/矢量", "其他"],
    "scene": ["室内", "户外", "纯色背景", "其他"],
}
MAX_COLORS = 3

_PROMPT = """你是电商图片标注器。只输出一个 JSON 对象，不要任何解释、不要 Markdown 代码块。

字段与可选值（必须严格从中选择，不要自创）：
- category: %s
- colors: 1~3 个，来自 %s
- material: %s
- subject: %s
- style: %s
- scene: %s
- text_on_image: 图上清晰可见的文字原文；没有就填 "无"（不要翻译、不要推测）
- is_product_shot: 布尔值，这张图看起来是不是"商品照/商品图"（商品图=true，纯风景/表情包/聊天截图=false）

只输出 JSON，例如：
{"category":"玩偶/公仔","colors":["白","粉"],"material":"布料","subject":"动漫角色","style":"动漫插画","scene":"纯色背景","text_on_image":"无","is_product_shot":true}
""" % (
    "/".join(CARD_ENUMS["category"]),
    "/".join(CARD_ENUMS["colors"]),
    "/".join(CARD_ENUMS["material"]),
    "/".join(CARD_ENUMS["subject"]),
    "/".join(CARD_ENUMS["style"]),
    "/".join(CARD_ENUMS["scene"]),
)


def _pick(value, field, default=None):
    """把模型给的值收敛到枚举闭集里，非法的落到"其他/未知"。"""
    allowed = CARD_ENUMS[field]
    if value in allowed:
        return value
    if isinstance(value, str) and value.strip():
        for a in allowed:                      # 允许"白色"→"白"这类近似
            if a != "其他" and (a in value or value in a):
                return a
    return default or ("未知" if field == "material" else "其他")


def normalize_card(card: dict) -> dict:
    """把任意来源（模型输出 / 工具参数）的卡规范成同一形状。"""
    card = card or {}
    colors = card.get("colors") or []
    if isinstance(colors, str):
        colors = [colors]
    picked = []
    for c in colors:
        v = _pick(c, "colors")
        if v != "其他" and v not in picked:
            picked.append(v)
    if not picked:
        picked = ["白"]

    text = card.get("text_on_image")
    text = ("" if text is None else str(text)).strip()
    if len(text) > 40:
        text = text[:40]

    return {
        "category": _pick(card.get("category"), "category"),
        "colors": picked[:MAX_COLORS],
        "material": _pick(card.get("material"), "material"),
        "subject": _pick(card.get("subject"), "subject"),
        "style": _pick(card.get("style"), "style"),
        "scene": _pick(card.get("scene"), "scene"),
        "text_on_image": text or "无",
        "is_product_shot": bool(card.get("is_product_shot", True)),
    }


def card_to_text(card: dict) -> str:
    """拼成检索文本。**入库和检索都必须调这个函数**，格式一变两侧就不可比了。"""
    c = normalize_card(card)
    return ("【图片特征】品类:{category}；主色:{colors}；材质:{material}；"
            "主体:{subject}；风格:{style}；场景:{scene}；图上文字:{text}").format(
        category=c["category"], colors="、".join(c["colors"]), material=c["material"],
        subject=c["subject"], style=c["style"], scene=c["scene"], text=c["text_on_image"],
    )


# ── 缓存：同一张商品图只标注一次 ──────────────────────────────────────────

def load_cache() -> dict:
    try:
        return json.loads(CACHE_FILE.read_text(encoding="utf-8"))
    except Exception:
        return {}


def _save_cache(cache: dict) -> None:
    try:
        CACHE_FILE.parent.mkdir(parents=True, exist_ok=True)
        tmp = CACHE_FILE.with_suffix(".tmp")
        tmp.write_text(json.dumps(cache, ensure_ascii=False, indent=1), encoding="utf-8")
        os.replace(tmp, CACHE_FILE)
    except Exception as e:
        log.warning("图片特征卡缓存写入失败: %s", e)


# ── 让视觉模型标注一张图（商品侧批量用；用户侧由主模型直接填工具参数） ──

def _optimized_url(url: str) -> str:
    """OSS 图带上缩放参数再发给模型：下载更快、模型读图也更省。

    实测原图 700KB~4MB，缩到长边 512 后视觉模型耗时基本不变（2.9s vs 3.1s），
    但省下的是 DeepSeek 侧的下载时间，商品图多时差别明显。
    非 OSS 地址（已经带 ?query 的）原样返回。
    """
    if "aliyuncs.com" not in url or "?" in url:
        return url
    return url + "?x-oss-process=image/resize,l_512/quality,q_70"


def describe_image(image_url: str, client=None) -> dict | None:
    """调视觉模型把图片标成特征卡；失败返回 None（调用方跳过这张图）。"""
    if not image_url or not str(image_url).startswith(("http://", "https://")):
        return None
    if not config.DEEPSEEK_API_KEY:
        return None
    try:
        if client is None:
            from openai import OpenAI
            client = OpenAI(api_key=config.DEEPSEEK_API_KEY, base_url=config.DEEPSEEK_BASE_URL,
                            timeout=30, max_retries=0)
        resp = client.chat.completions.create(
            model=config.LLM_MODEL,
            messages=[
                {"role": "system", "content": _PROMPT},
                {"role": "user", "content": [
                    {"type": "text", "text": "请标注这张图片。"},
                    {"type": "image_url", "image_url": {"url": _optimized_url(image_url), "detail": "low"}},
                ]},
            ],
            temperature=0,
            # deepseek-flash 会先吐一段 reasoning_content，给太小会把 token 吃光、content 为空
            # （实测 max_tokens=100 时 finish_reason=length、content=''）
            max_tokens=1200,
        )
        raw = resp.choices[0].message.content or ""
        # 模型偶尔带 ```json 或前后解释，截取第一个 {...}
        start, end = raw.find("{"), raw.rfind("}")
        if start < 0 or end <= start:
            log.warning("图片标注没有返回 JSON: %s", raw[:120])
            return None
        return normalize_card(json.loads(raw[start:end + 1]))
    except Exception as e:
        log.warning("图片标注失败 %s: %s", str(image_url)[-40:], str(e)[:200])
        return None


def describe_with_cache(image_url: str, cache: dict, client=None) -> dict | None:
    """带缓存的标注：URL 不变就直接用上次的卡（全量重建每 24h 跑，不能每次重算）。"""
    if image_url in cache:
        return normalize_card(cache[image_url])
    card = describe_image(image_url, client)
    if card is None:
        return None
    cache[image_url] = card
    _save_cache(cache)
    return card


def stats(cache: dict | None = None) -> dict:
    c = load_cache() if cache is None else cache
    return {"cached_images": len(c), "cache_file": str(CACHE_FILE),
            "updated_at": time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(CACHE_FILE.stat().st_mtime))
            if CACHE_FILE.exists() else None}
