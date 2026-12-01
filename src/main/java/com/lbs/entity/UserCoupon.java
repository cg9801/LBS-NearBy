package com.lbs.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/** 领取记录：唯一索引 (user_id, coupon_id) 做「每人限领 1 张」的最终防线 */
@Entity
@Table(name = "user_coupon")
@Getter
@Setter
public class UserCoupon {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, length = 64)
    private String userId;

    @Column(name = "coupon_id", nullable = false)
    private Long couponId;

    /** 领取时最近可用门店，仅记录，拿不到坐标就存 null */
    @Column(name = "store_id")
    private Long storeId;

    @Column(nullable = false, length = 16)
    private String status = "UNUSED";

    @Column(name = "claimed_at", insertable = false, updatable = false)
    private LocalDateTime claimedAt;

    public UserCoupon() {
    }

    public UserCoupon(String userId, Long couponId, Long storeId) {
        this.userId = userId;
        this.couponId = couponId;
        this.storeId = storeId;
        this.status = "UNUSED";
    }
}
