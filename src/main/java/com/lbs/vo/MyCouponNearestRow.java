package com.lbs.vo;

/** 「我的券」里每张券的最近可用门店（按距离取最小，窗口函数 rn=1） */
public interface MyCouponNearestRow {

    Long getCouponId();

    Long getStoreId();

    String getStoreName();

    Integer getDistanceM();
}
