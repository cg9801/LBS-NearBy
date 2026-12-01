package com.lbs.service;

import com.lbs.common.GeoUtils;
import com.lbs.entity.Store;
import com.lbs.repo.CouponProductRepository;
import com.lbs.repo.CouponRepository;
import com.lbs.repo.CouponStoreRepository;
import com.lbs.repo.StoreRepository;
import com.lbs.repo.UserCouponRepository;
import com.lbs.vo.NearbyStoreRow;
import com.lbs.vo.ProductByCouponRow;
import com.lbs.vo.StoreCardVO;
import com.lbs.vo.StoreCouponRow;
import com.lbs.vo.UserClaimRow;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * C 端附近查询：门店（地图 marker）+ 商家聚合卡片。
 *
 * 两段式：① bbox 粗筛 + Haversine 精算 -> 附近门店；② store_id IN (...) -> 这些店的可领券。
 * 不做券级去重：一券多店时，该券在每家可用门店的卡片里各出现一次（§4.3）。
 *
 * 限领口径：按 (user_id, coupon_id)，所以「一张券全店通用，领 1 次就够」。
 * 卡片里同时给出「几店通用」和「你在哪家店领的」，避免用户误以为领了多张。
 */
@Service
public class NearbyService {

    private static final int WALK_M_PER_MIN = 80;
    private static final int PRODUCTS_PER_STORE = 2;

    private final CouponRepository couponRepo;
    private final CouponStoreRepository couponStoreRepo;
    private final StoreRepository storeRepo;
    private final UserCouponRepository userCouponRepo;
    private final CouponProductRepository couponProductRepo;

    public NearbyService(CouponRepository couponRepo, CouponStoreRepository couponStoreRepo,
                         StoreRepository storeRepo, UserCouponRepository userCouponRepo,
                         CouponProductRepository couponProductRepo) {
        this.couponRepo = couponRepo;
        this.couponStoreRepo = couponStoreRepo;
        this.storeRepo = storeRepo;
        this.userCouponRepo = userCouponRepo;
        this.couponProductRepo = couponProductRepo;
    }

    /** 地图 marker 数据源：范围内所有营业门店（不看有没有券） */
    @Transactional(readOnly = true)
    public List<NearbyStoreRow> nearbyStores(double lat, double lng, double radius, String category) {
        GeoUtils.validate(lat, lng, radius);
        double[] b = GeoUtils.bbox(lat, lng, radius);
        List<NearbyStoreRow> rows = storeRepo.findNearbyStores(lat, lng,
                b[0], b[1], b[2], b[3], radius);
        if (category == null || category.isBlank() || "ALL".equals(category)) {
            return rows;
        }
        return rows.stream().filter(r -> category.equals(r.getCategory())).toList();
    }

    /** 商家聚合列表：只保留「有可领券」的门店 */
    @Transactional(readOnly = true)
    public List<StoreCardVO> storeCards(double lat, double lng, double radius,
                                        String category, String sort, String userId) {
        List<NearbyStoreRow> stores = nearbyStores(lat, lng, radius, category);
        if (stores.isEmpty()) {
            return List.of();
        }

        List<Long> storeIds = stores.stream().map(NearbyStoreRow::getId).toList();
        List<StoreCouponRow> couponRows = couponRepo.findCouponsByStoreIds(storeIds);
        if (couponRows.isEmpty()) {
            return List.of();
        }

        Map<Long, List<StoreCouponRow>> couponsByStore = new HashMap<>();
        Set<Long> couponIds = new LinkedHashSet<>();
        for (StoreCouponRow row : couponRows) {
            couponsByStore.computeIfAbsent(row.getStoreId(), k -> new ArrayList<>()).add(row);
            couponIds.add(row.getId());
        }

        // 我已领过的券 + 在哪家店领的
        Map<Long, Long> claimedStoreByCoupon = new HashMap<>();
        Set<Long> claimedCouponIds = new HashSet<>();
        Map<Long, String> storeNameById = new HashMap<>();
        if (userId != null && !userId.isBlank()) {
            for (UserClaimRow claim : userCouponRepo.findClaims(userId, couponIds)) {
                // store_id 允许为 NULL（领券时没带坐标），不能拿它当「已领取」的判据
                claimedCouponIds.add(claim.getCouponId());
                claimedStoreByCoupon.put(claim.getCouponId(), claim.getStoreId());
            }
            if (!claimedStoreByCoupon.isEmpty()) {
                Set<Long> claimedStoreIds = new HashSet<>(claimedStoreByCoupon.values());
                claimedStoreIds.remove(null);
                if (!claimedStoreIds.isEmpty()) {
                    for (Store s : storeRepo.findAllById(claimedStoreIds)) {
                        storeNameById.put(s.getId(), s.getName());
                    }
                }
            }
        }

        // 券挂了几家门店 -> 「N 店通用」
        Map<Long, Integer> storeCountByCoupon = new HashMap<>();
        for (var row : couponStoreRepo.countStoresByCouponIds(couponIds)) {
            storeCountByCoupon.put(row.getCouponId(), row.getStoreCount());
        }

        // 券 -> 可用商品（每店最多展示 2 个）
        Map<Long, List<ProductByCouponRow>> productsByCoupon = new HashMap<>();
        for (ProductByCouponRow p : couponProductRepo.findProductsByCouponIds(couponIds)) {
            productsByCoupon.computeIfAbsent(p.getCouponId(), k -> new ArrayList<>()).add(p);
        }

        List<StoreCardVO> cards = new ArrayList<>();
        for (NearbyStoreRow s : stores) {
            List<StoreCouponRow> rows = couponsByStore.get(s.getId());
            if (rows == null || rows.isEmpty()) {
                continue;   // 无券门店不出现（§16 Step 3）
            }
            cards.add(toCard(s, rows, claimedCouponIds, claimedStoreByCoupon, storeNameById, storeCountByCoupon, productsByCoupon));
        }

        if ("couponCount".equals(sort)) {
            cards.sort(Comparator.comparingInt((StoreCardVO c) -> c.coupons().size()).reversed()
                    .thenComparingLong(StoreCardVO::distanceMeters));
        }
        // 默认已是距离升序（SQL ORDER BY distanceM ASC）
        return cards;
    }

    private StoreCardVO toCard(NearbyStoreRow s, List<StoreCouponRow> rows,
                               Set<Long> claimedCouponIds,
                               Map<Long, Long> claimedStoreByCoupon,
                               Map<Long, String> storeNameById,
                               Map<Long, Integer> storeCountByCoupon,
                               Map<Long, List<ProductByCouponRow>> productsByCoupon) {
        long distance = s.getDistanceM() == null ? 0L : Math.round(s.getDistanceM());
        int walk = (int) Math.ceil(distance / (double) WALK_M_PER_MIN);

        List<StoreCardVO.CouponBrief> coupons = rows.stream()
                .map(r -> {
                    Long claimedStoreId = claimedStoreByCoupon.get(r.getId());
                    boolean claimed = claimedCouponIds.contains(r.getId());
                    return new StoreCardVO.CouponBrief(
                            r.getId(), r.getTitle(), r.getType(),
                            r.getThresholdAmount(), r.getDiscountAmount(), r.getDiscountRate(),
                            r.getRemainingStock(),
                            claimed,
                            storeCountByCoupon.getOrDefault(r.getId(), 1),
                            claimedStoreId,
                            claimedStoreId == null ? null : storeNameById.get(claimedStoreId));
                })
                .toList();

        // 该店可领券关联的商品：优先展示与门店同品类的，不足再补其它，最多 2 个
        List<StoreCardVO.ProductBrief> products = pickProducts(s.getCategory(), rows, productsByCoupon);

        return new StoreCardVO(
                new StoreCardVO.StoreBrief(s.getId(), s.getName(), s.getAddress(), s.getCategory(),
                        s.getRating(), s.getLat().doubleValue(), s.getLng().doubleValue()),
                distance, walk, coupons, products);
    }

    /** 按门店品类优先挑商品：咖啡店不会挂出炸鸡桶 */
    private List<StoreCardVO.ProductBrief> pickProducts(String storeCategory,
                                                        List<StoreCouponRow> rows,
                                                        Map<Long, List<ProductByCouponRow>> productsByCoupon) {
        LinkedHashMap<Long, StoreCardVO.ProductBrief> matched = new LinkedHashMap<>();
        LinkedHashMap<Long, StoreCardVO.ProductBrief> others = new LinkedHashMap<>();
        for (StoreCouponRow r : rows) {
            for (ProductByCouponRow p : productsByCoupon.getOrDefault(r.getId(), List.of())) {
                StoreCardVO.ProductBrief brief = new StoreCardVO.ProductBrief(p.getId(), p.getName(), p.getPrice());
                if (storeCategory != null && storeCategory.equals(p.getCategory())) {
                    matched.putIfAbsent(p.getId(), brief);
                } else {
                    others.putIfAbsent(p.getId(), brief);
                }
            }
        }
        List<StoreCardVO.ProductBrief> out = new ArrayList<>(matched.values());
        for (StoreCardVO.ProductBrief brief : others.values()) {
            if (out.size() >= PRODUCTS_PER_STORE) {
                break;
            }
            out.add(brief);
        }
        return out.size() > PRODUCTS_PER_STORE ? out.subList(0, PRODUCTS_PER_STORE) : out;
    }
}
