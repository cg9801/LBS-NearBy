<div align="center">

# LBS Nearby

**定位 → 看附近券 → 领券 → 我的券 → 后台改绑定即时生效**

一个把「5km 附近领券」这条业务闭环跑通的小系统。<br>
重点不在 CRUD，而在**空间查询、一券多店、防超卖，以及真实数据量下的取舍**。

[![Java](https://img.shields.io/badge/Java-21-007396?logo=openjdk&logoColor=white)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3-6DB33F?logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![MySQL](https://img.shields.io/badge/MySQL-8.0-4479A1?logo=mysql&logoColor=white)](https://www.mysql.com/)
[![Vue 3](https://img.shields.io/badge/Vue%203-CDN-42B883?logo=vue.js&logoColor=white)](https://vuejs.org/)
[![AMap](https://img.shields.io/badge/AMap-地图%20%2B%20POI-00A6FF)](https://lbs.amap.com/)
[![License](https://img.shields.io/badge/License-MIT-blue)](LICENSE)

</div>

---

## 这是什么

消费者打开页面，定位到自己的位置，就能看到 **5km 内**能领的优惠券；领完在「我的券」里查得到；商家在后台改一下券的可用门店，前端刷新立刻生效。

数据不是编的：用高德 POI 采集了 **300 家广州塔周边的真实餐饮门店**，再合成了 **410 张券**、900 个商品。5km 内实际能查到 305 家店。

> 单服务单库，静态页由 Spring Boot 直接托管，`docker compose up -d` + `mvn spring-boot:run` 就能跑。

## 效果预览

| 首页 · 5km 内按距离排序 + 地图聚合 | 我的券 · 状态筛选 + 最近可用门店 |
|---|---|
| ![首页](docs/screenshots/v8-fixed-viewport.png) | ![我的券](docs/screenshots/v6-my-coupons.png) |

| 地图选点 · 双击切换定位 | 管理后台 · 券与门店/商品绑定 |
|---|---|
| ![地图选点](docs/screenshots/v11-dblclick-test.png) | ![后台](docs/screenshots/step9-admin-list.png) |

## 功能

<table>
<tr><td width="50%" valign="top">

**C 端**

- 定位（真实定位 / 预设点 / 双击地图选点）
- 5km 内商家列表，按距离升序，一页 8 家「查看更多」
- 券标签三态：未领 / 领取中 / 已领取
- 我的券：共领 / 可用 / 已过期，最近可用门店距离
- 地图：5km 虚线圈、像素网格聚合、点 marker 联动卡片

</td><td width="50%" valign="top">

**B 端**

- 券的增改、上下架、补库存
- 券 × 可用门店、券 × 可用商品（整体覆盖式绑定）
- 门店增改（含坐标）
- 商品列表

</td></tr>
</table>

## 设计要点

| 问题 | 怎么处理的 |
|---|---|
| 5km 怎么查 | bbox 粗筛走 `(lat,lng)` 索引 + Haversine 精算，**不把距离函数写进 `WHERE`**；每度米数取 110574 而非 111320，bbox 宁可偏大 |
| 一券多店怎么展示 | 按**商家聚合**：一家店一张卡，同一张券在每家可用门店各出现一次，`storeCount` 说明「N 店通用」 |
| 防超卖 | `UPDATE ... WHERE remaining_stock > 0 AND status='ONLINE'`，`affected rows = 0` 即失败，不依赖「先查再减」 |
| 防重复领 | 唯一索引 `(user_id, coupon_id)` 兜底；只有约束名含 `uk_user_coupon` 才映射 4001，避免后台绑门店冲突被误报 |
| 坐标怎么统一 | 库里只存 WGS-84；高德吃 GCJ-02，只在**展示**和**地图选点**两处转换（迭代反解，往返误差 ≈ 0） |
| 几百个点怎么画 | 按屏幕像素网格聚合成数字气泡，点击放大；单店气泡保留「看这家店」的联动 |
| 数据量变大之后 | `LIMIT 50` 会把 4.9km 的边界店挤出列表 → 放宽到 500；卡片入场动画延迟封顶，否则第 300 张要等 18 秒 |
| 领了却显示未领 | `user_coupon.store_id` 允许为 NULL，不能拿它当「已领取」判据，改按 `coupon_id` 集合判断 |

## 技术栈

| 组件 | 用途 |
|---|---|
| Java 21 / Spring Boot 3.3 | Web、事务、静态资源托管 |
| Spring Data JPA | 实体映射 + native query（附近查询、我的券） |
| MySQL 8 | 主存储，Docker Compose 起，全链路 `Asia/Shanghai` |
| Vue 3（本地文件，零构建） | C 端 / 我的券 / 后台三个页面 |
| 高德 JS API 2.0 | 地图、5km 圈、marker 聚合、双击选点 |
| 高德 Web 服务 API | POI 四叉树采集（`tools/crawl_poi.py`） |

## 快速开始

```bash
# 0) 填本地私密配置（模板 → 实际文件，两个密码要一致）
cp application-local.yml.example src/main/resources/application-local.yml
cp .env.example .env

# 1) 起数据库（宿主 3307 → 容器 3306）
docker compose up -d

# 2) 起服务（首次自动建表 + 灌种子数据）
mvn -s settings-maven.xml spring-boot:run
```

打开：

- 消费者 H5 → <http://localhost:8080/>
- 我的券 → <http://localhost:8080/my.html>
- 管理后台 → <http://localhost:8080/admin.html>

> 地图需要高德 Key：把 `src/main/resources/static/js/amap-config.js` 里的两个占位符换成自己的 **Web端(JS API)** Key 和安全密钥；不填页面自动降级成列表模式，不会白屏。
>
> 数据库账号密码也可以直接用环境变量 `LBS_DB_USER` / `LBS_DB_PASSWORD` 覆盖。

## 验收

```powershell
powershell -ExecutionPolicy Bypass -File check.ps1     # 26 条端到端用例
python tools/verify_seed.py                            # 11 条数据自检
```

覆盖：券可见性、边界（4.9km 可见 / 5.1km 不可见）、各错误码、切位置、后台改动生效、**50 并发抢库存 10 → 恰好 10 成功**。

## 目录

```
lbs-nearby/
├─ src/main/java/com/lbs/          # controller / service / repo / entity / vo
├─ src/main/resources/
│  ├─ schema.sql                   # 建表（首行 DROP，幂等）
│  ├─ data.sql                     # 手工验收用例（8 店 / 7 券）
│  ├─ seed_generated.sql           # 高德真实门店 + 合成券（300 店 / 403 券）
│  └─ static/                      # index.html / my.html / admin.html / js / css
├─ tools/                          # POI 采集、种子数据生成、接口自检
├─ docs/                           # 设计稿、演示口播脚本、截图
├─ check.ps1                       # 端到端验收
└─ docker-compose.yml
```

## 文档

- [设计稿](docs/LBS.md)：需求拆解、ER、接口表、种子数据用例、分步实施计划、面试追问预案
- [演示脚本](docs/演示脚本.md)：90 秒口播词 + 录前准备
- [数据工具](tools/README.md)：高德 POI 采集与券合成

## 不做的事

登录 / RBAC、核销 / 券码 / 支付、图片上传、跨 180° 经线、Redis / 限流 / 压测 —— 都写清楚了，免得被当成"没做完"。

## License

[MIT](LICENSE)
