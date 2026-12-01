package com.lbs.repo;

import com.lbs.entity.Coupon;
import com.lbs.vo.AdminCouponRow;
import com.lbs.vo.CouponStatusRow;
import com.lbs.vo.StoreCouponRow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CouponRepository extends JpaRepository<Coupon, Long> {

    /**
     * 管理端券列表：带门店数 / 商品数 / 已领数。
     * native query + 标量子查询，避免一条券一次 count 的 N+1。
     */
    @Query(value = """
            SELECT c.id, c.title, c.type, c.threshold_amount, c.discount_amount, c.discount_rate,
                   c.total_stock, c.remaining_stock, c.claim_start_at, c.claim_end_at,
                   c.valid_from, c.valid_to, c.status, c.description,
                   (SELECT COUNT(*) FROM coupon_store cs WHERE cs.coupon_id = c.id)   AS store_count,
                   (SELECT COUNT(*) FROM coupon_product cp WHERE cp.coupon_id = c.id) AS product_count,
                   (SELECT COUNT(*) FROM user_coupon uc WHERE uc.coupon_id = c.id)    AS claimed_count
            FROM coupon c
            WHERE (:keyword IS NULL OR c.title LIKE CONCAT('%', :keyword, '%'))
              AND (:status  IS NULL OR c.status = :status)
            ORDER BY c.id ASC
            """, nativeQuery = true)
    List<AdminCouponRow> searchForAdmin(@Param("keyword") String keyword, @Param("status") String status);

    /**
     * 商家聚合第二段：这些门店各自可领的券。
     * 不做券级去重 —— 一券多店本就应该在每家店各出现一次（§4.3）。
     */
    @Query(value = """
            SELECT cs.store_id            AS storeId,
                   c.id                   AS id,
                   c.title                AS title,
                   c.type                 AS type,
                   c.threshold_amount     AS thresholdAmount,
                   c.discount_amount      AS discountAmount,
                   c.discount_rate        AS discountRate,
                   c.remaining_stock      AS remainingStock
            FROM coupon_store cs
            JOIN coupon c ON c.id = cs.coupon_id
            WHERE cs.store_id IN (:storeIds)
              AND c.status = 'ONLINE'
              AND c.remaining_stock > 0
              AND NOW() BETWEEN c.claim_start_at AND c.claim_end_at
            ORDER BY cs.store_id, c.id
            """, nativeQuery = true)
    List<StoreCouponRow> findCouponsByStoreIds(@Param("storeIds") Collection<Long> storeIds);

    /**
     * 原子扣库存：affected rows 就是唯一真相。
     * 业务条件必须也进 WHERE —— 否则「判断 ONLINE 之后、UPDATE 之前」管理员下架/过期，
     * 已下架或过期的券照样被领走（P0#4）。
     */
    @Modifying
    @Query(value = """
            UPDATE coupon
               SET remaining_stock = remaining_stock - 1
             WHERE id = :id
               AND remaining_stock > 0
               AND status = 'ONLINE'
               AND NOW() BETWEEN claim_start_at AND claim_end_at
            """, nativeQuery = true)
    int decreaseStock(@Param("id") long id);

    /** 扣失败后回查一次，区分是抢光 / 下架 / 不在时间窗 */
    @Query(value = """
            SELECT status            AS status,
                   remaining_stock   AS remainingStock,
                   claim_start_at    AS claimStartAt,
                   claim_end_at      AS claimEndAt
              FROM coupon WHERE id = :id
            """, nativeQuery = true)
    Optional<CouponStatusRow> findStatusSnapshot(@Param("id") long id);
}
