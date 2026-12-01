package com.lbs.vo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 管理端券列表投影（native query 直接映射，避免 N+1）
 */
public interface AdminCouponRow {

    Long getId();

    String getTitle();

    String getType();

    BigDecimal getThresholdAmount();

    BigDecimal getDiscountAmount();

    BigDecimal getDiscountRate();

    Integer getTotalStock();

    Integer getRemainingStock();

    LocalDateTime getClaimStartAt();

    LocalDateTime getClaimEndAt();

    LocalDate getValidFrom();

    LocalDate getValidTo();

    String getStatus();

    String getDescription();

    Integer getStoreCount();

    Integer getProductCount();

    Integer getClaimedCount();
}
