# LBS 附近 5km 领券系统 · 实现方案

> 目标：**本地可运行 + 一天内能交 + 讲得清楚**（这份就是当时的完整设计稿）。
> 主线只有一条：**定位 → 看附近券 → 领券 → 后台改绑定 → 前端刷新生效**。

---

## 0. 已对齐的决策（先看这节）

| 决策点 | 结论 | 说明 |
|---|---|---|
| 后端技术栈 | **Spring Boot 3 + Spring Data JPA** | 面试主流，原生 SQL 好嵌 |
| 数据库 | **MySQL 8，Docker Compose 起** | 真索引、真事务，「防超卖」能演 |
| 前端 | **Vue 3（本地 CDN 文件）+ 手写 CSS** | 零构建、响应式，交互状态好写 |
| 页面形态 | **高德地图 + 商家聚合列表**（仿点评/美团） | 上方地图看位置与商家，下方按距离推荐 |
| 列表维度 | **按商家聚合**（一店一卡，卡内挂券） | 贴合真实产品；一券多店各出现一次 |
| 本轮重点 | **完整跑通的业务闭环 + 每一步都有反馈** | 演示要一气呵成，不追求算法炫技 |
| 本轮范围 | **最小闭环，其余明确不做** | 见 §14，砍掉的东西都写清楚了 |

---

## 1. 需求拆解

| 模块 | 要求 | 本质 |
|---|---|---|
| C 端 | 消费者按自身位置看到附近 5km 可领取的券 | 地理范围查询 + 券业务过滤 |
| B 端 | 优惠券管理，包含**可用门店**和**可用商品** | 两套多对多关系 |
| 匹配规则 | 5km 靠「券关联的可用门店坐标」判断 | 券 → 门店 → 距离 → 去重取最近 |

**关键理解**：一张券可挂 N 家门店，用户附近命中**任意一家**就要能看到。列表按商家聚合，所以「同一张券出现在多家店的卡片里」是**预期行为**，不是数据重复 —— 面试官最爱问这个。

---

## 2. 架构

```mermaid
flowchart LR
    A[消费者 H5<br/>定位/列表/领券] --> B[Spring Boot 3]
    C[管理后台<br/>券/门店/商品] --> B
    B --> D[(MySQL 8)]
```

单服务单库，静态页由 Spring Boot 托管，`http://localhost:8080` 一把梭。

---

## 3. 数据模型

### 3.1 ER

```mermaid
erDiagram
    STORE ||--o{ COUPON_STORE : "可用门店"
    COUPON ||--o{ COUPON_STORE : ""
    COUPON ||--o{ COUPON_PRODUCT : "可用商品"
    PRODUCT ||--o{ COUPON_PRODUCT : ""
    COUPON ||--o{ USER_COUPON : "领取记录"
```

### 3.2 DDL（MySQL 8）

```sql
CREATE TABLE store (
  id         BIGINT PRIMARY KEY AUTO_INCREMENT,
  name       VARCHAR(64)  NOT NULL,
  address    VARCHAR(255) NOT NULL,
  city       VARCHAR(32)  NOT NULL,
  category   VARCHAR(32)  NOT NULL DEFAULT '其他' COMMENT '快餐/咖啡/火锅',
  rating     DECIMAL(2,1) NOT NULL DEFAULT 4.5 COMMENT '展示用评分',
  lat        DECIMAL(10,7) NOT NULL COMMENT 'WGS-84 纬度',
  lng        DECIMAL(10,7) NOT NULL COMMENT 'WGS-84 经度',
  status     TINYINT NOT NULL DEFAULT 1 COMMENT '1=营业 0=停业',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_store_lat_lng (lat, lng),
  KEY idx_store_category (category)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE coupon (
  id               BIGINT PRIMARY KEY AUTO_INCREMENT,
  title            VARCHAR(64) NOT NULL,
  type             VARCHAR(16) NOT NULL COMMENT 'CASH=满减 DISCOUNT=折扣',
  threshold_amount DECIMAL(10,2) NOT NULL DEFAULT 0,
  discount_amount  DECIMAL(10,2) NULL,
  discount_rate    DECIMAL(4,2)  NULL COMMENT '0.85 = 85折',
  total_stock      INT NOT NULL,
  remaining_stock  INT NOT NULL,
  claim_start_at   DATETIME NOT NULL,
  claim_end_at     DATETIME NOT NULL,
  valid_from       DATE NOT NULL,
  valid_to         DATE NOT NULL,
  status           VARCHAR(16) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/ONLINE/OFFLINE',
  description      VARCHAR(255),
  created_at       DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_coupon_status (status, remaining_stock)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE product (
  id        BIGINT PRIMARY KEY AUTO_INCREMENT,
  name      VARCHAR(128) NOT NULL,
  price     DECIMAL(10,2) NOT NULL,
  category  VARCHAR(32),
  status    TINYINT NOT NULL DEFAULT 1
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE coupon_store (          -- 券 × 可用门店
  coupon_id BIGINT NOT NULL,
  store_id  BIGINT NOT NULL,
  PRIMARY KEY (coupon_id, store_id),
  KEY idx_cs_store (store_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE coupon_product (        -- 券 × 可用商品
  coupon_id  BIGINT NOT NULL,
  product_id BIGINT NOT NULL,
  PRIMARY KEY (coupon_id, product_id),
  KEY idx_cp_product (product_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE user_coupon (
  id         BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id    VARCHAR(64) NOT NULL,
  coupon_id  BIGINT NOT NULL,
  store_id   BIGINT NULL COMMENT '领取时最近可用门店，仅记录',
  status     VARCHAR(16) NOT NULL DEFAULT 'UNUSED',
  claimed_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_user_coupon (user_id, coupon_id),   -- 每人限领 1 张
  KEY idx_uc_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

说明：
- 用户体系：题面没要求登录。H5 首次访问生成 `uid` 存 `localStorage`，请求头 `X-User-Id` 带上，够演示「限领」。管理端不做鉴权。
- 「门店 + 商品」是 **AND** 关系：门店决定在哪能用，商品决定买什么能用。真实场景还需 `store_product` 校验门店有没有货，本 demo 不做。

---

## 4. 核心：5km 附近券查询

### 4.1 为什么不能全表算距离

```sql
-- ❌ 函数作用在列上，索引失效，全表扫 + 每行三角函数
WHERE ST_Distance_Sphere(POINT(lng, lat), POINT(?, ?)) <= 5000
```

正确姿势是**两段式**：先用能走索引的矩形粗筛，再对少量候选做球面精算。

### 4.2 第一步：bbox 粗筛（Java 侧算边界）

1° 纬度 ≈ 110574 m（取**最小**每度米数，保证 bbox 只会偏大）；1° 经度 ≈ 110574 × cos(纬度) m。

```java
double M_PER_DEG = 110574.0;   // 取最小值，bbox 宁大勿小
double dLat = radius / M_PER_DEG;
double dLng = radius / (M_PER_DEG * Math.cos(Math.toRadians(lat)));
double minLat = clamp(lat - dLat, -90, 90);
double maxLat = clamp(lat + dLat, -90, 90);
double minLng = clamp(lng - dLng, -180, 180);
double maxLng = clamp(lng + dLng, -180, 180);
```

坑：
- `cos(lat)` 高纬趋 0 → 经度跨度爆炸，必须 clamp 到 ±180。
- bbox 对角线是 `1.414 × radius`，**四角会超距**，必须第二步精算，不能只靠矩形。
- **除数必须取 110574**：111320 是低纬均值，比广州（23°N）的真实纬长（≈110.7km）大 0.56%，会让 `dLat` 偏小，4.995km 的边界门店被粗筛掉、精算都轮不到。bbox 偏大只多算两行，偏小就是漏数据。
- 跨 180° 经线不支持，写进「不做」清单。

### 4.3 第二步：Haversine 精算 → 附近门店（**商家维度**）

列表按商家聚合后，查询拆成**两段**：先取附近门店，再批量取这些门店的可领券。比一条巨型 SQL 好读，性能也够（门店少、`IN` 走主键）。

**第一段：附近门店（带距离）**

```sql
WITH bbox AS (
  SELECT s.id, s.name, s.address, s.category, s.rating, s.lat, s.lng,
         6371000 * 2 * ASIN(SQRT(
           POW(SIN(RADIANS(s.lat - :lat) / 2), 2) +
           COS(RADIANS(:lat)) * COS(RADIANS(s.lat)) *
           POW(SIN(RADIANS(s.lng - :lng) / 2), 2)
         )) AS distance_m
  FROM store s
  WHERE s.status = 1
    AND s.lat BETWEEN :minLat AND :maxLat
    AND s.lng BETWEEN :minLng AND :maxLng
)
SELECT * FROM bbox
WHERE distance_m <= :radius
ORDER BY distance_m ASC
LIMIT 50;
```

**第二段：这些门店的可领券**

```sql
SELECT cs.store_id, c.id, c.title, c.type, c.threshold_amount,
       c.discount_amount, c.discount_rate, c.remaining_stock, c.valid_from, c.valid_to
FROM coupon_store cs
JOIN coupon c ON c.id = cs.coupon_id
WHERE cs.store_id IN (:storeIds)
  AND c.status = 'ONLINE'
  AND c.remaining_stock > 0
  AND NOW() BETWEEN c.claim_start_at AND c.claim_end_at
ORDER BY cs.store_id, c.id;
```

Java 侧按 `store_id` 分组挂到门店对象上；已领取标记再查一次 `user_coupon` 内存打标。

要点：
- **为什么不再用窗口函数**：列表按商家展示，一券多店本来就该在每家店各出现一次，不需要按券去重。这是本轮**有意**放弃「券级最近门店」的地方。
- 第一段 `ORDER BY distance_m` 天然就是「从近到远」；`LIMIT 50` 防极端情况。
- 两段之间只有一次 `IN` 查询，门店数在一屏内通常 ≤ 20，可以接受。
- 券详情页仍用「券 + 可用门店（带距离）」的老逻辑，不受影响。
- 数据量大时：第二段改成滚动懒加载；再大迁 Redis GEO / ES。本轮不做。

### 4.4 索引

| 表 | 索引 | 用途 |
|---|---|---|
| store | `(lat, lng)` + `(category)` | bbox 范围扫描 + 分类筛选 |
| coupon_store | PK `(coupon_id, store_id)` + `(store_id)` | 双向查询 |
| coupon | `(status, remaining_stock)` | 业务过滤 |
| user_coupon | `(user_id, coupon_id)` 唯一 | 防重 + 回查 |

---

## 5. 接口

统一返回 `{ "code": 0, "message": "ok", "data": ... }`；错误码 `4001 已领取 / 4002 已抢光 / 4003 已下架 / 4004 不在领取时间 / 404 不存在`。

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/stores/nearby?lat=&lng=&radius=5000&category=` | 附近营业门店（地图 marker 数据源），带距离 |
| GET | `/api/coupons/nearby?lat=&lng=&radius=5000&category=&sort=distance` | **商家聚合**：门店 + 本店可领券 + 可用商品 |
| GET | `/api/coupons/{id}` | 券详情：可用门店（带距离）+ 可用商品 |
| POST | `/api/coupons/{id}/claim` | 领券，头带 `X-User-Id` |
| GET | `/api/admin/coupons?keyword=&status=` | 券列表（含门店数/商品数/库存） |
| POST | `/api/admin/coupons` | 新建券 |
| PUT | `/api/admin/coupons/{id}` | 编辑（上下架、补库存） |
| PUT | `/api/admin/coupons/{id}/stores` | 整体覆盖可用门店 ID 列表 |
| PUT | `/api/admin/coupons/{id}/products` | 整体覆盖可用商品 ID 列表 |
| GET/POST/PUT | `/api/admin/stores` | 门店增改（含坐标） |
| GET | `/api/admin/products` | 商品列表 |

`nearby` 返回**商家数组**（按距离升序）：

```json
{
  "code": 0,
  "data": [
    {
      "store": { "id": 2, "name": "珠江新城店", "category": "快餐",
                 "rating": 4.7, "lat": 23.1195, "lng": 113.3200 },
      "distanceMeters": 1511,
      "walkMinutes": 19,
      "coupons": [
        { "id": 1, "title": "满100减30", "type": "CASH",
          "thresholdAmount": 100, "discountAmount": 30,
          "discountRate": null, "remainingStock": 998, "claimed": false }
      ],
      "products": [
        { "id": 11, "name": "招牌炸鸡桶", "price": 39.9 },
        { "id": 12, "name": "香辣鸡腿堡", "price": 18.0 }
      ]
    }
  ]
}
```

> - `walkMinutes = ceil(distanceMeters / 80)`（步行按 80m/min），前端显示「步行 19 分钟」
> - `products` 取该店可领券关联的可用商品，最多 2 个，用于卡片下方展示
> - `discountRate` 只有 `DISCOUNT` 券有值（`0.85` = 85 折），前端按 `type` 二选一取值，否则 9 折券会显示 `undefined`
> - `store.lat/lng` 直接给高德画 marker（记得先做 WGS-84 → GCJ-02 转换）

绑定关系用「整体覆盖」而非逐条增删：前端多选框提交数组，后端事务内 `delete + batch insert`，简单可靠。

---

## 6. 领券：并发、幂等、限领

```java
@Transactional(rollbackFor = Exception.class)
public void claim(String userId, long couponId) {
    Coupon c = couponRepo.findById(couponId).orElseThrow(() -> new BizException(404, "券不存在"));
    if (!"ONLINE".equals(c.getStatus()))  throw new BizException(4003, "券已下架");
    if (now不在领取时间窗)                  throw new BizException(4004, "不在领取时间");
    if (c.getRemainingStock() <= 0)       throw new BizException(4002, "已抢光");

    // ① 原子扣库存，防超卖；业务条件也要进 WHERE（否则中途下架/过期的券照样被领走）
    // UPDATE coupon SET remaining_stock = remaining_stock - 1
    //  WHERE id = ? AND remaining_stock > 0
    //    AND status = 'ONLINE'
    //    AND NOW() BETWEEN claim_start_at AND claim_end_at
    // affected = 0 时再查一次，区分 4002 已抢光 / 4003 已下架 / 4004 不在时间
    if (couponRepo.decreaseStock(couponId) == 0) throw failedReason(couponId);

    // ② 插领取记录，唯一索引兜底防重复领取；冲突抛异常 → 整个事务回滚（库存自动恢复）
    //    nearestStoreId 来自 claim 请求带的 lat/lng，不传就存 null，不要凭空造
    userCouponRepo.save(new UserCoupon(userId, couponId, nearestStoreId));
}
```

两个**错误写法**（面试官爱问，文档里标出来）：
- ❌ `if (count(userId, couponId) > 0) throw 已领取;` —— 两个并发请求都能查到 0 条。
- ❌ try-catch 吃掉唯一键异常后继续用同一事务 —— session 可能已不可用。

正确做法：**数据库唯一索引做最终防线**，在 claim 内 `saveAndFlush` 局部捕获，**只有约束名包含 `uk_user_coupon` 时才映射 4001**，其余约束冲突走 5000 —— 否则后台批量绑门店时插了重复 `store_id`，会被误报成「已领取」。库存靠 `UPDATE` 的 affected rows 判断。

---

## 7. C 端 H5（Vue 3 + 高德地图）

### 7.1 形态与文件

```
src/main/resources/static/
├── index.html            # 消费者页
├── admin.html            # 管理页
├── js/vue.global.prod.js # Vue 3 运行时（本地文件）
├── js/amap-loader.js     # 高德 JS API 动态加载 + 失败回退
├── js/coord.js           # WGS-84 → GCJ-02 坐标转换
├── js/app.js
└── css/common.css
```

- `Vue.createApp({ template: '#tpl', data, computed, methods, mounted })` —— **`template` 字段不能省**：模板在 `x-template` 里时 `#app` 是空的，Vue 会拿空 innerHTML 当模板，prod 版**一声不响地白屏**
- in-DOM 模板不写自闭合标签、props 用 kebab-case、首屏加 `[v-cloak]{display:none}`
- **高德 JS API 必须联网加载**；加载失败直接隐藏地图容器、列表占满屏（已确认不要雷达图兜底）

### 7.2 页面结构

```
┌──────────────────────────────┐
│ 📍 广州塔 · 5km 内       [切换] │
├──────────────────────────────┤
│                              │
│   高德地图（40vh，圆角）        │
│   · 5km 蓝色虚线圈            │
│   · 我的位置蓝点（扩散动画）    │
│   · 商家 marker（带券数徽标）  │
│                              │
├──────────────────────────────┤
│ [1km][3km][5km]        [距离▾] │
│ [全部][快餐][咖啡][火锅]       │
├──────────────────────────────┤
│ 珠江新城店   ★4.7             │
│ 快餐 · 步行 19 分钟 · 1.5km    │
│ ┌ 满100减30 ┐ ┌ 9折 ┐ [领取]  │
│ · 招牌炸鸡桶 ¥39.9 · 香辣鸡腿堡 ¥18 │
├──────────────────────────────┤
│ ...（按距离升序）              │
└──────────────────────────────┘
```

### 7.3 定位流程（含降级，必做）

```
进入页面
  ├─ navigator.geolocation.getCurrentPosition()
  │     ├─ 成功 → 用真实坐标
  │     └─ 拒绝/超时/不支持 → 预设点选择器
  └─ 预设点（广州）：广州塔(23.1065,113.3245) / 珠江新城(23.1195,113.3200) / 北京路(23.1250,113.2640)
```

- `localhost` 属于安全上下文，`geolocation` 可用
- 顶部常驻定位条：「📍 广州塔（真实定位）」/「广州塔（模拟）」+「重新定位」
- 真实定位为主路径；种子数据按**广州**布点，开发者本机打开即可命中
- 浏览器返回 **WGS-84**，高德要 **GCJ-02**，上地图前必须转换（见 7.4），否则在广州会偏几百米

### 7.4 高德接入

1. 开放平台注册 → 创建应用「Web端(JS API)」→ 拿 **Key** 和**安全密钥**
2. 页面先设安全密钥，再引脚本（顺序不能反）：

```html
<script>
  window._AMapSecurityConfig = { securityJsCode: '你的安全密钥' };
</script>
<script src="https://webapi.amap.com/maps?v=2.0&key=你的Key&plugin=AMap.Scale,AMap.ToolBar"></script>
```

3. 初始化：`new AMap.Map('map', { zoom: 13, center: gcjCenter })`
4. 5km 圈：`new AMap.Circle({ center: gcj, radius: 5000, strokeDasharray: [8,8], fillColor: '#3B82F6', fillOpacity: 0.08 })`
5. 我的位置：`AMap.CircleMarker` 蓝点 + CSS 扩散动画
6. 商家 marker：`AMap.Marker({ content: '<div class="pin">券</div>' })`

**坐标转换（必写，约 20 行）**：

```js
const PI = Math.PI, A = 6378245.0, EE = 0.00669342162296594323;
function wgs84ToGcj02(lng, lat) {
  if (lng < 73.66 || lng > 135.05 || lat < 3.86 || lat > 53.55) return [lng, lat]; // 国外不转
  let dLat = transformLat(lng - 105.0, lat - 35.0);
  let dLng = transformLng(lng - 105.0, lat - 35.0);
  const radLat = lat / 180.0 * PI;
  let magic = Math.sin(radLat);
  magic = 1 - EE * magic * magic;
  const sqrtMagic = Math.sqrt(magic);
  dLat = (dLat * 180.0) / ((A * (1 - EE)) / (magic * sqrtMagic) * PI);
  dLng = (dLng * 180.0) / (A / sqrtMagic * Math.cos(radLat) * PI);
  return [lng + dLng, lat + dLat];   // 返回 [lng, lat]
}
```

> `transformLat` / `transformLng` 是标准偏移函数，照抄即可。**只转展示坐标，不进数据库** —— 库里统一存 WGS-84，高德只吃 GCJ-02。

### 7.5 地图与列表联动

- 点击 marker → 对应商家卡片加高亮类 + `scrollIntoView({ behavior: 'smooth' })`
- 列表滚动 → `IntersectionObserver` 观察卡片，滚到哪张就高亮那个 marker（可选，做轻一点）
- 切距离筛选（1/3/5km）→ 重拉接口、重画 marker 与列表
- 切分类 → 前端过滤 marker 和列表，不重拉（数据量小）
- 地图始终以「我的位置」为中心，不来回跳

### 7.6 商家列表卡片

- 抬头：店名 + 分类 + ★评分
- 副行：「步行 19 分钟 · 1.5km」（步行 = `ceil(米数 / 80)`）
- 券行：券标签（满100减30 / 9折）+ 领取按钮三态
- 商品行：可用商品最多 2 个（名称 + 价格），没有就隐藏
- 排序：默认距离升序；「距离▾」可切「券数多」
- 入场动画：

```css
.store-card{animation:rise .45s cubic-bezier(.22,1,.36,1) both;
            animation-delay:calc(var(--i) * 60ms)}
@keyframes rise{from{opacity:0;transform:translateY(14px)}to{opacity:1;transform:none}}
```

### 7.7 状态与降级

```js
data: {
  phase: 'LOCATING',   // LOCATING → READY | EMPTY | DENIED
  loading: false,      // 切筛选时的骨架
  position: null,      // { lat, lng, label, real: true }
  stores: [],          // 商家数组（含 coupons / products）
  claiming: {},        // couponId → true，按钮转圈
  mapOk: true,         // 高德加载失败 → false
  filters: { radius: 5000, category: 'ALL', sort: 'distance' },
  toast: null,
}
```

- **地图加载失败**：`mapOk = false` → 隐藏地图容器，列表占满屏，顶部黄条「地图加载失败，已切换列表模式」，绝不白屏
- **定位失败**：`phase = DENIED` → 弹预设点
- **5km 内无券**：`phase = EMPTY` → 空状态 + 切点按钮
- **切定位/切筛选**：`loading = true` → 骨架屏 → 数据回来再渲染
- 领券成功或 `4001` 都把按钮置灰；Toast 2s 消失，新 Toast 之前先 `clearTimeout`

（不做「我的券」tab、不做核销、不做雷达图兜底，见 §14。）

---

## 8. 管理后台（单页 `admin.html`）

原生表格 + `fetch` + 一个弹窗：

1. 券列表：标题、类型、面额、库存（已领/总数）、状态、门店数、商品数、操作
2. 新建/编辑弹窗：基本信息 + 领取时间窗 + 可用门店多选（按城市筛选、显示坐标）+ 可用商品多选
3. 门店管理：列表 + 新增/编辑（店名、分类、评分、经纬度；可点「用我的当前位置」）
4. 上下架开关、补库存

---

## 9. 本地运行

```bash
docker compose up -d            # mysql:8.0，端口 3306，库 lbs_demo
./mvnw spring-boot:run          # 首次自动执行 schema.sql + data.sql
# 浏览器打开
http://localhost:8080/          # 消费者 H5
http://localhost:8080/admin.html # 管理后台
```

`schema.sql` + `data.sql` 放 `src/main/resources/`，`spring.sql.init.mode=always`，保证换台电脑一键复现。另有两个**必须做**的配套：

- **幂等**：`schema.sql` 首行按依赖倒序 `DROP TABLE IF EXISTS user_coupon, coupon_store, coupon_product, coupon, store, product;`。`always` 是每次启动都执行，不写这句第二次启动就报 `Table 'store' already exists`，启动直接失败
- **时区**：mysql:8 镜像默认 UTC，Java 侧是 +08，SQL 的 `NOW()` 与 `claim_start_at` 差 8 小时 → 演示时券的时间窗全错。compose 里加 `TZ: Asia/Shanghai` 并给 mysqld 传 `--default-time-zone=+08:00`，**全链路只认一个时区**

面试官若没有 Docker，再临时降级（这是兜底，不是主路径）。

---

## 10. 种子数据 = 验收用例

预设定位点：**广州塔 (23.1065, 113.3245)**（开发者本人所在地，真机打开即可命中）。23°N 附近：1° 纬度 ≈ 111.2 km（代码里 bbox 用保守的 110.574 km），1° 经度 ≈ 102.3 km。

| 门店 | 坐标 | 距广州塔 | 关联券 | 预期 |
|---|---|---|---|---|
| 广州塔店 | 23.1065, 113.3245 | 0 km | 券1 满100减30 | ✅ 可见，0m |
| 客村店 | 23.0960, 113.3190 | ≈1.3 km | 券1 | ✅ 可见 |
| 珠江新城店 | 23.1195, 113.3200 | ≈1.5 km | 券1 | ✅ 可见 |
| 琶洲店 | 23.1030, 113.3700 | ≈4.7 km | 券1 | ✅ 可见，最近门店仍取 0m 那家 |
| 北京路店 | 23.1250, 113.2640 | ≈6.5 km | 券2 全场9折 | ❌ 超 5km 不可见 |
| 棠下店 | 23.1508, 113.3245 | ≈4.9 km | 券5 满50减10 | ✅ 可见，≈4900m |
| 车陂店 | 23.1526, 113.3245 | ≈5.1 km | 券5 | ❌ 边界外不可见 |
| 深圳世界之窗店 | 22.5410, 113.9730 | ≈91.5 km | 券3 深圳专用 | ❌ 不可见 |

> 8 家门店带分类（快餐/咖啡/火锅/甜品/茶饮），顶部分类 chips 直接按 `category` 过滤；`rating` 只用于展示。

额外用例：
- 券4 库存 0 → 不出现
- 券6 已下架 → 不出现
- 券7 领取时间未开始 → 不出现
- 同一用户对券1 重复领取 → `4001`
- 并发 50 请求抢库存 10 的券 → 恰好 10 条成功，库存归零
- 管理端解绑券1 的全部门店 → H5 刷新后券1 消失
- 管理端给券2 绑上广州塔店 → H5 出现券2（0m）
- **切到「北京路」预设点** → 券1 消失（最近门店 6.5km 超界）、券2 出现（0m），验证「位置一变、结果跟着变」

### 10.1 数据扩充：真实门店 + 合成商品/券

**门店来源**：用 [GaoDe-poi-crawler](https://github.com/zdbpython/GaoDe-poi-crawler) 采集高德真实 POI。

| 能力 | 对我们意味着什么 |
|---|---|
| 四叉树递归拆分 | 突破高德单次 200 条返回上限，5km 内餐饮能捞干净 |
| 多 Key 轮询 | 免费额度不够时换 Key 继续 |
| GCJ02 / WGS84 / BD09 转换 | 直接导出 WGS84，省掉自己写逆转换 |
| CSV 导出 + 去重 | 直接喂给生成脚本 |

采集步骤：
1. 高德开放平台再建一个 **「Web服务」** Key（和前端 JS API 那个**不是同一个**）
2. `pip install requests pandas openpyxl`
3. `python main.py` → 选「广东 / 广州 / 各区」→ POI 类型勾 `050000 餐饮服务` → **坐标选 WGS84** → 导出 `poi.csv`
4. 目标 300~500 家，优先广州塔 5km 内

字段映射：

| poi.csv | store 表 | 说明 |
|---|---|---|
| name | name | 店名 |
| address | address | 地址 |
| type | category | 按下文规则映射 |
| lng / lat | lng / lat | 已是 WGS-84，直接入 |
| — | rating | 随机 4.0~4.9，仅展示 |
| — | city | 固定「广州」 |

分类映射：`中餐厅→正餐`、`快餐→快餐`、`咖啡厅→咖啡`、`火锅→火锅`、`茶艺馆→茶饮`，其余 `其他`。

**商品与券**：`tools/gen_seed.py` 合成

```python
DISHES = {
  "快餐": [("香辣鸡腿堡", 18), ("炸鸡桶", 39.9), ("薯条", 9)],
  "咖啡": [("拿铁", 26), ("美式", 22), ("杨枝甘露", 24)],
  "正餐": [("酸菜鱼", 58), ("毛血旺", 48), ("白切鸡", 45)],
  "火锅": [("肥牛卷", 38), ("虾滑", 32), ("毛肚", 28)],
}
COUPONS = [("满100减30", 100, 30, None), ("满50减10", 50, 10, None), ("全场9折", 0, None, 0.9)]
# 每家：随机 2~4 个商品、1~2 张券；每张券随机挂 1~3 家同区门店 → 制造「一券多店」
```

**三条纪律**（踩了会让验收用例失效）：

1. **边界用例保护区**：随机门店要**避开距广州塔 4.5~5.5km 的环带**，把 4.9km / 5.1km 留给手工的棠下店、车陂店。否则随机数据一铺，边界测试直接废掉
2. **坐标只认一种**：库里统一 WGS-84。采集时选 WGS84 导出；若拿到 GCJ-02，先用 §7.4 的 `gcj02_to_wgs84()` 转一次再入库
3. **每张券至少挂 2 家店**：否则「一券多店」这个核心演示点没有数据可演

生成后验证：`curl "/api/coupons/nearby?lat=23.1065&lng=113.3245"`，5km 内应有几十家店，第一页按距离升序，第一家是广州塔店（0m）。

---

## 11. 时间计划（次日提交）

| 时段 | 事项 | 产出 |
|---|---|---|
| 第 1 小时 | 建工程、DDL、跑 POI 采集 + `gen_seed.py`、`/api/admin/stores` | 库里有 300 家真实门店 |
| 第 2 小时 | 附近券查询 + 领券接口 | 最难先啃 |
| 第 3 小时 | 管理端接口 + `admin.html` | B 端能操作 |
| 第 4 小时 | H5 骨架 + 定位降级 + 商家列表 + 领券三态 | 能演示 |
| 第 5 小时 | 高德接入 + WGS84→GCJ02 + marker 联动 | 像截图 |
| 第 6 小时 | 分类/距离筛选 + 入场动画打磨 | 体验感拉满 |
| 第 7 小时 | 按 §10 逐条过用例、录屏 | 可交付 |
| 次日上午 | README（三行启动）、自查、提交 | 交卷 |

---

## 12. 演示动线（一条线点到底）

1. 打开 H5（人在广州，真实定位直接命中广州塔一带）→ 地图上出现 5km 虚线圈 + 商家 marker，下方列表按距离从近到远，第一家是广州塔店（0m）
2. 领券1 → 成功 toast；再点一次 → 「已领取」
3. 打开后台，把券2 的可用门店改成「广州塔店」→ 回 H5 刷新 → 券2 出现（0m）
4. 后台把券1 下架 → H5 刷新 → 券1 消失
5. 打开后台给券5 补库存 → 说明库存字段在哪、为什么原子扣减
6. 顶部切到「北京路」预设点 → 券1 消失（最近门店 6.5km 超界）、券2 出现（0m），一条线证明「位置决定结果」

---

## 13. 面试追问预案

| 问题 | 答法 |
|---|---|
| 为什么不用 Redis GEO / ES？ | 门店量级小且低频变更，MySQL 索引够用；Redis GEO 有一致性成本。量上来再迁 `GEOSEARCH`，SQL 可平移。 |
| 一券多店怎么展示？ | 按商家聚合：每家可用门店各出现一次，各带自己的距离；若按券展示则取 `MIN(distance)`。两种都能讲出取舍。 |
| 为什么先 bbox 再精算？ | 距离函数作用在列上索引失效；矩形能走 `(lat,lng)`，四角误差由 Haversine 兜住。 |
| 怎么防超卖？ | `UPDATE ... WHERE remaining_stock > 0` 原子扣减，affected=0 即失败，不依赖「先查再减」。 |
| 怎么防重复领？ | 唯一索引 `(user_id, coupon_id)` 兜底，应用层不做「先查再插」。 |
| 坐标存 POINT 还是两列？ | 分列更简单，且绕开 MySQL SRID 4326 的轴序坑（4326 轴序是 lat,lng，与 `POINT(lng,lat)` 写法冲突）。 |
| 门店搬迁/停业？ | `status` 过滤 + 坐标即时读库；高频访问加短 TTL 缓存 + 管理端变更失效。 |
| 券的门店和商品冲突？ | AND 约束；真实系统加 `store_product` 校验门店有货。 |
| 为什么不用「先查再插」判重？ | 并发下都查到 0 条，唯一索引才是硬约束。 |
| 前端为什么不用 Vite / React？ | 静态页由 Spring Boot 直接托管，Vue 3 本地文件零构建即可；React 工程更重，次日交付不划算。 |
| 高德地图怎么接？为什么必须做坐标转换？ | 浏览器返回 WGS-84，高德用 GCJ-02，不转在广州会偏几百米；**只转展示坐标**，库里统一存 WGS-84。 |

---

## 14. 明确不做（写清楚反而加分）

- 登录 / RBAC / 多租户
- 我的券列表、核销、券码、支付
- 小程序 / APP 端、离线地图（无网时只给列表）
- 图片上传（用 URL 输入）
- 全球跨 180° 经线范围查询
- Redis、限流、分布式锁、压测

---

## 15. 已知问题清单（P0 / P1，已评审）

> 三路独立审查（数据并发 / 前端交互 / 交付面试）的结论，**建议修完再动代码**。
> P0 = 不改会出问题；P1 = 该补，但不影响跑通。

| # | 级别 | 问题 | 触发场景 | 修复 |
|---|---|---|---|---|
| 1 | P0 | 时区不一致 | mysql 容器 UTC、Java +08，`NOW()` 与 `claim_start_at` 差 8h，券7 的时间窗失效 | compose 设 `TZ=Asia/Shanghai` + `--default-time-zone=+08:00` |
| 2 | P0 | 初始化非幂等 | `init.mode=always` 每次启动建表，二次启动报 `Table 'store' already exists` | schema.sql 首行 `DROP TABLE IF EXISTS` |
| 3 | P0 | bbox 除数方向 | 111320 比广州（23°N）真实纬长大 0.56%，`dLat` 偏小，4.995km 边界店被粗筛掉 | 改用 110574（已修正文档） |
| 4 | P0 | 扣减缺业务条件 | 判断 ONLINE 后管理员下架，UPDATE 仍成功 → 已下架券被领走 | UPDATE 拼上 `status` 与时间条件 |
| 5 | P0 | Vue 缺 `template` | x-template 方案不写 `template:'#tpl'`，#app 为空 → 白屏且无报错 | 显式写 `template`（已修正文档） |
| 6 | P0 | `discountRate` 缺失 | 9 折券文案显示 `undefined` | 接口补 `discountRate`（已修正文档） |
| 7 | P1 | 地图与列表数据源不一致 | 地图要门店坐标、列表要券，两个接口字段容易对不上 | 统一用商家聚合接口里的 `store.lat/lng` 画 marker |
| 8 | P1 | `nearestStoreId` 无来源 | claim 不带坐标，`user_coupon.store_id` 无从写入 | claim 带 lat/lng，不传就存 null |
| 9 | P1 | 入参不校验 | 漏传 `lng` → bbox 全 NaN → 静默返回空列表，看着像「没券」 | 校验 `lat∈[-90,90]`、`lng∈[-180,180]`、`0<radius≤50000`，非法回 400 |
| 10 | P1 | 全局异常误伤 | 管理端批量绑门店插重复 `store_id`，被翻译成「已领取」 | 只有约束名含 `uk_user_coupon` 才映射 4001 |
| 11 | P1 | 索引冗余/缺失 | `idx_uc_user` 是唯一键左前缀；缺 `coupon_id` 索引，后台「已领数」全表扫 | 删冗余索引，加 `idx_uc_coupon` |
| 12 | P1 | 动画不重播 | `v-for` 按 index 复用 DOM，切定位点后 `animation` 不重跑 | `:key = pointKey + c.id`，切点自增 pointKey |
| 13 | P1 | 定位永久 pending | iOS 权限弹窗不理时 `getCurrentPosition` 不回调，骨架屏卡死 | 传 `timeout:5000` + 8s 外部 watchdog |
| 14 | P1 | 首屏押在真实定位上 | 种子数据布在广州，开发者本机可命中；面试官不在广州时列表会空 | 真实定位优先，失败或空结果时引导切「广州塔」预设点 |
| 15 | P1 | 商品 C 端无体现 | 题面只要求后台管理，但现场易被问「商品在哪用」 | 券详情弹层展示可用商品 |

**被降级不做**：OFFSET 分页漂移（演示只有 7 张券）、商品只读（题面未要求商品 CRUD）、动画延迟上限（口味问题）。

---

## 16. 分步实施（每步都要「看见」）

> 原则：**一步没看见效果，就不进下一步**；卡住先回退，别往下堆。

| Step | 做什么 | 看见什么才算过 | 估时 |
|---|---|---|---|
| 0 | 环境自检 | `docker compose version` 有输出、`java -version` ≥ 17、3306/8080 没被占 | 5 min |
| 1 | 骨架 + compose + schema/data + 数据生成 | 容器 healthy；启动无报错；库里有 6 表 + **300 门店** + 约 500 券；`/actuator/health` 返回 `UP` | 90 min |
| 2 | 实体 + 管理端只读接口 | `curl /api/admin/stores` 出 7 条；`/api/admin/coupons` 出 7 条且带门店数/商品数 | 30 min |
| 3 | 商家聚合接口 | `curl "/api/coupons/nearby?lat=23.1065&lng=113.3245"` 返回广州塔店（0m）打头、券5 所在门店（≈4900m）收尾；无券门店不出现 | 60 min |
| 4 | 领券 + 防重 + 防超卖 | 首次 200；重复 4001；50 并发抢库存 10 → 恰好 10 成功、库存归零 | 30 min |
| 5 | 管理端写接口 | PUT 绑门店后 Step 3 结果跟着变；下架券后券1 从列表消失 | 30 min |
| 6 | H5 骨架 + 定位降级 + 商家列表 | 打开 `/` 先骨架后店铺卡片；拒绝定位弹预设点；选广州塔出附近店铺 | 45 min |
| 7 | 领取三态 + Toast | 点领取转圈 → ✓；再点提示已领取；刷新后仍显示已领取 | 30 min |
| 8 | 高德地图接入 | 5km 虚线圈 + 我的位置蓝点 + 商家 marker；点 marker 高亮卡片并滚动过去；坐标不偏 | 60 min |
| 9 | 管理后台页面 | 表格渲染、编辑弹窗、多选绑定、上下架，H5 刷新即时生效 | 50 min |
| 10 | 端到端 + 录屏 | §12 五步全过，录 60s 演示 | 30 min |

总计 ≈ 7.5 小时。每步用到的 curl 建议存成 `api.http`，演示时直接点。
