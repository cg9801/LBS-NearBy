package com.lbs.repo;

import com.lbs.entity.CouponProduct;
import com.lbs.vo.ProductByCouponRow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface CouponProductRepository extends JpaRepository<CouponProduct, CouponProduct.PK> {

    List<CouponProduct> findByCouponId(Long couponId);

    void deleteByCouponId(Long couponId);

    /** 商家卡片下方展示的「可用商品」（每店最多取 2 个） */
    @Query(value = """
            SELECT cp.coupon_id AS couponId,
                   p.id         AS id,
                   p.name       AS name,
                   p.price      AS price,
                   p.category   AS category
            FROM coupon_product cp
            JOIN product p ON p.id = cp.product_id
            WHERE cp.coupon_id IN (:couponIds)
              AND p.status = 1
            ORDER BY cp.coupon_id, p.id
            """, nativeQuery = true)
    List<ProductByCouponRow> findProductsByCouponIds(@Param("couponIds") Collection<Long> couponIds);
}
