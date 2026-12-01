#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
合成商品与券（§10.1）→ src/main/resources/seed_generated.sql

输入  : tools/poi.csv（crawl_poi.py 产出，WGS-84）
输出  : 门店 + 商品 + 券 + 两张关联表的 INSERT，追加在手工验收数据（data.sql）之后执行

三条纪律（踩了会让 §10 验收用例失效）：
  1. 边界用例保护区：随机门店避开距广州塔 4.3~5.6km 环带，把 4.9km/5.1km 留给手工的棠下店、车陂店
  2. 坐标只认一种：CSV 里已是 WGS-84，本脚本不再转换，直接入库
  3. 每张券至少挂 2 家店：否则「一券多店」这个核心演示点没数据可演

用法：
  python tools/gen_seed.py --poi tools/poi.csv --out src/main/resources/seed_generated.sql
  python tools/gen_seed.py --poi tools/poi.csv --stores 300 --out seed_generated.sql
"""

import argparse
import bisect
import csv
import math
import os
import random
import sys
from collections import defaultdict
from datetime import datetime

CENTER_LAT, CENTER_LNG = 23.1065, 113.3245   # 广州塔
MAX_STORE_DIST = 4300                        # 只留 4.3km 内，避开边界环带
DIST_BAND = (4300, 5600)                     # 保护区，逻辑上禁用
HANDMADE = [                                 # data.sql 里手工的 8 家店，随机门店要绕开
    ("广州塔店", 23.1065, 113.3245), ("客村店", 23.0960, 113.3190),
    ("珠江新城店", 23.1195, 113.3200), ("琶洲店", 23.1030, 113.3700),
    ("北京路店", 23.1250, 113.2640), ("棠下店", 23.1505668, 113.3245),
    ("车陂店", 23.1526, 113.3245), ("深圳世界之窗店", 22.5410, 113.9730),
]

ID_BASE = 1000          # 手工数据占用 1~10，生成数据从 1001 起步，互不冲突
CITY = "广州"

# 高德 typecode 前 4 位 → 门店分类（与 data.sql 的分类体系对齐）
TYPE_MAP = {
    "0501": "正餐",   # 中餐厅
    "0502": "正餐",   # 外国餐厅
    "0503": "快餐",   # 快餐厅
    "0504": "其他",   # 休闲餐饮场所
    "0505": "咖啡",   # 咖啡厅
    "0506": "茶饮",   # 茶艺馆
    "0507": "茶饮",   # 冷饮店
    "0508": "甜品",   # 糕饼店
    "0509": "甜品",   # 甜品店
}
KEYWORD_MAP = [
    ("火锅", "火锅"), ("咖啡", "咖啡"), ("茶", "茶饮"),
    ("甜品", "甜品"), ("蛋糕", "甜品"), ("烘焙", "甜品"),
    ("快餐", "快餐"), ("汉堡", "快餐"), ("面", "正餐"), ("餐", "正餐"),
]

DISHES = {
    "快餐": [("香辣鸡腿堡", 18), ("炸鸡桶", 39.9), ("黄金薯条", 9), ("鸡米花", 15),
             ("鸡肉卷", 16), ("冰可乐", 7)],
    "咖啡": [("经典拿铁", 26), ("美式咖啡", 22), ("澳白", 28), ("冷萃咖啡", 30), ("黄油可颂", 18)],
    "正餐": [("酸菜鱼", 58), ("毛血旺", 48), ("白切鸡", 45), ("干锅花菜", 38),
             ("小炒黄牛肉", 56), ("紫菜蛋花汤", 12)],
    "火锅": [("精品肥牛", 38), ("手打虾滑", 32), ("鲜毛肚", 28), ("鸭血", 18), ("油碟", 5)],
    "甜品": [("杨枝甘露", 22), ("芒果班戟", 26), ("双皮奶", 15), ("葡式蛋挞", 6), ("提拉米苏", 28)],
    "茶饮": [("芝士葡萄", 19), ("珍珠奶茶", 15), ("手打柠檬茶", 16), ("杨枝甘露", 18)],
    "其他": [("招牌套餐", 29), ("小食拼盘", 25), ("柠檬水", 10)],
}

# (标题, 类型, 门槛, 立减, 折扣)
COUPON_TEMPLATES = [
    ("满100减30", "CASH", 100, 30, None),
    ("满80减20", "CASH", 80, 20, None),
    ("满50减10", "CASH", 50, 10, None),
    ("满30减5", "CASH", 30, 5, None),
    ("满200减50", "CASH", 200, 50, None),
    ("全场9折", "DISCOUNT", 0, None, 0.90),
    ("全场85折", "DISCOUNT", 0, None, 0.85),
    ("全场8折", "DISCOUNT", 0, None, 0.80),
]

CLAIM_START = "2026-01-01 00:00:00"
CLAIM_END = "2027-12-31 23:59:59"
VALID_FROM = "2026-12-01"
VALID_TO = "2027-12-31"


def log(*a):
    print(*a, flush=True)


def haversine_m(lat1, lng1, lat2, lng2):
    r = 6371000.0
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp, dl = p2 - p1, math.radians(lng2 - lng1)
    h = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.asin(math.sqrt(h))


def pick_category(typecode, type_text):
    text = type_text or ""
    # 火锅店挂的是「中餐厅」typecode（050100），但 type 文本里带「火锅」
    if "火锅" in text:
        return "火锅"
    cat = TYPE_MAP.get((typecode or "")[:4])
    if cat and cat != "其他":
        return cat
    for kw, c in KEYWORD_MAP:
        if kw in text:
            return c
    return cat or "其他"


def q(s):
    """SQL 字符串字面量转义。"""
    return "'" + str(s).replace("\\", "\\\\").replace("'", "''") + "'"


def load_poi(path):
    rows = []
    with open(path, encoding="utf-8-sig", newline="") as f:
        for r in csv.DictReader(f):
            try:
                lat, lng = float(r["lat"]), float(r["lng"])
            except (KeyError, TypeError, ValueError):
                continue
            name = (r.get("name") or "").strip()
            if not name:
                continue
            rows.append({
                "name": name,
                "address": (r.get("address") or "").strip(),
                "lat": lat,
                "lng": lng,
                "category": pick_category(r.get("typecode", ""), r.get("type", "")),
            })
    return rows


def filter_stores(rows, target, rng):
    """先过滤（范围 / 边界环带 / 手工店保护区 / 坐标近似重复），再按距离分环采样。

    为什么分环：5km 内真实餐饮上万条，直接随机取 300 家会全挤在 1km 内，
    地图 marker 糊成一团。按 4.3km 分 30 环、每环取 10 家，铺得开又不失真。
    """
    candidates = []
    seen_pos = []
    for s in rows:
        d = haversine_m(CENTER_LAT, CENTER_LNG, s["lat"], s["lng"])
        if d > MAX_STORE_DIST:
            continue
        if DIST_BAND[0] <= d <= DIST_BAND[1]:   # 纪律 1：保护边界用例
            continue
        if any(haversine_m(s["lat"], s["lng"], h[1], h[2]) < 100 for h in HANDMADE):
            continue
        if any(haversine_m(s["lat"], s["lng"], p[0], p[1]) < 40 for p in seen_pos):
            continue
        seen_pos.append((s["lat"], s["lng"]))
        s["dist"] = d
        candidates.append(s)

    # 等面积采样：目标距离按 sqrt 分布，300 家店能铺满 0~4.3km。
    # 若直接按距离取最近的 300 家，全挤在 1km 内，地图 marker 糊成一团、列表距离没梯度。
    ordered = sorted(candidates, key=lambda s: s["dist"])
    if not ordered:
        return []
    dists = [s["dist"] for s in ordered]
    picked, used = [], set()
    for i in range(target):
        want = MAX_STORE_DIST * math.sqrt((i + 0.5) / target)
        j = min(bisect.bisect_left(dists, want), len(ordered) - 1)
        k = j
        while k in used and k < len(ordered) - 1:
            k += 1
        if k in used:
            k = j
            while k in used and k > 0:
                k -= 1
        if k in used:
            break
        used.add(k)
        picked.append(ordered[k])
    picked.sort(key=lambda x: x["dist"])
    return picked


def build(poi_path, target, seed):
    rng = random.Random(seed)
    raw = load_poi(poi_path)
    stores = filter_stores(raw, target, rng)
    if not stores:
        raise SystemExit(f"{poi_path} 里没有落在 {MAX_STORE_DIST}m 内的门店，检查采集范围/坐标")

    products, coupons, cs_rows, cp_rows = [], [], [], []
    pid = ID_BASE
    cid = ID_BASE

    for i, s in enumerate(stores):
        s["id"] = ID_BASE + 1 + i
        cat = s["category"]
        pool = DISHES.get(cat, DISHES["其他"])
        # 每家店 2~4 个商品
        picked = rng.sample(pool, k=min(len(pool), rng.randint(2, 4)))
        s["product_ids"] = []
        for name, price in picked:
            pid += 1
            products.append((pid, name, round(price * rng.uniform(0.95, 1.15), 1), cat))
            s["product_ids"].append(pid)

        # 每家店 1~2 张券
        n_coupon = 1 if rng.random() < 0.65 else 2
        for _ in range(n_coupon):
            cid += 1
            title, ctype, threshold, amount, rate = rng.choice(COUPON_TEMPLATES)
            total = rng.choice([100, 200, 300, 500, 1000])
            remaining = total - rng.randint(0, total // 5)
            coupons.append({
                "id": cid, "title": title, "type": ctype,
                "threshold": threshold, "amount": amount, "rate": rate,
                "total": total, "remaining": remaining,
                "desc": f"{cat}专享 · {s['name']}",
                "store_id": s["id"],
            })
            s.setdefault("coupon_ids", []).append(cid)
            cp_rows.extend((cid, p) for p in s["product_ids"])

    # 券 × 可用门店：每券 2~3 家同类店（纪律 3），造出「一券多店」
    by_cat = defaultdict(list)
    for s in stores:
        by_cat[s["category"]].append(s)
    for c in coupons:
        owner = next(s for s in stores if s["id"] == c["store_id"])
        same = [x["id"] for x in by_cat[owner["category"]]
                if x["id"] != owner["id"]]
        rng.shuffle(same)
        extra = same[:rng.randint(1, 2)]
        if not extra:                       # 同类店不足时退化为任意异店
            others = [x["id"] for x in stores if x["id"] != owner["id"]]
            rng.shuffle(others)
            extra = others[:2]
        c["stores"] = [owner["id"]] + extra
        cs_rows.extend((c["id"], sid) for sid in c["stores"])

    # 校验：每券 >= 2 店（纪律 3）
    per_coupon = defaultdict(int)
    for c_id, _ in cs_rows:
        per_coupon[c_id] += 1
    bad = [c_id for c_id, n in per_coupon.items() if n < 2]
    if bad:
        raise SystemExit(f"有 {len(bad)} 张券只挂了 1 家店，违反纪律 3")
    return stores, products, coupons, cs_rows, cp_rows


def write_sql(path, stores, products, coupons, cs_rows, cp_rows, seed, poi_path):
    lines = [
        "-- ============================================================",
        "-- 自动生成，勿手改：python tools/gen_seed.py --poi tools/poi.csv",
        f"-- 来源：{os.path.basename(poi_path)}（高德 POI，WGS-84） seed={seed}",
        f"-- 生成时间：{datetime.now().strftime('%Y-%m-%d %H:%M:%S')}",
        f"-- 规模：{len(stores)} 门店 / {len(products)} 商品 / {len(coupons)} 券",
        f"-- 关联：{len(cs_rows)} 券-店 / {len(cp_rows)} 券-商品",
        "-- 说明：ID 从 1001 起，与 data.sql 的验收用例（1~10）互不覆盖",
        "-- ============================================================",
        "",
    ]

    def batch(header, rows, chunk=100):
        if not rows:
            return
        lines.append(header)
        for i in range(0, len(rows), chunk):
            part = rows[i:i + chunk]
            body = ",\n".join("  " + r for r in part)
            lines.append(body + (";" if i + chunk >= len(rows) else ","))
        lines.append("")

    store_rows = [
        f"({s['id']}, {q(s['name'])}, {q(s['address'] or CITY)}, {q(CITY)}, "
        f"{q(s['category'])}, {round(random.Random(s['id']).uniform(4.0, 4.9), 1)}, "
        f"{s['lat']:.7f}, {s['lng']:.7f}, 1)"
        for s in stores
    ]
    batch("INSERT INTO store (id, name, address, city, category, rating, lat, lng, status) VALUES", store_rows)

    product_rows = [f"({p[0]}, {q(p[1])}, {p[2]:.2f}, {q(p[3])}, 1)" for p in products]
    batch("INSERT INTO product (id, name, price, category, status) VALUES", product_rows)

    coupon_rows = []
    for c in coupons:
        amount = "NULL" if c["amount"] is None else f"{c['amount']:.2f}"
        rate = "NULL" if c["rate"] is None else f"{c['rate']:.2f}"
        coupon_rows.append(
            f"({c['id']}, {q(c['title'])}, {q(c['type'])}, {c['threshold']:.2f}, {amount}, {rate}, "
            f"{c['total']}, {c['remaining']}, '{CLAIM_START}', '{CLAIM_END}', "
            f"'{VALID_FROM}', '{VALID_TO}', 'ONLINE', {q(c['desc'])})"
        )
    batch("INSERT INTO coupon (id, title, type, threshold_amount, discount_amount, discount_rate,\n"
          "  total_stock, remaining_stock, claim_start_at, claim_end_at, valid_from, valid_to, status, description) VALUES",
          coupon_rows)

    batch("INSERT INTO coupon_store (coupon_id, store_id) VALUES",
          [f"({a}, {b})" for a, b in cs_rows])

    seen = set()
    cp_unique = []
    for c_id, p_id in cp_rows:
        if (c_id, p_id) in seen:
            continue
        seen.add((c_id, p_id))
        cp_unique.append(f"({c_id}, {p_id})")
    batch("INSERT INTO coupon_product (coupon_id, product_id) VALUES", cp_unique)

    os.makedirs(os.path.dirname(os.path.abspath(path)) or ".", exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines) + "\n")


def main():
    ap = argparse.ArgumentParser(description="合成商品与券，生成 seed_generated.sql")
    ap.add_argument("--poi", default="tools/poi.csv", help="crawl_poi.py 产出的 CSV")
    ap.add_argument("--out", default="src/main/resources/seed_generated.sql", help="输出 SQL")
    ap.add_argument("--stores", type=int, default=300, help="生成的随机门店数上限")
    ap.add_argument("--seed", type=int, default=20261201, help="随机种子，保证可复现")
    args = ap.parse_args()

    if not os.path.exists(args.poi):
        raise SystemExit(f"找不到 {args.poi}，先跑 tools/crawl_poi.py 采集 POI")
    stores, products, coupons, cs_rows, cp_rows = build(args.poi, args.stores, args.seed)
    write_sql(args.out, stores, products, coupons, cs_rows, cp_rows, args.seed, args.poi)

    dists = sorted(s["dist"] for s in stores)
    n_multi = sum(1 for c in coupons if len(c["stores"]) >= 2)
    log(f"门店 {len(stores)}（距广州塔 {dists[0]:.0f}m ~ {dists[-1]:.0f}m，"
        f"环带 4.3~5.6km 内 {sum(1 for s in stores if DIST_BAND[0] <= s['dist'] <= DIST_BAND[1])} 家）")
    log(f"商品 {len(products)} / 券 {len(coupons)}（每券≥2店 {n_multi} 张）")
    log(f"关联 券-店 {len(cs_rows)} 条 / 券-商品 {len(set(cp_rows))} 条")
    log(f"已写出 → {args.out}")


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    main()
