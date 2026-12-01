package com.lbs.vo;

/** 「用户领过哪张券、在哪家店领的」行投影 */
public interface UserClaimRow {

    Long getCouponId();

    Long getStoreId();
}
