#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
高德 POI 采集（Web 服务 API）→ 广州塔周边餐饮门店 → poi.csv（WGS-84）

为什么不用第三方 crawler：核心就三件事，自己写 200 行可控、可复现、面试能讲：
  1. 四叉树递归拆分 —— 高德 polygon 检索单次有返回上限，5km 内餐饮一个格子拿不全
  2. 多 Key 轮询      —— 单 Key 日配额 / 并发限流时换下一个
  3. GCJ-02 → WGS-84  —— 高德返回火星坐标，库里统一存 WGS-84（§10.1 纪律 2）

用法：
  set AMAP_WS_KEY=你的Web服务Key           # Windows
  python tools/crawl_poi.py --radius 5000 --out tools/poi.csv
  python tools/crawl_poi.py --key k1,k2 --radius 5000 --out tools/poi.csv

注意：必须是「Web服务」类型的 Key，JS API 的 Key 调用会报 USERKEY_PLAT_NOMATCH(10009)。
"""

import argparse
import csv
import json
import math
import os
import sys
import time
import urllib.parse
import urllib.request

API = "https://restapi.amap.com/v3/place/polygon"
# 广州塔 —— 与 §10 预设定位点一致
DEFAULT_CENTER = (113.3245, 23.1065)   # (lng, lat)
PAGE_SIZE = 25                          # v3 单页上限
M_PER_DEG = 110574.0                    # 取保守值，bbox 宁大勿小


def log(*args):
    print(*args, flush=True)


# ---------------------------------------------------------------- 坐标转换
PI = math.pi
A = 6378245.0
EE = 0.00669342162296594323


def _transform_lat(lng, lat):
    ret = (-100.0 + 2.0 * lng + 3.0 * lat + 0.2 * lat * lat
           + 0.1 * lng * lat + 0.2 * math.sqrt(abs(lng)))
    ret += (20.0 * math.sin(6.0 * lng * PI) + 20.0 * math.sin(2.0 * lng * PI)) * 2.0 / 3.0
    ret += (20.0 * math.sin(lat * PI) + 40.0 * math.sin(lat / 3.0 * PI)) * 2.0 / 3.0
    ret += (160.0 * math.sin(lat / 12.0 * PI) + 320.0 * math.sin(lat * PI / 30.0)) * 2.0 / 3.0
    return ret


def _transform_lng(lng, lat):
    ret = (300.0 + lng + 2.0 * lat + 0.1 * lng * lng + 0.1 * lng * lat
           + 0.1 * math.sqrt(abs(lng)))
    ret += (20.0 * math.sin(6.0 * lng * PI) + 20.0 * math.sin(2.0 * lng * PI)) * 2.0 / 3.0
    ret += (20.0 * math.sin(lng * PI) + 40.0 * math.sin(lng / 3.0 * PI)) * 2.0 / 3.0
    ret += (150.0 * math.sin(lng / 12.0 * PI) + 300.0 * math.sin(lng / 30.0 * PI)) * 2.0 / 3.0
    return ret


def out_of_china(lng, lat):
    return not (73.66 < lng < 135.05 and 3.86 < lat < 53.55)


def wgs84_to_gcj02(lng, lat):
    if out_of_china(lng, lat):
        return lng, lat
    d_lat = _transform_lat(lng - 105.0, lat - 35.0)
    d_lng = _transform_lng(lng - 105.0, lat - 35.0)
    rad_lat = lat / 180.0 * PI
    magic = math.sin(rad_lat)
    magic = 1 - EE * magic * magic
    sqrt_magic = math.sqrt(magic)
    d_lat = (d_lat * 180.0) / ((A * (1 - EE)) / (magic * sqrt_magic) * PI)
    d_lng = (d_lng * 180.0) / (A / sqrt_magic * math.cos(rad_lat) * PI)
    return lng + d_lng, lat + d_lat


def gcj02_to_wgs84(lng, lat):
    """迭代反解：不动点迭代 5 次，误差 < 1e-7 度（≈1cm 级），够用。"""
    if out_of_china(lng, lat):
        return lng, lat
    w_lng, w_lat = lng, lat
    for _ in range(5):
        g_lng, g_lat = wgs84_to_gcj02(w_lng, w_lat)
        w_lng -= g_lng - lng
        w_lat -= g_lat - lat
    return w_lng, w_lat


def haversine_m(lat1, lng1, lat2, lng2):
    r = 6371000.0
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp = p2 - p1
    dl = math.radians(lng2 - lng1)
    h = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.asin(math.sqrt(h))


# ---------------------------------------------------------------- 网络
def http_get_json(url, retries=3):
    last = None
    for i in range(retries):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "lbs-poi-crawler/1.0"})
            with urllib.request.urlopen(req, timeout=20) as resp:
                return json.loads(resp.read().decode("utf-8"))
        except Exception as e:  # noqa: BLE001
            last = e
            time.sleep(1.2 * (i + 1))
    raise RuntimeError(f"网络请求失败: {last}")


class KeyPool:
    def __init__(self, keys):
        if not keys:
            raise SystemExit("没有可用的 Key：--key 或环境变量 AMAP_WS_KEY")
        self.keys = keys
        self.idx = 0

    def next(self):
        k = self.keys[self.idx % len(self.keys)]
        self.idx += 1
        return k


class Rect:
    __slots__ = ("min_lat", "max_lat", "min_lng", "max_lng")

    def __init__(self, min_lat, max_lat, min_lng, max_lng):
        self.min_lat, self.max_lat = min_lat, max_lat
        self.min_lng, self.max_lng = min_lng, max_lng

    def split(self):
        mlat = (self.min_lat + self.max_lat) / 2
        mlng = (self.min_lng + self.max_lng) / 2
        return [
            Rect(self.min_lat, mlat, self.min_lng, mlng),
            Rect(self.min_lat, mlat, mlng, self.max_lng),
            Rect(mlat, self.max_lat, self.min_lng, mlng),
            Rect(mlat, self.max_lat, mlng, self.max_lng),
        ]


def query_page(pool, rect, page, types, sleep=0.25):
    """一次 polygon 检索。返回 (pois, count)。"""
    polygon = f"{rect.min_lng:.6f},{rect.max_lat:.6f}|{rect.max_lng:.6f},{rect.min_lat:.6f}"
    attempts = 0
    while attempts < 6:
        attempts += 1
        params = {
            "key": pool.next(),
            "polygon": polygon,
            "types": types,
            "offset": str(PAGE_SIZE),
            "page": str(page),
            "extensions": "base",
            "output": "json",
        }
        url = API + "?" + urllib.parse.urlencode(params)
        data = http_get_json(url)
        info = data.get("info", "")
        if data.get("status") == "1":
            pois = data.get("pois") or []
            try:
                count = int(data.get("count") or 0)
            except (TypeError, ValueError):
                count = 0
            return pois, count
        # QPS 超限：退避后重试（不换 Key，Key 是好的）
        if info == "CUQPS_HAS_EXCEEDED_THE_LIMIT":
            backoff = 1.0 * attempts
            log(f"  ! QPS 超限，等待 {backoff:.0f}s 重试")
            time.sleep(backoff)
            continue
        # 配额耗尽 / Key 失效：换下一个 Key；全都没用就明确报错
        if info in ("DAILY_QUERY_OVER_LIMIT", "USER_KEY_RECYCLED", "INVALID_USER_KEY"):
            log(f"  ! {info}，换 Key 重试")
            time.sleep(0.3)
            continue
        raise RuntimeError(f"高德返回错误: {info} ({data.get('infocode')})")
    raise RuntimeError("所有 Key 都不可用（配额耗尽或 Key 无效）")


def fetch_cell(pool, rect, types, max_items, sleep):
    """返回 (pois, total, need_split)。

    先探第 1 页：count 超上限就直接回报让上层拆分，省掉剩下的空翻页。
    这样每个内部节点只花 1 次请求，请求量从 O(页数) 降到 O(格子数)。
    """
    first, total = query_page(pool, rect, 1, types, sleep)
    if total > max_items:
        return {}, total, True
    got = {}
    for p in first:
        pid = p.get("id") or f"{p.get('name')}@{p.get('location')}"
        got[pid] = p
    page = 2
    max_pages = max(1, math.ceil(max_items / PAGE_SIZE))
    while len(first) == PAGE_SIZE and page <= max_pages:
        time.sleep(sleep)
        pois, _ = query_page(pool, rect, page, types, sleep)
        for p in pois:
            pid = p.get("id") or f"{p.get('name')}@{p.get('location')}"
            got[pid] = p
        if len(pois) < PAGE_SIZE:
            break
        page += 1
    return got, total, False


def crawl(pool, rect, depth, args, out):
    if depth > args.max_depth:
        return
    got, total, need_split = fetch_cell(pool, rect, args.types, args.max_items, args.sleep)
    if need_split and depth < args.max_depth:
        # 一格超过上限 → 拆四块递归，保证 5km 内不漏店
        log(f"  {'  ' * depth}拆深度 {depth}：{total} 条 > {args.max_items}")
        for sub in rect.split():
            crawl(pool, sub, depth + 1, args, out)
        return
    out.update(got)


def main():
    ap = argparse.ArgumentParser(description="高德 POI 采集（Web 服务 API）")
    ap.add_argument("--key", default=os.getenv("AMAP_WS_KEY", ""),
                    help="Web 服务 Key，可多个用逗号分隔；也可用环境变量 AMAP_WS_KEY")
    ap.add_argument("--center", default=f"{DEFAULT_CENTER[0]},{DEFAULT_CENTER[1]}",
                    help="中心点 lng,lat，默认广州塔")
    ap.add_argument("--radius", type=int, default=5000, help="半径（米），默认 5000")
    ap.add_argument("--types", default="050000", help="POI 类型，默认 050000 餐饮服务")
    ap.add_argument("--max-items", type=int, default=200, help="单格上限，超过就拆分")
    ap.add_argument("--max-depth", type=int, default=8, help="四叉树最大深度")
    ap.add_argument("--sleep", type=float, default=0.25, help="每次请求间隔秒")
    ap.add_argument("--out", default="tools/poi.csv", help="输出 CSV 路径")
    args = ap.parse_args()

    keys = [k.strip() for k in args.key.split(",") if k.strip()]
    pool = KeyPool(keys)

    try:
        c_lng, c_lat = [float(x) for x in args.center.split(",")]
    except ValueError:
        raise SystemExit("--center 格式应为 lng,lat")
    d_lat = args.radius / M_PER_DEG
    d_lng = args.radius / (M_PER_DEG * math.cos(math.radians(c_lat)))
    root = Rect(c_lat - d_lat, c_lat + d_lat, c_lng - d_lng, c_lng + d_lng)

    log(f"采集中心 ({c_lat:.5f}, {c_lng:.5f}) 半径 {args.radius}m，类型 {args.types}")
    pois = {}
    crawl(pool, root, 0, args, pois)
    log(f"去重后 POI {len(pois)} 条")

    rows = []
    for p in pois.values():
        loc = (p.get("location") or "").split(",")
        if len(loc) != 2:
            continue
        try:
            g_lng, g_lat = float(loc[0]), float(loc[1])
        except ValueError:
            continue
        w_lng, w_lat = gcj02_to_wgs84(g_lng, g_lat)
        dist = haversine_m(c_lat, c_lng, w_lat, w_lng)
        if dist > args.radius * 1.35:
            continue
        name = (p.get("name") or "").strip()
        if not name:
            continue
        rows.append({
            "name": name,
            "address": (p.get("address") or "").strip(),
            "type": (p.get("type") or "").strip(),
            "typecode": (p.get("typecode") or "").strip(),
            "lng": f"{w_lng:.6f}",
            "lat": f"{w_lat:.6f}",
            "gcj_lng": f"{g_lng:.6f}",
            "gcj_lat": f"{g_lat:.6f}",
            "distance_m": f"{dist:.0f}",
        })
    rows.sort(key=lambda r: float(r["distance_m"]))

    os.makedirs(os.path.dirname(os.path.abspath(args.out)) or ".", exist_ok=True)
    with open(args.out, "w", newline="", encoding="utf-8-sig") as f:
        writer = csv.DictWriter(f, fieldnames=["name", "address", "type", "typecode",
                                               "lng", "lat", "gcj_lng", "gcj_lat", "distance_m"])
        writer.writeheader()
        writer.writerows(rows)
    log(f"已写出 {len(rows)} 行 → {args.out}（坐标 WGS-84，gcj_* 为原始火星坐标备查）")


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    main()
