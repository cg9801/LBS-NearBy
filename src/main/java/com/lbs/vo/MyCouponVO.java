package com.lbs.vo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 我的券（C 端「我的」页单条） */
public record MyCouponVO(
        Long id,
        Long couponId,
        String title,
        String type,
        BigDecimal thresholdAmount,
        BigDecimal discountAmount,
        BigDecimal discountRate,
        LocalDate validFrom,
        LocalDate validTo,
        Integer remainingStock,
        String couponStatus,
        String userStatus,
        LocalDateTime claimedAt,
        Long claimedStoreId,
        String claimedStoreName,
        int storeCount,
        Long nearestStoreId,
        String nearestStoreName,
        Integer nearestDistanceMeters,
        boolean usable,
        boolean expired
) {
}
