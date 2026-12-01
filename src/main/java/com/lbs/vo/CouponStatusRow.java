package com.lbs.vo;

import java.time.LocalDateTime;

/** 扣库存失败后的「案发现场」快照，用来区分 4002/4003/4004 */
public interface CouponStatusRow {

    String getStatus();

    Integer getRemainingStock();

    LocalDateTime getClaimStartAt();

    LocalDateTime getClaimEndAt();
}
