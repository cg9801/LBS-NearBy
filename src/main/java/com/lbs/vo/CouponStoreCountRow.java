package com.lbs.vo;

/** 「券挂了几家门店」统计行，用于标「N 店通用」 */
public interface CouponStoreCountRow {

    Long getCouponId();

    Integer getStoreCount();
}
