package com.lbs.service;

import com.lbs.common.BizException;
import com.lbs.entity.CouponStore;
import com.lbs.entity.Store;
import com.lbs.entity.UserCoupon;
import com.lbs.repo.CouponRepository;
import com.lbs.repo.CouponStoreRepository;
import com.lbs.repo.StoreRepository;
import com.lbs.repo.UserCouponRepository;
import com.lbs.vo.CouponStatusRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 领券：并发、幂等、限领（§6）
 *
 * 正确性靠两层数据库硬约束：
 *   ① UPDATE ... WHERE remaining_stock > 0 AND status='ONLINE' AND 时间窗 —— 原子扣减，affected=0 即失败
 *   ② uk_user_coupon (user_id, coupon_id) 唯一索引 —— 并发重复领取的最终防线
 * 应用层「先查再插」一律不做。
 */
@Service
public class ClaimService {

    private static final Logger log = LoggerFactory.getLogger(ClaimService.class);

    private final CouponRepository couponRepo;
    private final CouponStoreRepository couponStoreRepo;
    private final StoreRepository storeRepo;
    private final UserCouponRepository userCouponRepo;

    public ClaimService(CouponRepository couponRepo, CouponStoreRepository couponStoreRepo,
                        StoreRepository storeRepo, UserCouponRepository userCouponRepo) {
        this.couponRepo = couponRepo;
        this.couponStoreRepo = couponStoreRepo;
        this.storeRepo = storeRepo;
        this.userCouponRepo = userCouponRepo;
    }

    @Transactional(rollbackFor = Exception.class)
    public void claim(String userId, long couponId, Double lat, Double lng) {
        if (userId == null || userId.isBlank()) {
            throw new BizException(400, "缺少用户标识，请提供 X-User-Id 请求头");
        }
        // 券不存在 → 404；其余业务状态一律以 UPDATE 的 affected rows 为准
        couponRepo.findById(couponId).orElseThrow(() -> new BizException(404, "券不存在"));

        // 领取时最近可用门店，仅作记录；没传坐标就存 null，不凭空造
        Long nearestStoreId = resolveNearestStore(couponId, lat, lng);

        // ① 原子扣库存（业务条件已进 WHERE）
        if (couponRepo.decreaseStock(couponId) == 0) {
            throw failedReason(couponId);
        }

        // ② 插领取记录，唯一索引兜底；冲突抛异常 → 整个事务回滚（库存自动恢复）
        try {
            userCouponRepo.saveAndFlush(new UserCoupon(userId, couponId, nearestStoreId));
        } catch (DataIntegrityViolationException e) {
            String msg = rootMessage(e);
            // 只有唯一键 uk_user_coupon 才映射「已领取」，
            // 其它约束冲突（如后台绑门店插了重复 store_id）必须原样走 5000，不能被误报
            if (msg.contains("uk_user_coupon")) {
                throw new BizException(4001, "您已领取过该券");
            }
            throw e;
        }
    }

    /** 区分 4002 抢光 / 4003 下架 / 4004 不在时间窗 */
    private BizException failedReason(long couponId) {
        CouponStatusRow s = couponRepo.findStatusSnapshot(couponId)
                .orElseThrow(() -> new BizException(404, "券不存在"));
        if (!"ONLINE".equals(s.getStatus())) {
            return new BizException(4003, "券已下架");
        }
        LocalDateTime now = LocalDateTime.now();
        if (now.isBefore(s.getClaimStartAt()) || now.isAfter(s.getClaimEndAt())) {
            return new BizException(4004, "不在领取时间");
        }
        if (s.getRemainingStock() == null || s.getRemainingStock() <= 0) {
            return new BizException(4002, "已抢光");
        }
        // 理论上到不了：UPDATE 失败但状态看起来都正常（并发下库存刚好被抢完）
        return new BizException(4002, "已抢光");
    }

    /** 该券所有可用门店里离 (lat,lng) 最近的一家；缺坐标返回 null */
    private Long resolveNearestStore(long couponId, Double lat, Double lng) {
        if (lat == null || lng == null) {
            return null;
        }
        List<Long> storeIds = couponStoreRepo.findByCouponId(couponId).stream()
                .map(CouponStore::getStoreId).toList();
        if (storeIds.isEmpty()) {
            return null;
        }
        Map<Long, Store> stores = storeRepo.findAllById(storeIds).stream()
                .collect(Collectors.toMap(Store::getId, Function.identity()));
        return stores.values().stream()
                .map(s -> Map.entry(s.getId(), haversine(lat, lng,
                        s.getLat().doubleValue(), s.getLng().doubleValue())))
                .min(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse(null);
    }

    private static double haversine(double lat1, double lng1, double lat2, double lng2) {
        double p = Math.PI / 180;
        double dLat = (lat2 - lat1) * p;
        double dLng = (lng2 - lng1) * p;
        double a = Math.pow(Math.sin(dLat / 2), 2)
                + Math.cos(lat1 * p) * Math.cos(lat2 * p) * Math.pow(Math.sin(dLng / 2), 2);
        return 2 * 6371000 * Math.asin(Math.sqrt(a));
    }

    private static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null) {
            t = t.getCause();
        }
        return Objects.toString(t.getMessage(), "");
    }
}
