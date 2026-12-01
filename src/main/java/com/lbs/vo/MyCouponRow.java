package com.lbs.vo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 「我的券」行投影：user_coupon + coupon 的基础信息 */
public interface MyCouponRow {

    Long getId();

    Long getCouponId();

    String getTitle();

    String getType();

    BigDecimal getThresholdAmount();

    BigDecimal getDiscountAmount();

    BigDecimal getDiscountRate();

    LocalDate getValidFrom();

    LocalDate getValidTo();

    Integer getRemainingStock();

    String getCouponStatus();

    String getUserStatus();

    LocalDateTime getClaimedAt();

    Long getClaimedStoreId();

    String getClaimedStoreName();
}
