"""配置：从环境变量或本地 .env 读取，无需额外依赖。"""
import os
from pathlib import Path

# ponytail: python-dotenv 不是必需的，3 行解析 .env 足够
_env_file = Path(__file__).parent / ".env"
if _env_file.exists():
    for line in _env_file.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            os.environ.setdefault(k.strip(), v.strip())

DEEPSEEK_API_KEY = os.environ.get("DEEPSEEK_API_KEY", "")
DEEPSEEK_BASE_URL = os.environ.get("DEEPSEEK_BASE_URL", "https://api.deepseek.com")
LLM_MODEL = os.environ.get("LLM_MODEL", "deepseek-flash")  # V4.1 Flash，原生多模态视觉（docs/ai-vision-v1.md）
VISION_MAX_IMAGE_BYTES = int(os.environ.get("VISION_MAX_IMAGE_BYTES", 2 * 1024 * 1024))  # base64 上限
MALL_API_BASE = os.environ.get("MALL_API_BASE", "http://localhost:8080/api")

# 多轮对话保留的历史消息条数（节省 token）
MAX_HISTORY = 10
# Agent 单次任务最多调用工具的轮数（防止死循环烧钱）
MAX_TOOL_ROUNDS = 5

# 记忆层（L1 会话 + L2 用户长期记忆）落地文件，docs/ai-memory-v1.md
MEMORY_FILE = os.environ.get("MEMORY_FILE", str(Path(__file__).parent / "data" / "memory.json"))
MAX_FACTS = 20          # 单个用户长期记忆条数上限，超出丢最旧
MAX_SESSIONS = 200      # 保留的会话上限，超出丢最旧
SESSION_TITLE_LEN = 16  # 会话标题长度上限（从前三个用户问题摘要提取），超出截断

# Redis：部署在 192.168.100.129 虚拟机的 Docker 容器（见 docker/redis/docker-compose.yml）
# 当前仅用于后续「AI 对话限流 / 用量统计」，L1/L2 记忆仍走本地 JSON，不改动存储后端。
REDIS_HOST = os.environ.get("REDIS_HOST", "")
REDIS_PORT = int(os.environ.get("REDIS_PORT", "6379"))
REDIS_PASSWORD = os.environ.get("REDIS_PASSWORD", "")
REDIS_DB = int(os.environ.get("REDIS_DB", "0"))
REDIS_PREFIX = os.environ.get("REDIS_PREFIX", "petmall:ai:")

# 记忆层 Redis 存储的 TTL（docs/ai-memory-v1.md §11）
MEMORY_TTL_SESSION = int(os.environ.get("MEMORY_TTL_SESSION", 7 * 24 * 3600))   # 会话 7 天，对话时续期
# 注意：MEMORY_TTL_FACTS 从 2026-12-09 起是"Redis 缓存 TTL"，不是数据寿命。
# 永久数据落 Milvus（petmall_user_facts），缓存过期后从 Milvus 回灌重建。
MEMORY_TTL_FACTS = int(os.environ.get("MEMORY_TTL_FACTS", 30 * 24 * 3600))
MEMORY_TTL_TOMBSTONE = int(os.environ.get("MEMORY_TTL_TOMBSTONE", 60 * 24 * 3600))  # 墓碑 60 天（>缓存 30 天）
MEMORY_KEY_PREFIX = REDIS_PREFIX + "mem:"
MEMORY_FACTS_COLLECTION = os.environ.get("MEMORY_FACTS_COLLECTION", "petmall_user_facts")

# RAG（docs/rag-v1.md）：硅基流动免费 embedding + Milvus 向量检索
# 用 OpenAI 兼容接口，原 DashScope 因免费额度耗尽弃用（bge-m3 免费且同为 1024 维）
DASHSCOPE_EMBED_KEY = os.environ.get("DASHSCOPE_EMBED_KEY", "")  # 保留旧变量名兼容部署脚本
DASHSCOPE_EMBED_BASE = os.environ.get("DASHSCOPE_EMBED_BASE", "https://api.siliconflow.cn/v1")
EMBED_MODEL = os.environ.get("EMBED_MODEL", "BAAI/bge-m3")
EMBED_DIM = int(os.environ.get("EMBED_DIM", "1024"))
MILVUS_HOST = os.environ.get("MILVUS_HOST", "milvus-standalone")
MILVUS_PORT = int(os.environ.get("MILVUS_PORT", "19530"))
RAG_COLLECTION = os.environ.get("RAG_COLLECTION", "petmall_rag_v1")

# 全量重建间隔（小时）。增量索引已由 RocketMQ 事件驱动（docs/rag-event-index-v1.md），
# 全量重建退居「兜底」角色——只用来补漏掉的事件，所以从 6 小时降到 24 小时。
RAG_FULL_REBUILD_HOURS = float(os.environ.get("RAG_FULL_REBUILD_HOURS", "24"))
# 后端调 /api/rag/index 的共享密钥。为空时该接口只放行内网来源（本地开发直连场景）
RAG_INDEX_TOKEN = os.environ.get("RAG_INDEX_TOKEN", "")

# 每个身份（登录用户 / 未登录 IP）每天允许的对话轮数
AI_RATE_LIMIT_DAILY = int(os.environ.get("AI_RATE_LIMIT_DAILY", "50"))
