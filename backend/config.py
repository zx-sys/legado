import os

# ================================================= #
# ************** mysql数据库 配置  ************** #
# ================================================= #
# 数据库类型 MYSQL/SQLITE3/POSTGRESQL
DATABASE_TYPE = "MYSQL"
# 数据库地址
DATABASE_HOST = "rm-bp174o8ys4r391l7h.mysql.rds.aliyuncs.com"
# 数据库端口
DATABASE_PORT = 3306
# 数据库用户名
DATABASE_USER = "hgcc168_admin"
# 数据库密码
DATABASE_PASSWORD = os.environ.get("LEGADO_DATABASE_PASSWORD", "")
# 数据库名
DATABASE_NAME = "legado"

# ================================================= #
# ************** redis 配置  ************** #
# ================================================= #

REDIS_PASSWORD = os.environ.get("LEGADO_REDIS_PASSWORD", "")
REDIS_HOST = '172.16.0.142'
REDIS_PORT = '51002'
REDIS_URL = os.environ.get(
    "LEGADO_REDIS_URL",
    f'redis://:{REDIS_PASSWORD or ""}@{REDIS_HOST}:{REDIS_PORT}',
)

# ================================================= #
# ************** 阿里云 OSS 配置  ************** #
# ================================================= #
OSS_ENDPOINT = os.environ.get("LEGADO_OSS_ENDPOINT", "https://oss-cn-hangzhou-internal.aliyuncs.com")
OSS_BUCKET = os.environ.get("LEGADO_OSS_BUCKET", "hgcc-test")
OSS_ACCESS_KEY_ID = os.environ.get("LEGADO_OSS_ACCESS_KEY_ID", "")
OSS_ACCESS_KEY_SECRET = os.environ.get("LEGADO_OSS_ACCESS_KEY_SECRET", "")
OSS_PREFIX = "CourseStandards/legado"
OSS_PUBLIC_BASE_URL = os.environ.get(
    "LEGADO_OSS_PUBLIC_BASE_URL",
    "https://hgcc-test.oss-cn-hangzhou.aliyuncs.com",
)

LEGADO_MAX_BACKUP_MB = 512
LEGADO_KEEP_LATEST_BACKUP = False

# ================================================= #
# ************** 服务器基本 配置  ************** #
# ================================================= #

#全局控制日志记录
API_LOG_ENABLE = True
API_LOG_METHODS = ['POST', 'UPDATE', 'DELETE', 'PUT']  # ['POST', 'DELETE']

IS_DEMO = False #是否演示模式（演示模式只能查看无法保存、编辑、删除、新增）
DEBUG = True #是否调试模式
ALLOWED_HOSTS = ["*"]
IS_SINGLE_TOKEN = False #是否只允许单用户单一地点登录(只有一个人在线上)(默认多地点登录),只针对后台用户生效
ALLOW_FRONTEND = True #是否关闭前端API访问
LOGIN_ERROR_RETRY_TIMES = 5 #登录错误次数限制，0表示不限制
LOGIN_ERROR_RETRY_TIMEOUT = 60 #登录错误次数过期时间，单位秒
FRONTEND_API_LIST = ['/api/app/','/api/xcx/','/api/h5/']#微服务前端接口前缀
DOMAIN_HOST = "http://127.0.0.1:9666"#控制图片上传后保存所使用到的url前缀

#自定义接口权限
CUSTOM_PERMISSION_CAHCE = True #是否启用权限缓存，增强性能
CUSTOM_PERMISSION_CAHCE_TIME = 60 * 60 #缓存时间 1 小时
CUSTOM_PERMISSION_WHITELIST = {
    ('/api/system/menu/web_router/', 'GET'),
    ('/api/system/menu_button/menu_button_permission/', 'GET'),
    ('/api/schema/lyjson/', 'GET'),
    ('/api/system/menu_field/get_models/','GET'),
    ('/api/system/dictionary/getDictionaryByParentName/','GET'),
    ('/api/system/dictionary/getAllParentNameList/','GET'),
}#前端也可配置，两者建议后端直接配置，更高效
#自定义数据权限
DATA_FILTER_CACHE = False #是否启用数据权限缓存，增强性能
DATA_FILTER_CAHCE_TIME = 60 * 60 #缓存时间 1 小时

#列权限
FIELD_PERMISSION_CACHE = False #是否开启列权限缓存

# ================================================= #
# ************** DeepSeek 正文清洗  ************** #
# ================================================= #
DEEPSEEK_API_KEY = os.environ.get("LEGADO_DEEPSEEK_API_KEY", "")
DEEPSEEK_BASE_URL = os.environ.get("LEGADO_DEEPSEEK_BASE_URL", "https://api.deepseek.com")
POLISH_MODEL = os.environ.get("LEGADO_POLISH_MODEL", "deepseek-flash")
POLISH_DAILY_BUDGET_CNY = float(os.environ.get("LEGADO_POLISH_DAILY_BUDGET_CNY", "2"))
POLISH_BOOK_BUDGET_CNY = float(os.environ.get("LEGADO_POLISH_BOOK_BUDGET_CNY", "0"))
POLISH_HOLIDAYS = tuple(
    x.strip() for x in os.environ.get("LEGADO_POLISH_HOLIDAYS", "").split(",") if x.strip()
)
POLISH_HOLIDAY_URL = os.environ.get(
    "LEGADO_POLISH_HOLIDAY_URL",
    "https://cdn.jsdelivr.net/gh/NateScarlet/holiday-cn@master/{year}.json",
)
POLISH_PROFILE_LEARNING_ENABLED = (
    os.environ.get("LEGADO_POLISH_PROFILE_LEARNING", "1") == "1"
)
POLISH_PROFILE_SAMPLE_LIMIT = int(
    os.environ.get("LEGADO_POLISH_PROFILE_SAMPLE_LIMIT", "20")
)
POLISH_PROFILE_SAMPLE_CHARS = int(
    os.environ.get("LEGADO_POLISH_PROFILE_SAMPLE_CHARS", "4000")
)
POLISH_PROFILE_SAMPLE_TTL_DAYS = int(
    os.environ.get("LEGADO_POLISH_PROFILE_SAMPLE_TTL_DAYS", "30")
)