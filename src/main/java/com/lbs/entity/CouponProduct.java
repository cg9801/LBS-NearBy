package com.lbs.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;

/** 券 × 可用商品 */
@Entity
@Table(name = "coupon_product")
@IdClass(CouponProduct.PK.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class CouponProduct {

    @Id
    @Column(name = "coupon_id")
    private Long couponId;

    @Id
    @Column(name = "product_id")
    private Long productId;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class PK implements Serializable {
        private Long couponId;
        private Long productId;
    }
}
