package com.lbs.service;

import com.lbs.common.GeoUtils;
import com.lbs.repo.CouponStoreRepository;
import com.lbs.repo.UserCouponRepository;
import com.lbs.vo.CouponStoreCountRow;
import com.lbs.vo.MyCouponNearestRow;
import com.lbs.vo.MyCouponRow;
import com.lbs.vo.MyCouponSummary;
import com.lbs.vo.MyCouponVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 我的券：领了什么、哪些现在能用、各还剩多少张。
 *
 * 下架 / 过期的券也返回（用户有权知道自己领过），靠 usable / expired 两个标记区分，
 * 前端按 tab 过滤，不用为三种状态各调一次接口。
 */
@Service
public class MyCouponService {

    private final UserCouponRepository userCouponRepo;
    private final CouponStoreRepository couponStoreRepo;

    public MyCouponService(UserCouponRepository userCouponRepo, CouponStoreRepository couponStoreRepo) {
        this.userCouponRepo = userCouponRepo;
        this.couponStoreRepo = couponStoreRepo;
    }

    @Transactional(readOnly = true)
    public MyCouponSummary myCoupons(String userId, Double lat, Double lng) {
        if (userId == null || userId.isBlank()) {
            return new MyCouponSummary(0, 0, 0, List.of());
        }
        List<MyCouponRow> rows = userCouponRepo.findMyCoupons(userId);
        if (rows.isEmpty()) {
            return new MyCouponSummary(0, 0, 0, List.of());
        }

        List<Long> couponIds = rows.stream().map(MyCouponRow::getCouponId).distinct().toList();

        // 每张券的「最近可用门店」：只在有坐标时算，没坐标就不显示距离
        Map<Long, MyCouponNearestRow> nearestByCoupon = new HashMap<>();
        if (lat != null && lng != null) {
            GeoUtils.validate(lat, lng, 5000);
            for (MyCouponNearestRow r : userCouponRepo.findNearestStores(couponIds, lat, lng)) {
                nearestByCoupon.put(r.getCouponId(), r);
            }
        }

        Map<Long, Integer> storeCountByCoupon = new HashMap<>();
        for (CouponStoreCountRow r : couponStoreRepo.countStoresByCouponIds(couponIds)) {
            storeCountByCoupon.put(r.getCouponId(), r.getStoreCount());
        }

        LocalDate today = LocalDate.now();
        List<MyCouponVO> list = rows.stream().map(row -> {
            boolean expired = today.isAfter(row.getValidTo());
            boolean usable = !expired
                    && "ONLINE".equals(row.getCouponStatus())
                    && "UNUSED".equals(row.getUserStatus());
            MyCouponNearestRow nearest = nearestByCoupon.get(row.getCouponId());
            return new MyCouponVO(
                    row.getId(), row.getCouponId(), row.getTitle(), row.getType(),
                    row.getThresholdAmount(), row.getDiscountAmount(), row.getDiscountRate(),
                    row.getValidFrom(), row.getValidTo(), row.getRemainingStock(),
                    row.getCouponStatus(), row.getUserStatus(), row.getClaimedAt(),
                    row.getClaimedStoreId(), row.getClaimedStoreName(),
                    storeCountByCoupon.getOrDefault(row.getCouponId(), 0),
                    nearest == null ? null : nearest.getStoreId(),
                    nearest == null ? null : nearest.getStoreName(),
                    nearest == null ? null : nearest.getDistanceM(),
                    usable, expired);
        }).toList();

        int usableCount = (int) list.stream().filter(MyCouponVO::usable).count();
        int expiredCount = (int) list.stream().filter(MyCouponVO::expired).count();
        return new MyCouponSummary(list.size(), usableCount, expiredCount, list);
    }
}
