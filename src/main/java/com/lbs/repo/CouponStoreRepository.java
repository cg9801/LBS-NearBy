package com.lbs.repo;

import com.lbs.entity.CouponStore;
import com.lbs.vo.CouponStoreCountRow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface CouponStoreRepository extends JpaRepository<CouponStore, CouponStore.PK> {

    List<CouponStore> findByCouponId(Long couponId);

    void deleteByCouponId(Long couponId);

    /** 每张券挂了几个可用门店，前端用来标「N 店通用」 */
    @Query(value = """
            SELECT cs.coupon_id AS couponId, COUNT(*) AS storeCount
            FROM coupon_store cs
            WHERE cs.coupon_id IN (:couponIds)
            GROUP BY cs.coupon_id
            """, nativeQuery = true)
    List<CouponStoreCountRow> countStoresByCouponIds(@Param("couponIds") Collection<Long> couponIds);
}
