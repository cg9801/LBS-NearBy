package com.lbs.repo;

import com.lbs.entity.UserCoupon;
import com.lbs.vo.MyCouponNearestRow;
import com.lbs.vo.MyCouponRow;
import com.lbs.vo.UserClaimRow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface UserCouponRepository extends JpaRepository<UserCoupon, Long> {

    boolean existsByUserIdAndCouponId(String userId, Long couponId);

    /** 批量取「我领过的券 + 在哪家店领的」，内存打标 claimed */
    @Query("""
            SELECT uc.couponId AS couponId, uc.storeId AS storeId
            FROM UserCoupon uc
            WHERE uc.userId = :userId AND uc.couponId IN :couponIds
            """)
    List<UserClaimRow> findClaims(@Param("userId") String userId,
                                  @Param("couponIds") Collection<Long> couponIds);

    /** 「我的券」列表：领取记录 + 券本身的信息（下架/过期的券也要能看到，所以不过滤） */
    @Query(value = """
            SELECT uc.id               AS id,
                   uc.coupon_id        AS couponId,
                   c.title             AS title,
                   c.type              AS type,
                   c.threshold_amount  AS thresholdAmount,
                   c.discount_amount   AS discountAmount,
                   c.discount_rate     AS discountRate,
                   c.valid_from        AS validFrom,
                   c.valid_to          AS validTo,
                   c.remaining_stock   AS remainingStock,
                   c.status            AS couponStatus,
                   uc.status           AS userStatus,
                   uc.claimed_at       AS claimedAt,
                   uc.store_id         AS claimedStoreId,
                   s2.name             AS claimedStoreName
            FROM user_coupon uc
            JOIN coupon c ON c.id = uc.coupon_id
            LEFT JOIN store s2 ON s2.id = uc.store_id
            WHERE uc.user_id = :userId
            ORDER BY uc.claimed_at DESC, uc.id DESC
            """, nativeQuery = true)
    List<MyCouponRow> findMyCoupons(@Param("userId") String userId);

    /**
     * 这批券各自的「最近可用门店」。
     * 窗口函数按券分组取距离最小的那家（rn=1），一次查完，避免每张券一次查询。
     */
    @Query(value = """
            SELECT t.coupon_id  AS couponId,
                   t.store_id   AS storeId,
                   t.store_name AS storeName,
                   t.distance_m AS distanceM
            FROM (
              SELECT cs.coupon_id,
                     s.id   AS store_id,
                     s.name AS store_name,
                     ROUND(6371000 * 2 * ASIN(SQRT(
                       POW(SIN(RADIANS(s.lat - :lat) / 2), 2) +
                       COS(RADIANS(:lat)) * COS(RADIANS(s.lat)) *
                       POW(SIN(RADIANS(s.lng - :lng) / 2), 2)
                     ))) AS distance_m,
                     ROW_NUMBER() OVER (PARTITION BY cs.coupon_id ORDER BY
                       ROUND(6371000 * 2 * ASIN(SQRT(
                         POW(SIN(RADIANS(s.lat - :lat) / 2), 2) +
                         COS(RADIANS(:lat)) * COS(RADIANS(s.lat)) *
                         POW(SIN(RADIANS(s.lng - :lng) / 2), 2)
                       ))) ASC) AS rn
              FROM coupon_store cs
              JOIN store s ON s.id = cs.store_id
              WHERE cs.coupon_id IN (:couponIds) AND s.status = 1
            ) t
            WHERE t.rn = 1
            """, nativeQuery = true)
    List<MyCouponNearestRow> findNearestStores(@Param("couponIds") List<Long> couponIds,
                                               @Param("lat") double lat,
                                               @Param("lng") double lng);
}
