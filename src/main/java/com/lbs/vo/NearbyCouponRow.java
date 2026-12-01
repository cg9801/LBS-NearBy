package com.lbs.vo;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 附近券行投影：native query 列别名必须和 getter 对应（camelCase）
 */
public interface NearbyCouponRow {

    Long getId();

    String getTitle();

    String getType();

    BigDecimal getThresholdAmount();

    BigDecimal getDiscountAmount();

    BigDecimal getDiscountRate();

    Integer getRemainingStock();

    LocalDate getValidFrom();

    LocalDate getValidTo();

    Long getNearestStoreId();

    String getNearestStoreName();

    BigDecimal getNearestStoreLat();

    BigDecimal getNearestStoreLng();

    Double getDistanceM();

    Integer getProductCount();
}
