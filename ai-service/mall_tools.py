"""工具层：Agent 通过 Function Calling 调用的商城工具，底层 HTTP 调 Spring Boot 接口。"""
import httpx
from config import MALL_API_BASE
from image_card import CARD_ENUMS as _CARD_ENUMS

_TIMEOUT = httpx.Timeout(8.0)


def _page_list(data: dict) -> list:
    """兼容分页返回 {total, list} 与旧的全量数组两种形状。"""
    payload = data.get("data")
    if isinstance(payload, dict):
        return payload.get("list") or []
    return payload or []


def _compact_product(p: dict, with_desc: bool = False) -> dict:
    """裁剪商品字段，列表场景不带长描述，控制 token。"""
    out = {
        "id": p.get("id"),
        "name": p.get("name"),
        "price": p.get("price"),
        "sales": p.get("sales"),
        "stock": p.get("stock"),
        "categoryName": p.get("categoryName"),
        "image": p.get("image"),
    }
    if with_desc:
        out["description"] = (p.get("description") or "")[:300]
    return out


async def _get(path: str, params: dict = None, token: str = None) -> dict:
    headers = {"Authorization": f"Bearer {token}"} if token else {}
    # trust_env=False：本机系统代理（Clash 等）会拦截 localhost 请求返回 503，
    # 商城接口是本地回环，必须绕过代理；DeepSeek 客户端不受此设置影响
    async with httpx.AsyncClient(timeout=_TIMEOUT, trust_env=False) as client:
        r = await client.get(f"{MALL_API_BASE}{path}", params=params, headers=headers)
        body = r.json()
    # 业务错误码必须抛出：否则 401 的 data=null 会被上层当成空列表，
    # 未登录查订单会被误报成"没有订单"而不是引导登录
    if body.get("code") != 200:
        raise RuntimeError(body.get("message") or f"HTTP {r.status_code}")
    return body


async def resolve_user_id(token: str):
    """用商城 token 换当前用户ID（长期记忆按用户隔离，不复制 JWT 密钥）。"""
    data = await _get("/user/info", token=token)
    u = data.get("data") or {}
    uid = u.get("id")
    return str(uid) if uid is not None else None


async def resolve_user_role(token: str):
    """用商城 token 取用户角色（管理员用量看板用）。失败返回 None。"""
    try:
        data = await _get("/user/info", token=token)
        return (data.get("data") or {}).get("role")
    except Exception:
        return None


async def fetch_product_card(product_id):
    """按 ID 取一件商品，供回放历史时补卡片（要图片，内部附注里没有）。查不到返回 None。"""
    try:
        body = await _get(f"/product/public/{product_id}")
    except Exception:
        return None
    p = body.get("data") or {}
    if not p.get("id"):
        return None
    return _compact_product(p)


async def fetch_order(token: str, order_id):
    """按 ID 取订单（下单成功后回写卡片用）。后端 /order/{id} 会校验归属，拿不到就返回 None。"""
    try:
        body = await _get(f"/order/{int(order_id)}", token=token)
    except Exception:
        return None
    o = body.get("data") or {}
    if not o.get("id"):
        return None
    return {
        "id": o.get("id"),
        "orderNo": o.get("orderNo"),
        "totalAmount": o.get("totalAmount"),
        "status": o.get("status"),
        "address": o.get("address"),
        "receiverName": o.get("receiverName"),
        "receiverPhone": o.get("receiverPhone"),
        "createTime": o.get("createTime"),
        "items": [
            {"name": it.get("productName"), "quantity": it.get("quantity"), "price": it.get("price")}
            for it in (o.get("orderItems") or [])
        ],
    }


async def search_products(keyword: str) -> str:
    """按关键词搜索上架商品（后端已分页，这里只取前 10 条）。"""
    data = await _get("/product/public/search", {"keyword": keyword, "size": 10, "sort": "sales_desc"})
    items = _page_list(data)
    return {"count": len(items), "products": [_compact_product(p) for p in items]}


async def get_product_reviews(product_id: int, limit: int = 20) -> str:
    """某商品的评价概况：均分、星级分布、最近评价原文，供 AI 归纳口碑。

    只返回审核通过的评价（后端已过滤）。正文截到 200 字、最多 20 条，
    避免几百条评价把上下文撑爆——总结用不到全部原文。
    """
    try:
        summary = await _get(f"/review/summary/{int(product_id)}")
    except Exception:
        summary = {}
    try:
        data = await _get(f"/review/product/{int(product_id)}")
    except Exception:
        data = {}
    items = data.get("data") or []
    s = summary.get("data") or {}
    reviews = []
    for r in items[:limit]:
        content = (r.get("content") or "").strip()
        if not content:
            continue
        reviews.append({
            "rating": r.get("rating"),
            "content": content[:200],
            "time": (r.get("createTime") or "")[:10],
        })
    return {
        "productId": product_id,
        "total": s.get("total", len(items)),
        "avgRating": s.get("avgRating", 0),
        "distribution": s.get("distribution") or {},
        "reviews": reviews,
        "empty": len(items) == 0,
    }


async def get_product_detail(product_id: int) -> str:
    """获取单个商品的详细信息（含描述、库存、图片）。"""
    data = await _get(f"/product/public/{product_id}")
    p = data.get("data")
    if not p:
        return {"error": "商品不存在"}
    return _compact_product(p, with_desc=True)


async def recommend_hot_products(category_id: int = None) -> str:
    """按销量推荐热门商品（可限定分类），返回销量最高的 5 件。"""
    params = {"status": 1, "size": 5, "sort": "sales_desc"}
    if category_id is not None:
        params["categoryId"] = category_id
    data = await _get("/product/public/list", params)
    return {"products": [_compact_product(p) for p in _page_list(data)]}


async def get_my_orders(token: str, status: int = None) -> str:
    """查询当前登录用户的订单列表。status: 0待支付 1待发货 2待收货 3已完成 4已取消 5退款中 6已退款。"""
    # /order/list 不支持 status 参数，拉全量后本地过滤
    data = await _get("/order/list", token=token)
    orders = data.get("data") or []
    if isinstance(orders, dict):  # 容错
        orders = []
    if status is not None:
        orders = [o for o in orders if o.get("status") == status]
    return {
        "count": len(orders),
        "orders": [
            {
                "id": o.get("id"),
                "orderNo": o.get("orderNo"),
                "status": o.get("status"),
                "totalAmount": o.get("totalAmount"),
                "createTime": o.get("createTime"),
                "items": [
                    {"name": it.get("productName"), "quantity": it.get("quantity")}
                    for it in (o.get("orderItems") or [])
                ],
            }
            for o in orders[:10]
        ],
    }


async def get_order_detail(token: str, order_id: int) -> str:
    """获取当前用户某个订单的详情（含物流、收货信息）。"""
    data = await _get(f"/order/{order_id}", token=token)
    o = data.get("data")
    if not o:
        return {"error": data.get("message") or "订单不存在或无权查看"}
    return {
        "id": o.get("id"),
        "orderNo": o.get("orderNo"),
        "status": o.get("status"),
        "totalAmount": o.get("totalAmount"),
        "address": o.get("address"),
        "receiverName": o.get("receiverName"),
        "receiverPhone": o.get("receiverPhone"),
        "logisticsCompany": o.get("logisticsCompany"),
        "logisticsNo": o.get("logisticsNo"),
        "createTime": o.get("createTime"),
        "payTime": o.get("payTime"),
        "items": [
            {"name": it.get("productName"), "quantity": it.get("quantity"), "price": it.get("price")}
            for it in (o.get("orderItems") or [])
        ],
    }


# ---- 购物车 ----
async def add_to_cart(token: str, product_id: int, quantity: int = 1) -> str:
    """将商品加入购物车（不扣款）。"""
    if quantity < 1:
        quantity = 1
    try:
        async with httpx.AsyncClient(timeout=_TIMEOUT, trust_env=False) as client:
            resp = await client.post(
                f"{MALL_API_BASE}/cart/add",
                json={"productId": product_id, "quantity": quantity},
                headers={"Authorization": f"Bearer {token}"},
            )
            resp.raise_for_status()
            result = resp.json()
        if result.get("code") == 200:
            return {"success": True, "message": result.get("message", "已加入购物车")}
        raise RuntimeError(result.get("message") or f"HTTP {resp.status_code}")
    except RuntimeError:
        raise
    except Exception as e:
        raise RuntimeError(f"加购失败: {e}")


async def get_cart(token: str) -> str:
    """查询当前用户的购物车商品列表。"""
    data = await _get("/cart/list", token=token)
    items = data.get("data") or []
    return {
        "count": len(items),
        "items": [
            {
                "id": it.get("id"),
                "productId": it.get("productId"),
                "productName": it.get("productName"),
                "price": it.get("price"),
                "quantity": it.get("quantity"),
                "productImage": it.get("productImage"),
                "merchantName": it.get("merchantName"),
            }
            for it in items
        ],
    }


async def delete_cart_item(token: str, cart_id: int) -> str:
    """删除购物车中的一件商品。"""
    async with httpx.AsyncClient(timeout=_TIMEOUT, trust_env=False) as client:
        resp = await client.delete(
            f"{MALL_API_BASE}/cart/{cart_id}",
            headers={"Authorization": f"Bearer {token}"},
        )
        resp.raise_for_status()
        result = resp.json()
    if result.get("code") == 200:
        return {"success": True, "message": result.get("message", "已删除")}
    raise RuntimeError(result.get("message") or f"HTTP {resp.status_code}")


# ---- 优惠券 / 收货地址 / 账户 ----
def _coupon_desc(c: dict) -> str:
    """把券面额算成一句人话：模型自己算满减/折扣容易算错，能给的都先算好。"""
    try:
        val = float(c.get("value") or 0)
        thr = float(c.get("threshold") or 0)
    except (TypeError, ValueError):
        return str(c.get("name") or "")
    if c.get("type") == 1:  # 满减
        return f"满{thr:g}减{val:g}"
    return f"满{thr:g}享{val * 10:g}折" if thr > 0 else f"{val * 10:g}折"


async def get_coupon_center(token: str):
    """领券中心：可以领取的券（含门槛面额与剩余张数）。"""
    data = await _get("/coupon/list", token=token)
    items = data.get("data") or []
    return {
        "count": len(items),
        "coupons": [
            {
                "couponId": c.get("id"),  # 领券传这个 id
                "name": c.get("name"),
                "rule": _coupon_desc(c),
                "stock": c.get("stock"),
            }
            for c in items[:10]
        ],
    }


async def get_my_coupons(token: str):
    """当前用户已领取的券。myCouponId 是支付时用的券ID，和 couponId 不是一回事。"""
    data = await _get("/coupon/my", token=token)
    items = data.get("data") or []
    return {
        "count": len(items),
        "coupons": [
            {
                "myCouponId": c.get("id"),  # 支付时传这个
                "name": c.get("name"),
                "rule": _coupon_desc(c),
                "status": "未使用" if c.get("status") == 0 else "已使用",
            }
            for c in items[:10]
        ],
    }


async def receive_coupon(token: str, coupon_id: int):
    """领取一张券（coupon_id 取自 get_coupon_center）。"""
    async with httpx.AsyncClient(timeout=_TIMEOUT, trust_env=False) as client:
        resp = await client.post(
            f"{MALL_API_BASE}/coupon/receive/{int(coupon_id)}",
            headers={"Authorization": f"Bearer {token}"},
        )
        resp.raise_for_status()
        result = resp.json()
    if result.get("code") == 200:
        return {"success": True, "message": result.get("message", "领取成功")}
    raise RuntimeError(result.get("message") or f"HTTP {resp.status_code}")


async def list_addresses(token: str):
    """当前用户保存的收货地址。"""
    data = await _get("/address/list", token=token)
    items = data.get("data") or []
    return {
        "count": len(items),
        "addresses": [
            {
                "id": a.get("id"),
                "receiverName": a.get("receiverName"),
                "receiverPhone": a.get("receiverPhone"),
                "detail": a.get("detail"),
                "isDefault": bool(a.get("isDefault")),
            }
            for a in items
        ],
    }


async def get_balance(token: str):
    """当前用户账户余额（余额支付用）。只取需要的字段，别把整条用户记录喂给模型。"""
    data = await _get("/user/info", token=token)
    u = data.get("data") or {}
    return {
        "username": u.get("username"),
        "balance": float(u.get("balance") or 0),
    }


# ---- 宠物档案 ----
async def get_my_pet_profile(token: str) -> str:
    """查询当前用户的宠物档案。"""
    data = await _get("/pet-profile/list", token=token)
    items = data.get("data") or []
    return {
        "count": len(items),
        "profiles": [
            {
                "id": p.get("id"),
                "name": p.get("name"),
                "petType": p.get("petType"),
                "breed": p.get("breed"),
                "ageMonths": p.get("ageMonths"),
                "weightKg": p.get("weightKg"),
                "notes": p.get("notes"),
                "isPrimary": p.get("isPrimary"),
            }
            for p in items
        ],
    }


async def set_pet_profile(
    token: str,
    pet_type: str,
    name: str = None,
    breed: str = None,
    age_months: int = None,
    weight_kg: float = None,
    notes: str = None,
    is_primary: bool = None,
) -> str:
    """设置或更新用户的宠物档案。"""
    body = {
        "name": name,
        "petType": pet_type,
        "breed": breed,
        "ageMonths": age_months,
        "weightKg": weight_kg,
        "notes": notes,
        "isPrimary": 1 if is_primary else 0,
    }
    async with httpx.AsyncClient(timeout=_TIMEOUT, trust_env=False) as client:
        resp = await client.post(
            f"{MALL_API_BASE}/pet-profile",
            json=body,
            headers={"Authorization": f"Bearer {token}"},
        )
        resp.raise_for_status()
        result = resp.json()
    if result.get("code") == 200:
        return {"success": True, "message": result.get("message", "宠物档案已保存")}
    raise RuntimeError(result.get("message") or f"HTTP {resp.status_code}")


async def delete_pet_profile(token: str, pet_id: int) -> str:
    """删除宠物档案。"""
    async with httpx.AsyncClient(timeout=_TIMEOUT, trust_env=False) as client:
        resp = await client.delete(
            f"{MALL_API_BASE}/pet-profile/{pet_id}",
            headers={"Authorization": f"Bearer {token}"},
        )
        resp.raise_for_status()
        result = resp.json()
    if result.get("code") == 200:
        return {"success": True, "message": result.get("message", "已删除")}
    raise RuntimeError(result.get("message") or f"HTTP {resp.status_code}")


# ---- Function Calling 工具声明（OpenAI 格式）----
TOOL_SCHEMAS = [
    {
        "type": "function",
        "function": {
            "name": "search_products",
            "description": "按关键词搜索商城中的商品（如狗粮、猫砂、牵引绳等）。用户想找某类商品时使用。",
            "parameters": {
                "type": "object",
                "properties": {"keyword": {"type": "string", "description": "搜索关键词"}},
                "required": ["keyword"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_product_reviews",
            "description": "查看某商品的评价概况：平均分、星级分布、最近评价原文。用户问「评价怎么样/口碑如何/值不值得买/有没有差评」时调用。product_id 必须来自本轮真实查询结果。",
            "parameters": {
                "type": "object",
                "properties": {
                    "product_id": {"type": "integer", "description": "商品ID（本轮查到的真实商品）"},
                },
                "required": ["product_id"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_product_detail",
            "description": "查询某个商品的详细信息（描述、库存、价格）。用户询问具体商品时使用。",
            "parameters": {
                "type": "object",
                "properties": {"product_id": {"type": "integer", "description": "商品ID"}},
                "required": ["product_id"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "recommend_hot_products",
            "description": "推荐销量最高的热门商品，可限定商品分类。用户想要推荐/不知道买什么时使用。",
            "parameters": {
                "type": "object",
                "properties": {"category_id": {"type": "integer", "description": "可选，分类ID"}},
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "recommend_products",
            "description": (
                "【定稿/锁单工具】向用户推荐或列举具体商品前必须调用。"
                "提交本轮用 search_products / recommend_hot_products / get_product_detail "
                "查到的真实商品ID（最多6个，按推荐优先级排序）。系统校验后回传这些商品的"
                "权威信息（名称、价格等必须照抄），并向用户展示商品卡片。"
                "禁止提交未在查询结果中出现的ID。"
            ),
            "parameters": {
                "type": "object",
                "properties": {
                    "product_ids": {
                        "type": "array",
                        "items": {"type": "integer"},
                        "description": "本轮已查到的真实商品ID列表，按推荐优先级排序，最多6个",
                    }
                },
                "required": ["product_ids"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_my_orders",
            "description": "查询当前登录用户自己的订单。用户问“我的订单/买了什么/发货了吗”时使用。",
            "parameters": {
                "type": "object",
                "properties": {
                    "status": {
                        "type": "integer",
                        "description": "订单状态筛选：0待支付 1待发货 2待收货 3已完成 4已取消 5退款中 6已退款，不传则查全部",
                    }
                },
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_order_detail",
            "description": "查询用户某个订单的详情，含物流单号、收货地址、商品明细。需要订单ID。",
            "parameters": {
                "type": "object",
                "properties": {"order_id": {"type": "integer", "description": "订单ID"}},
                "required": ["order_id"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "add_to_cart",
            "description": "将商品加入购物车（不扣款、不生成订单）。用户说「加入购物车/放进购物车」时使用。",
            "parameters": {
                "type": "object",
                "properties": {
                    "product_id": {"type": "integer", "description": "商品ID"},
                    "quantity": {"type": "integer", "description": "数量（默认1）", "default": 1},
                },
                "required": ["product_id"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_cart",
            "description": "查询当前用户的购物车商品列表。用户问「我购物车里有什么」时使用。",
            "parameters": {"type": "object", "properties": {}},
        },
    },
    {
        "type": "function",
        "function": {
            "name": "delete_cart_item",
            "description": "从购物车中删除一件商品。用户说「把XX从购物车删掉」时使用。",
            "parameters": {
                "type": "object",
                "properties": {
                    "cart_id": {"type": "integer", "description": "购物车商品ID（从 get_cart 获取）"},
                },
                "required": ["cart_id"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_my_pet_profile",
            "description": "查询当前用户的宠物档案。推荐商品前应先查此工具了解用户养了什么宠物，以提供更精准推荐。",
            "parameters": {"type": "object", "properties": {}},
        },
    },
    {
        "type": "function",
        "function": {
            "name": "set_pet_profile",
            "description": "设置或更新用户的宠物档案。用户主动提供宠物信息（如「我养了一只叫豆豆的金毛，2岁」）时调用。同一品种有多只时务必分别建档，并用 name 区分。",
            "parameters": {
                "type": "object",
                "properties": {
                    "name": {"type": "string", "description": "宠物名字（如「豆豆」）。用户没说就主动问一句；同品种多只时必须区分"},
                    "pet_type": {"type": "string", "description": "宠物类型: dog(狗)/cat(猫)/bird(鸟)/fish(鱼)/other(其他)"},
                    "breed": {"type": "string", "description": "品种"},
                    "age_months": {"type": "integer", "description": "年龄（月）"},
                    "weight_kg": {"type": "number", "description": "体重（kg）"},
                    "notes": {"type": "string", "description": "备注（如过敏、特殊饮食）"},
                    "is_primary": {"type": "boolean", "description": "是否主要宠物"},
                },
                "required": ["pet_type"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "delete_pet_profile",
            "description": "删除宠物档案。",
            "parameters": {
                "type": "object",
                "properties": {
                    "pet_id": {"type": "integer", "description": "宠物档案ID（从 get_my_pet_profile 获取）"},
                },
                "required": ["pet_id"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "save_memory",
            "description": "把值得长期记住的用户信息存下来（跨会话保留）。例如：用户的称呼、宠物名字、过敏源、口味/品牌偏好、预算习惯、常用城市。只记长期有效的事实；一次性问题（如“今天想看猫砂”）不要记。宠物的类型/品种/年龄/体重属于结构化信息，请用 set_pet_profile，不要重复记到这里。",
            "parameters": {
                "type": "object",
                "properties": {
                    "fact": {"type": "string", "description": "一条简短的事实，一句话，不超过50字"}
                },
                "required": ["fact"]
            }
        },
    },
    {
        "type": "function",
        "function": {
            "name": "forget_memory",
            "description": "删除已保存的长期记忆。用户说“忘掉/别记着某条信息”时按关键词删除；用户说“全部忘掉/清空记忆”时传 all=true。",
            "parameters": {
                "type": "object",
                "properties": {
                    "keyword": {"type": "string", "description": "要删除的记忆关键词（模糊匹配）"},
                    "all": {"type": "boolean", "description": "true = 清空该用户全部记忆"}
                }
            }
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_coupon_center",
            "description": "查询领券中心当前可领取的优惠券（含满减/折扣规则和剩余张数）。用户问有什么优惠、怎么买更便宜、有没有券可以领时调用。",
            "parameters": {"type": "object", "properties": {}},
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_my_coupons",
            "description": "查询当前用户已领取的优惠券及使用状态。用户问「我有什么券」「我的券还能用吗」时调用。",
            "parameters": {"type": "object", "properties": {}},
        },
    },
    {
        "type": "function",
        "function": {
            "name": "receive_coupon",
            "description": "领取一张优惠券。只有用户明确表示要领某张券时才调用；coupon_id 必须来自 get_coupon_center 的返回结果，不得自行编造。",
            "parameters": {
                "type": "object",
                "properties": {
                    "coupon_id": {"type": "integer", "description": "优惠券ID（来自 get_coupon_center 返回的 couponId）"},
                },
                "required": ["coupon_id"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "list_addresses",
            "description": "查询当前用户保存的收货地址。用户问「我有哪些地址」「寄到哪里」时调用。",
            "parameters": {"type": "object", "properties": {}},
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_balance",
            "description": "查询当前用户的账户余额。用户问「我余额还有多少」「够不够买」时调用。",
            "parameters": {"type": "object", "properties": {}},
        },
    },
    {
        "type": "function",
        "function": {
            "name": "create_order_draft",
            "description": "生成待确认的订单草稿（不会真正下单，系统会给用户展示确认卡片，用户点「确认下单」才创建订单）。用户明确表示要买、要下单时调用；商品ID只能来自本轮真实查询结果，不能编造。",
            "parameters": {
                "type": "object",
                "properties": {
                    "items": {
                        "type": "array",
                        "description": "要购买的商品清单",
                        "items": {
                            "type": "object",
                            "properties": {
                                "product_id": {"type": "integer", "description": "商品ID（本轮查到的真实商品）"},
                                "quantity": {"type": "integer", "description": "数量，默认1"},
                            },
                            "required": ["product_id"],
                        },
                    },
                    "address_id": {"type": "integer", "description": "收货地址ID（可选，来自 list_addresses；不传则用默认地址）"},
                    "coupon_id": {"type": "integer", "description": "我的券ID（可选，来自 get_my_coupons 的 myCouponId，仅用于提示支付时可用哪张券）"},
                },
                "required": ["items"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "rag_search",
            "description": (
                "语义检索商品知识库：当用户用描述性语言提出需求（如「适合肠胃敏感的猫粮」"
                "「有没有不掉毛的猫砂」），关键词搜索可能找不到时使用。"
                "返回相关商品描述片段和评价原文，仅供理解需求；"
                "推荐仍必须用 recommend_products 定稿，商品名/价格照抄定稿回传。"
            ),
            "parameters": {
                "type": "object",
                "properties": {
                    "query": {"type": "string", "description": "用自然语言描述的需求"},
                    "top_k": {"type": "integer", "description": "返回条数，默认5，最多10", "default": 5},
                },
                "required": ["query"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "inspect_product_image",
            "description": (
                "查看商品图片的实际内容：当用户明确询问商品图片本身时使用"
                "（如「这个商品图正经吗」「图片上写了什么」「图里是什么」「这图看着怎么样」"
                "「图片和描述一致吗」）。普通商品咨询、价格/评价/推荐问题不要调用。"
                "传入商品ID，系统会读取商品图片并客观描述画面内容。"
            ),
            "parameters": {
                "type": "object",
                "properties": {
                    "product_ids": {
                        "type": "array",
                        "items": {"type": "integer"},
                        "description": "要查看图片的商品ID列表（最多6个）",
                    },
                },
                "required": ["product_ids"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "compare_product_images",
            "description": (
                "以图找同款：当用户上传了图片并想找图中同款/相似商品时使用"
                "（如拍了一张别人家狗穿的衣服）。传入文字粗筛出的候选商品ID，"
                "系统会把用户图和候选商品图逐张对比外观，返回最相似的商品ID和理由。"
                "必须先经 search_products / rag_search 粗筛出候选ID再调用；"
                "返回后仍必须走 recommend_products 定稿。"
            ),
            "parameters": {
                "type": "object",
                "properties": {
                    "product_ids": {
                        "type": "array",
                        "items": {"type": "integer"},
                        "description": "文字粗筛出的候选商品ID列表（最多8个）",
                    },
                },
                "required": ["product_ids"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "visual_search",
            "description": (
                "以图找同款的第一步（视觉召回）：用户发了图片、想找商城里的同款/相似商品时调用。"
                "把你从图片里看到的特征按固定字段结构化填进来，系统会用这些特征去检索商品图特征库，"
                "返回外观最接近的商品ID。**不依赖商品名**——商城里的商品名可能与图片内容毫无关系，"
                "所以即使用文字搜不到、即使你觉得'这不像宠物用品'，也必须调用本工具。"
                "拿到结果后再用 compare_product_images 精排，最后仍必须 recommend_products 定稿。"
                "如果图片明显不是商品照（纯风景/表情包/聊天截图），把 is_product_shot 填 false。"
            ),
            "parameters": {
                "type": "object",
                "properties": {
                    "category": {"type": "string", "enum": _CARD_ENUMS["category"],
                                 "description": "图片主体属于哪一类"},
                    "colors": {"type": "array", "items": {"type": "string", "enum": _CARD_ENUMS["colors"]},
                               "description": "主色，1~3 个"},
                    "material": {"type": "string", "enum": _CARD_ENUMS["material"]},
                    "subject": {"type": "string", "enum": _CARD_ENUMS["subject"]},
                    "style": {"type": "string", "enum": _CARD_ENUMS["style"]},
                    "scene": {"type": "string", "enum": _CARD_ENUMS["scene"]},
                    "text_on_image": {"type": "string", "description": "图上清晰可见的文字，没有填 无"},
                    "is_product_shot": {"type": "boolean",
                                        "description": "这张图看起来是不是商品照；不是就填 false"
                                                       "（只影响是否做图片精排，不影响召回）"},
                },
                "required": ["category", "subject", "is_product_shot"],
            },
        },
    },
]

# 名称 → 实现。需要登录的工具通过 token 闭包注入。
def build_tool_map(token: str) -> dict:
    return {
        "search_products": search_products,
        "get_product_detail": get_product_detail,
        "get_product_reviews": get_product_reviews,
        "recommend_hot_products": recommend_hot_products,
        "recommend_products": lambda **kw: None,  # 由 agent.py 本地执行，不走 HTTP
        "get_my_orders": lambda **kw: get_my_orders(token, **kw),
        "get_order_detail": lambda order_id: get_order_detail(token, order_id),
        "add_to_cart": lambda **kw: add_to_cart(token, **kw),
        "get_cart": lambda: get_cart(token),
        "delete_cart_item": lambda cart_id: delete_cart_item(token, cart_id),
        "create_order_draft": lambda **kw: None,  # 由 agent.py 本地执行，不走 HTTP
        "get_coupon_center": lambda: get_coupon_center(token),
        "get_my_coupons": lambda: get_my_coupons(token),
        "receive_coupon": lambda coupon_id: receive_coupon(token, coupon_id),
        "list_addresses": lambda: list_addresses(token),
        "get_balance": lambda: get_balance(token),
        "get_my_pet_profile": lambda: get_my_pet_profile(token),
        "set_pet_profile": lambda **kw: set_pet_profile(token, **kw),
        "delete_pet_profile": lambda pet_id: delete_pet_profile(token, pet_id),
        "save_memory": lambda **kw: None,  # 由 agent.py 本地执行，不走 HTTP
        "forget_memory": lambda **kw: None,  # 由 agent.py 本地执行，不走 HTTP
        "rag_search": lambda **kw: None,  # 由 agent.py 本地执行（rag.py 查 Milvus）
    }
