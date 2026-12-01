# tools —— 数据扩充（§10.1）

主流程只有一个：**爬真实门店 → 合成商品和券 → 生成 SQL → 启动时自动入库**。

```
crawl_poi.py  高德 Web 服务 API → poi.csv（WGS-84）
gen_seed.py   poi.csv → src/main/resources/seed_generated.sql
```

`seed_generated.sql` 由 `application.yml` 的 `spring.sql.init.data-locations` 追加加载，
位于`data.sql`（手工验收用例）之后，ID 从 1001 起，两边互不覆盖。

## 1. 准备 Key

前端地图用的 **JS API Key 不能拿来调 Web 服务**，会返回
`USERKEY_PLAT_NOMATCH (10009)`。需要单独建一个：

> 高德开放平台 → 应用管理 → 我的应用 → 添加 Key → 服务平台选 **Web服务**

## 2. 采集门店

```bash
pip install requests pandas   # 本脚本只用标准库，装了也无妨
set AMAP_WS_KEY=你的Web服务Key
python tools/crawl_poi.py --radius 5000 --out tools/poi.csv
# 多 Key 轮询：python tools/crawl_poi.py --key k1,k2 --radius 5000
```

| 参数 | 默认 | 说明 |
|---|---|---|
| `--center` | `113.3245,23.1065` | 广州塔，与 §10 预设点一致 |
| `--radius` | `5000` | 采 5km 方框 |
| `--types` | `050000` | 餐饮服务 |
| `--max-items` | `200` | 单格超过就四叉树拆分 |
| `--max-depth` | `8` | 拆分深度上限 |

输出列：`name,address,type,typecode,lng,lat,gcj_lng,gcj_lat,distance_m`，
`lng/lat` 已做 GCJ-02 → WGS-84（迭代反解），`gcj_*` 保留原始坐标备查。

高德单 Key 个人开发者日配额有限，5km 餐饮一般 3000~6000 条，拆 4 层够用；
配额耗尽会换下一个 Key，全用完直接报错，不会把空结果当成功。

## 3. 生成商品与券

```bash
python tools/gen_seed.py --poi tools/poi.csv --stores 300
```

产出 `src/main/resources/seed_generated.sql`（门店 + 商品 + 券 + 两张关联表）。

三条纪律（脚本内已写成硬校验，踩了会 `SystemExit`）：

1. **边界用例保护区**：随机门店只取距广州塔 `≤4.3km`，把 4.9km/5.1km 留给手工的棠下店、车陂店
2. **坐标只认一种**：CSV 已是 WGS-84，不再转，直接入库
3. **每张券至少挂 2 家店**：否则「一券多店」没数据可演；且优先挂同类门店，像连锁

另外：与 data.sql 里 8 家手工店距离 <100m 或同名的 POI 会被跳过，避免同一家店出现两张卡。

## 4. 验证

```bash
curl "localhost:8080/api/coupons/nearby?lat=23.1065&lng=113.3245&radius=5000"
```

预期：5km 内几十家店，按距离升序，第一家是手工的广州塔店（0m），
券数明显多于 7 张，且能看到同一张券出现在多家店的卡片里。
