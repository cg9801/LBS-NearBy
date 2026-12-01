package com.lbs.vo;

import java.math.BigDecimal;

/** 「券 -> 可用商品」行投影 */
public interface ProductByCouponRow {

    Long getCouponId();

    Long getId();

    String getName();

    BigDecimal getPrice();

    String getCategory();
}
