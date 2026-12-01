#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""数据扩充后的接口自检（§10.1 第 4 步）。

前置：应用已启动（默认 http://localhost:8080），data.sql + seed_generated.sql 已加载。

用法：
  python tools/verify_seed.py
  python tools/verify_seed.py --base http://127.0.0.1:8081 --min-stores 50
"""

import argparse
import json
import sys
import urllib.request

GW_LAT, GW_LNG = 23.1065, 113.3245

PASS = FAIL = 0


def ok(name, cond, detail=""):
    global PASS, FAIL
    if cond:
        PASS += 1
        print(f"  [PASS] {name}  {detail}")
    else:
        FAIL += 1
        print(f"  [FAIL] {name}  {detail}")


def get(base, path):
    with urllib.request.urlopen(base + path, timeout=15) as r:
        return json.loads(r.read().decode("utf-8"))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default="http://localhost:8080")
    ap.add_argument("--lat", type=float, default=GW_LAT)
    ap.add_argument("--lng", type=float, default=GW_LNG)
    ap.add_argument("--min-stores", type=int, default=40, help="5km 内至少多少家店")
    args = ap.parse_args()
    base = args.base.rstrip("/")

    print(f"\n=== 数据扩充自检（{base}）===")
    stores = get(base, f"/api/stores/nearby?lat={args.lat}&lng={args.lng}&radius=5000")["data"]
    cards = get(base, f"/api/coupons/nearby?lat={args.lat}&lng={args.lng}&radius=5000")["data"]

    ok("门店接口有数据", len(stores) > 0, f"{len(stores)} 家")
    ok(f"5km 内门店 ≥ {args.min_stores}", len(stores) >= args.min_stores, f"{len(stores)} 家")
    ok("有可领券的门店 ≥ 40", len(cards) >= 40, f"{len(cards)} 张卡")

    dists = [c["distanceMeters"] for c in cards]
    ok("列表按距离升序", all(dists[i] <= dists[i + 1] for i in range(len(dists) - 1)),
       f"首 {dists[0]}m / 尾 {dists[-1]}m" if dists else "空")
    ok("全部卡片在 5km 内", all(d <= 5000 for d in dists), f"max={max(dists) if dists else '-'}m")

    first = cards[0]["store"]["name"] if cards else "-"
    ok("第一家是手工的广州塔店（0m）", bool(cards) and cards[0]["store"]["id"] == 1 and cards[0]["distanceMeters"] == 0,
       first)

    # 券1 挂在 1/2/3/4 店，券5 挂在棠下 4900m、车陂 5126m（不可见）
    card_by_store = {c["store"]["id"]: c for c in cards}
    ok("券1 出现在广州塔店", 1 in card_by_store and
       any(x["id"] == 1 for x in card_by_store[1]["coupons"]), "")
    ok("券5 出现在棠下店（4900m）", 6 in card_by_store and
       any(x["id"] == 5 for x in card_by_store[6]["coupons"]), "")
    ok("边界外车陂店不出现", 7 not in card_by_store, "")

    multi = max((x["storeCount"] for c in cards for x in c["coupons"]), default=0)
    ok("存在一券多店（storeCount ≥ 2）", multi >= 2, f"最大 {multi} 店通用")

    zero_prod = sum(1 for c in cards if not c["products"])
    ok("卡片商品展示基本齐全", zero_prod <= len(cards) * 0.2, f"{zero_prod}/{len(cards)} 张卡无商品")

    print(f"\n=== 结果：PASS {PASS} / FAIL {FAIL} ===")
    return 1 if FAIL else 0


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    sys.exit(main())
