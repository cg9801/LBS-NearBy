# LBS Nearby · 附近 5km 领券系统

> 一个把「定位 → 5km 内找券 → 领券 → 我的券 → 后台改绑定即时生效」跑通的小系统，
> 重点不在 CRUD，而在**空间查询、一券多店、防超卖，以及真实数据量下的取舍**。

![Java](https://img.shields.io/badge/Java-21-007396?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3-6DB33F?logo=springboot&logoColor=white)
![MySQL](https://img.shields.io/badge/MySQL-8.0-4479A1?logo=mysql&logoColor=white)
![Vue3](https://img.shields.io/badge/Vue3-CDN-42B883?logo=vue.js&logoColor=white)
![License](https://img.shields.io/badge/License-MIT-blue)

## 为什么值得看

| 问题 | 处理方式 |
|---|---|
| 5km 怎么查 | bbox 粗筛走 `(lat,lng)` 索引 + Haversine 精算，绝不把距离函数写进 `WHERE` |
| 一券多店怎么展示 | 按商家聚合，同一张券在每家可用门店各出现一次，靠 `storeCount` 说明「N 店通用」 |
| 防超卖 | `UPDATE ... WHERE remaining_stock > 0 AND status='ONLINE'`，`affected rows = 0` 即失败 |
| 防重复领 | 唯一索引 `(user_id, coupon_id)` 兜底，不做「先查再插」 |
| 坐标怎么统一 | 库里 WGS-84，高德只吃 GCJ-02，只在**展示**和**地图选点**两处转换 |
| 几百个点全画 | 按屏幕像素网格聚合，点聚合放大、点单店联动卡片，305 家店也不糊 |
| 数据不像真的 | 高德 POI 四叉树采集 300 家门店 + 合成 400 张券，边界用例单独保护 |

---

## 一、三行启动

```bash
# 0) 首次：把本地私密配置补上（模板复制后填写，两个密码要一致）
cp application-local.yml.example src/main/resources/application-local.yml
cp .env.example .env
# Windows：copy application-local.yml.example src\main\resources\application-local.yml

docker compose up -d          # MySQL 8，宿主 3307 -> 容器 3306（本机 3306 被别的 MySQL 占用）
mvn -s settings-maven.xml spring-boot:run   # 首次自动建表 + 灌种子数据
```

浏览器打开：

- 消费者 H5 → <http://localhost:8080/>
- 管理后台 → <http://localhost:8080/admin.html>

> 不想建两个文件的话，也可以直接设环境变量 `LBS_DB_USER` / `LBS_DB_PASSWORD`，
> 优先级高于配置文件。

### 敏感信息都放哪（都已被 .gitignore 忽略）

| 位置 | 放什么 | 怎么来 |
|---|---|---|
| `src/main/resources/application-local.yml` | 数据库用户名/密码 | 复制 `application-local.yml.example` 后填，`application.yml` 里用 `spring.config.import: optional:` 自动加载 |
| `.env` | MySQL 容器的 root 密码 | `docker compose` 自动读，和上面那个密码要保持一致 |
| `src/main/resources/static/js/amap-config.js` | 高德 **Web端(JS API)** 的 Key + 安全密钥 | 占位符已写在文件里，本地填真值；提交前改回占位符，否则一提交就泄 |
| 环境变量 | `LBS_DB_USER` / `LBS_DB_PASSWORD` | 覆盖配置文件，适合 CI / 临时排查 |

> **没有 Docker 的兜底**：把 `application.yml` 里数据源端口改回 `3306`、改掉用户名密码，
> 建一个 `lbs_demo` 库即可，`schema.sql` 会自动建表。

### 环境要求

| 项 | 版本 |
|---|---|
| JDK | **21**（Lombok 1.18.34 在 JDK 25 下注解处理会失效，报一堆「找不到符号 getId()」） |
| Maven | 3.6+ |
| Docker | 任意（MySQL 8.0 镜像即可） |

> 本机装了多个 JDK 时，先切到 21 再跑 Maven，例如
> `$env:JAVA_HOME='C:\Program Files\Java\jdk-21.0.9'`（否则 `mvn` 默认用最新 JDK）。

`settings-maven.xml` 是阿里云镜像，首次构建更快；换机器不加 `-s` 也能跑。

---

## 二、验收：一条命令跑完 §10 全部用例

```powershell
powershell -ExecutionPolicy Bypass -File check.ps1
```

会输出 24 条 PASS/FAIL，涵盖：

- 广州塔定位 → 只出现券1（0m）与券5（4900m），券2/3/4/6/7 全部不出现
- 领券各错误码：`4001` 已领取 / `4002` 抢光 / `4003` 下架 / `4004` 不在时间窗 / `404` 不存在
- 切到北京路预设点 → 券1 消失、券2 出现（位置决定结果）
- 后台下架 / 解绑门店 / 绑门店 / 补库存 → C 端立刻跟着变
- **50 并发抢库存 10 → 恰好 10 成功、库存归零**
- 跑完自动恢复种子数据

---

## 三、目录

```
lbs-nearby/
├── docker-compose.yml            # MySQL 8，TZ=Asia/Shanghai + --default-time-zone=+08:00
├── check.ps1                     # 端到端验收脚本（§10 用例）
├── api.http                      # 手工调试用的接口清单
├── settings-maven.xml            # 阿里云镜像
├── tools/                        # 数据扩充：爬真实门店 + 合成商品/券
│   ├── crawl_poi.py              # 高德 Web 服务 API -> poi.csv（WGS-84）
│   ├── gen_seed.py               # poi.csv -> seed_generated.sql
│   ├── verify_seed.py            # 扩充后的接口自检
│   └── README.md                 # 两步命令与踩坑
└── src/main/
    ├── java/com/lbs/
    │   ├── common/               # 统一返回体、业务异常、全局异常、地理工具
    │   ├── controller/           # NearbyController / ClaimController / AdminController
    │   ├── dto/                  # 管理端入参（带校验）
    │   ├── entity/               # 6 张表映射
    │   ├── repo/                 # JPA 仓储 + native query
    │   ├── service/              # NearbyService / ClaimService / AdminService
    │   └── vo/                   # 接口投影与返回对象
    └── resources/
        ├── application.yml
        ├── schema.sql            # 建表（首行 DROP，幂等）
        ├── data.sql              # 种子数据 = 验收用例（手工 8 店）
        ├── seed_generated.sql    # 高德真实门店 + 合成商品/券（300 店 / 410 券）
        └── static/               # index.html / my.html / admin.html / js / css
```

---

## 四、关键设计（面试要点）

### 1. 5km 查询为什么不能一条 SQL 算距离

`ST_Distance_Sphere(POINT(lng,lat), ...)` 把函数作用在列上，`(lat,lng)` 索引直接失效，全表扫。

所以分两段：

1. **bbox 粗筛**：Java 侧算经纬度边界，`WHERE lat BETWEEN ? AND ? AND lng BETWEEN ? AND ?` 走索引
2. **Haversine 精算**：只对矩形内的少量候选算球面距离

两个坑：`cos(纬度)` 高纬趋 0 会让经度跨度过大（必须 clamp 到 ±180）；矩形对角线是半径的 1.414 倍，四角会超距，必须精算兜住。

**除数取 110574 而不是 111320**：111320 是中纬均值，比 40°N 真实纬长大 0.26%，算出来的 `dLat` 偏小，正好卡在 4.995km 的边界门店会被粗筛掉。bbox 偏大只多算几行，偏小就是漏数据。

### 2. 一张券挂 N 家门店，怎么展示

列表按**商家聚合**：一家店一张卡，卡内挂这张券，并给出 `storeCount`（「4 店通用」）和用户是在哪家店领的。

同一张券出现在多家店的卡里是**产品语义**，不是数据重复。为什么不做券级去重：用户站在某家店门口时关心的是「这家店能用什么券」；按券聚合会退化成「一张券只出现一次、距离取最近门店」，跟「按店逛」的心智不符。券详情页才用「券 + 可用门店（带距离）」。

### 3. 防超卖

不依赖「先查库存再扣减」，直接：

```sql
UPDATE coupon SET remaining_stock = remaining_stock - 1
 WHERE id = ? AND remaining_stock > 0
   AND status = 'ONLINE'
   AND NOW() BETWEEN claim_start_at AND claim_end_at
```

`affected rows == 0` 就是失败。业务条件必须一起进 `WHERE`——否则「判断完 ONLINE、还没执行 UPDATE」的空档里管理员下架，券照样会被领走。

### 4. 防重复领取

`uk_user_coupon (user_id, coupon_id)` 唯一索引兜底。应用层不做「先查再插」，并发下两个请求都能查到 0 条。

冲突时 `saveAndFlush` 抛异常 → 事务回滚 → 库存自动恢复。**只有约束名含 `uk_user_coupon` 才映射 4001**，否则后台批量绑门店插了重复 `store_id` 会被误报成「已领取」。

### 5. 时区

mysql 容器默认 UTC，Java 是 +08，`NOW()` 与 `claim_start_at` 差 8 小时 → 时间窗判断全错。
compose 里 `TZ=Asia/Shanghai` + `--default-time-zone=+08:00`，JDBC 串带 `serverTimezone=Asia/Shanghai`，全链路一个时区。

### 6. 种子数据：8 家手工用例 + 300 家高德真实门店

`data.sql` 里的 8 家店是**验收用例**（4.9km/5.1km 边界、无库存、下架、未到时间…），一张都不能动。
`seed_generated.sql` 是另外合成的一批，只为让「附近」看起来像真的：库里 308 店 / 910 商品 / 410 券，5km 内 305 家店。

两步生成（详见 `tools/README.md`）：

```bash
set AMAP_WS_KEY=你的Web服务Key        # JS API 的 Key 调 restapi 会报 USERKEY_PLAT_NOMATCH
python tools/crawl_poi.py --radius 5000 --out tools/poi.csv
python tools/gen_seed.py --poi tools/poi.csv --stores 300
python tools/verify_seed.py            # 接口层自检：距离升序、边界店、一券多店
```

三个坑写在脚本里，踩了会很难受：

- **Web 服务 Key ≠ JS API Key**：用错了 `restapi.amap.com` 直接回 `USERKEY_PLAT_NOMATCH (10009)`
- **单格返回有上限**：一次 polygon 检索拿不全上万条餐饮，必须四叉树递归拆分（单格 200 条阈值）
- **坐标只能存一种**：高德吐 GCJ-02，库里统一 WGS-84；采集时迭代反解一次，展示时正解一次，别来回转

数据一铺，两个原有设计被顶到了边界，顺手改了：

- `LIMIT 50` 会把 4.9km 的棠下店挤出列表，§10 的边界用例直接演不出来 → 放宽到 500
- 卡片入场动画按 `i*60ms` 排，305 张要 18 秒才出完 → `min(i, 10)*60ms` 封顶

### 7. 「领了但按钮不置灰」的坑

`user_coupon.store_id` 允许为 NULL（领券时没带坐标）。原先用 `claimedStoreId != null` 判断「已领取」，
不带坐标领的券就会显示成未领取。改成按 `coupon_id` 集合判断，`store_id` 只用来显示「你在哪家店领的」。
「我的券」页也走同一套判断，两边口径一致。

### 8. 地图点聚合

5km 内 305 家店，marker 平铺会糊成一片红点。按**屏幕像素网格**分桶（`grid=64px`，缩放级别 ≥16 时缩到 48px）：

- 一个格子里只有 1 家店 → 画原来的商家气泡（`3 券`），点击高亮对应卡片
- 多个格子 → 画一个蓝色数字气泡，点击放大两级

没用官方 `AMap.MarkerCluster`：它只吃 `[{lnglat, weight}]` 数据、自己渲染 marker，
拿不到「点这个 marker 是哪个 storeId」，点 marker 联动卡片就断了。自己分桶 30 行，交互一点没丢。

### 9. 我的券

`GET /api/my/coupons?lat=&lng=`（头带 `X-User-Id`）返回：

```json
{ "total": 3, "usable": 3, "expired": 0,
  "list": [{ "title": "满30减5", "remainingStock": 916, "usable": true,
             "nearestStoreName": "八合里潮汕鲜牛肉火锅", "nearestDistanceMeters": 808 }] }
```

- **下架 / 过期的券照样返回**：用户有权知道自己领过什么，靠 `usable` / `expired` 两个标记让前端分 tab，不用为三种状态各调一次接口
- **还剩多少张** = `coupon.remaining_stock`
- **最近可用门店**：窗口函数 `ROW_NUMBER() OVER (PARTITION BY coupon_id ORDER BY distance)` 一次查完，不是每张券一次查询
- 页面在 `/my.html`（顶部有入口），`?uid=xxx` 可以直接看某个账号的券，方便演示

### 10. 列表分页与顶部导航

- 商家列表一页 **8 家**，底部「查看更多」每次再放 8 家，到底显示「已经到底啦 · 共 N 家」
- 顶部「切换位置」打开面板：**我的当前位置 + 广州塔 / 珠江新城 / 北京路**。选完立刻重拉列表和地图，点遮罩或再点一次按钮收起。真实定位被拒/超时就靠这个面板兜底，不会再卡在「定位失败」四个字上
- **双击地图任意空白处也能切过去**（`GCJ-02 → WGS-84` 迭代反解后请求）。单击不触发，不然拖动/点 marker 很容易误改定位；双击用 `doubleClickZoom: false` 关掉了默认放大，否则会一边换位置一边放大一屏。点在商家气泡上不算，双击只认空白处
- **地图 marker 始终是全量**（`visibleStores`），只有列表用分页后的 `pagedStores`；否则一翻页地图就跟着空
- 筛选 / 排序 / 定位 / 半径一变，列表回到第一页
- 点地图 marker 时，如果目标卡片还没展开，会自动展开到那一页再滚动高亮 —— 不然点了个远处的点，列表里找不到
- 「我的券」「后台」放在顶部右侧，首页底部只留一行字

### 11. 固定视口布局（地图常驻，只有列表滚）

```
body.no-scroll            → overflow: hidden，页面本身不滚
.page.app-shell           → height: 100dvh + flex 列
  ├ topbar                 flex: 0 0 auto
  ├ map-wrap / filters     flex: 0 0 auto
  └ .list-scroll           flex: 1 + min-height: 0 + overflow-y: auto   ← 唯一滚动容器
```

三个容易翻车的点：

- `.list-scroll` 不给 `min-height: 0`，flex 子项会被内容撑开，滚动条跑到 `<body>` 上，地图照样被顶走
- `IntersectionObserver` 的 `root` 必须改成 `.list-scroll`；页面不滚以后还用 viewport 当 root，`rootMargin: -45%` 永远判不准，滚动高亮就失效
- `100vh` 在移动端会被地址栏吃掉一截，得补 `100dvh`；卡片上的 `scroll-margin-top` 也从 130px 缩到 8px（不再是顶部有 sticky 的页面滚动）

---

## 五、不做的事（明确写出来）

登录 / RBAC、核销 / 券码 / 支付、图片上传、跨 180° 经线、Redis / 限流 / 分布式锁 / 压测。
理由见 `LBS.md` §14。

---

## 六、完整设计文档

见 [`docs/LBS.md`](docs/LBS.md)：需求拆解、ER、接口表、种子数据用例、分步实施计划、面试追问预案。
演示口播稿在 [`docs/演示脚本.md`](docs/演示脚本.md)。
