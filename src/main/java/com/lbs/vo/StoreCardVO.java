package com.lbs.vo;

import java.math.BigDecimal;
import java.util.List;

/**
 * C 端「商家聚合」卡片：一家店一张卡，卡内挂该店可领的券与可用商品。
 * 一券多店时，该券会在每家可用门店的卡片里各出现一次 —— 这是预期行为（§1）。
 * 限领按 (user_id, coupon_id)，所以在一家店领过，其它店的同一张券也会是已领取。
 */
public record StoreCardVO(
        StoreBrief store,
        long distanceMeters,
        int walkMinutes,
        List<CouponBrief> coupons,
        List<ProductBrief> products
) {

    public record StoreBrief(Long id, String name, String address, String category,
                             BigDecimal rating, double lat, double lng) {
    }

    /**
     * @param storeCount      这张券挂了几家可用门店（>1 时前端标「N 店通用」）
     * @param claimedStoreId  当前用户在哪家店领的（null = 未领取）
     * @param claimedStoreName 那家店的名字，前端用它显示「已在琶洲店领取」
     */
    public record CouponBrief(Long id, String title, String type,
                              BigDecimal thresholdAmount, BigDecimal discountAmount, BigDecimal discountRate,
                              Integer remainingStock, boolean claimed,
                              int storeCount, Long claimedStoreId, String claimedStoreName) {
    }

    public record ProductBrief(Long id, String name, BigDecimal price) {
    }
}
