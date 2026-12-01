package com.lbs.vo;

import java.math.BigDecimal;

/** 「门店 -> 本店可领券」行投影 */
public interface StoreCouponRow {

    Long getStoreId();

    Long getId();

    String getTitle();

    String getType();

    BigDecimal getThresholdAmount();

    BigDecimal getDiscountAmount();

    BigDecimal getDiscountRate();

    Integer getRemainingStock();
}
