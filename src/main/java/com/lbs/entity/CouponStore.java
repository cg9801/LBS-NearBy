package com.lbs.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;

/** 券 × 可用门店 */
@Entity
@Table(name = "coupon_store")
@IdClass(CouponStore.PK.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class CouponStore {

    @Id
    @Column(name = "coupon_id")
    private Long couponId;

    @Id
    @Column(name = "store_id")
    private Long storeId;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class PK implements Serializable {
        private Long couponId;
        private Long storeId;
    }
}
