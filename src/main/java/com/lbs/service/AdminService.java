package com.lbs.service;

import com.lbs.common.BizException;
import com.lbs.dto.CouponUpsertRequest;
import com.lbs.dto.StoreUpsertRequest;
import com.lbs.entity.Coupon;
import com.lbs.entity.CouponProduct;
import com.lbs.entity.CouponStore;
import com.lbs.entity.Store;
import com.lbs.repo.CouponProductRepository;
import com.lbs.repo.CouponRepository;
import com.lbs.repo.CouponStoreRepository;
import com.lbs.repo.ProductRepository;
import com.lbs.repo.StoreRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 管理端（B 端）写操作。
 * 绑定关系用「整体覆盖」：事务内 delete + batch insert，前端提交完整数组。
 */
@Service
public class AdminService {

    private final CouponRepository couponRepo;
    private final StoreRepository storeRepo;
    private final ProductRepository productRepo;
    private final CouponStoreRepository couponStoreRepo;
    private final CouponProductRepository couponProductRepo;

    public AdminService(CouponRepository couponRepo, StoreRepository storeRepo, ProductRepository productRepo,
                        CouponStoreRepository couponStoreRepo, CouponProductRepository couponProductRepo) {
        this.couponRepo = couponRepo;
        this.storeRepo = storeRepo;
        this.productRepo = productRepo;
        this.couponStoreRepo = couponStoreRepo;
        this.couponProductRepo = couponProductRepo;
    }

    // ---------------- 券 ----------------

    /** 券详情：编辑弹窗需要回填已绑定的门店 / 商品 id */
    @Transactional(readOnly = true)
    public CouponDetail detail(long id) {
        Coupon c = couponRepo.findById(id).orElseThrow(() -> new BizException(404, "券不存在"));
        List<Long> storeIds = couponStoreRepo.findByCouponId(id).stream()
                .map(CouponStore::getStoreId).sorted().toList();
        List<Long> productIds = couponProductRepo.findByCouponId(id).stream()
                .map(CouponProduct::getProductId).sorted().toList();
        return new CouponDetail(c, storeIds, productIds);
    }

    public record CouponDetail(Coupon coupon, List<Long> storeIds, List<Long> productIds) {
    }

    @Transactional(rollbackFor = Exception.class)
    public Long createCoupon(CouponUpsertRequest req) {
        Coupon c = new Coupon();
        apply(c, req, true);
        return couponRepo.saveAndFlush(c).getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateCoupon(long id, CouponUpsertRequest req) {
        Coupon c = couponRepo.findById(id).orElseThrow(() -> new BizException(404, "券不存在"));
        apply(c, req, false);
        couponRepo.saveAndFlush(c);
    }

    private void apply(Coupon c, CouponUpsertRequest req, boolean isNew) {
        validate(req, isNew);

        c.setTitle(req.title());
        c.setType(req.type());
        c.setThresholdAmount(req.thresholdAmount() == null ? java.math.BigDecimal.ZERO : req.thresholdAmount());
        c.setDiscountAmount(req.discountAmount());
        c.setDiscountRate(req.discountRate());
        c.setTotalStock(req.totalStock());

        // 剩余库存：新建默认等于总库存；编辑时不传就保持原值（只补库存时才传）
        int remaining = req.remainingStock() != null ? req.remainingStock()
                : (isNew ? req.totalStock() : c.getRemainingStock());
        if (remaining > req.totalStock()) {
            throw new BizException(400, "剩余库存不能大于总库存");
        }
        c.setRemainingStock(remaining);

        c.setClaimStartAt(req.claimStartAt());
        c.setClaimEndAt(req.claimEndAt());
        c.setValidFrom(req.validFrom());
        c.setValidTo(req.validTo());
        c.setStatus(req.status() == null ? "DRAFT" : req.status());
        c.setDescription(req.description());
    }

    private void validate(CouponUpsertRequest req, boolean isNew) {
        if (!req.claimStartAt().isBefore(req.claimEndAt())) {
            throw new BizException(400, "领取开始时间必须早于结束时间");
        }
        if (req.validFrom().isAfter(req.validTo())) {
            throw new BizException(400, "有效期开始不能晚于结束");
        }
        if ("CASH".equals(req.type()) && req.discountAmount() == null) {
            throw new BizException(400, "满减券必须填 discountAmount");
        }
        if ("DISCOUNT".equals(req.type()) && req.discountRate() == null) {
            throw new BizException(400, "折扣券必须填 discountRate");
        }
    }

    /** 整体覆盖可用门店；重复 id 先去重，杜绝主键冲突（否则会被误报成别的业务错误） */
    @Transactional(rollbackFor = Exception.class)
    public void bindStores(long couponId, List<Long> storeIds) {
        couponRepo.findById(couponId).orElseThrow(() -> new BizException(404, "券不存在"));
        Set<Long> unique = new LinkedHashSet<>(storeIds == null ? List.of() : storeIds);
        if (!unique.isEmpty()) {
            long exists = storeRepo.findAllById(unique).size();
            if (exists != unique.size()) {
                throw new BizException(400, "存在不存在的门店 id");
            }
        }
        couponStoreRepo.deleteByCouponId(couponId);
        // Hibernate 的执行顺序是 insert 先于 delete，必须手动 flush，否则同主键会撞
        couponStoreRepo.flush();
        List<CouponStore> rows = new ArrayList<>(unique.size());
        unique.forEach(sid -> rows.add(new CouponStore(couponId, sid)));
        couponStoreRepo.saveAll(rows);
    }

    /** 整体覆盖可用商品 */
    @Transactional(rollbackFor = Exception.class)
    public void bindProducts(long couponId, List<Long> productIds) {
        couponRepo.findById(couponId).orElseThrow(() -> new BizException(404, "券不存在"));
        Set<Long> unique = new LinkedHashSet<>(productIds == null ? List.of() : productIds);
        if (!unique.isEmpty()) {
            long exists = productRepo.findAllById(unique).size();
            if (exists != unique.size()) {
                throw new BizException(400, "存在不存在的商品 id");
            }
        }
        couponProductRepo.deleteByCouponId(couponId);
        couponProductRepo.flush();
        List<CouponProduct> rows = new ArrayList<>(unique.size());
        unique.forEach(pid -> rows.add(new CouponProduct(couponId, pid)));
        couponProductRepo.saveAll(rows);
    }

    // ---------------- 门店 ----------------

    @Transactional(rollbackFor = Exception.class)
    public Long createStore(StoreUpsertRequest req) {
        Store s = new Store();
        apply(s, req);
        return storeRepo.saveAndFlush(s).getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateStore(long id, StoreUpsertRequest req) {
        Store s = storeRepo.findById(id).orElseThrow(() -> new BizException(404, "门店不存在"));
        apply(s, req);
        storeRepo.saveAndFlush(s);
    }

    private void apply(Store s, StoreUpsertRequest req) {
        s.setName(req.name());
        s.setAddress(req.address());
        s.setCity(req.city());
        s.setCategory(req.category() == null || req.category().isBlank() ? "其他" : req.category());
        s.setRating(req.rating() == null ? new java.math.BigDecimal("4.5") : req.rating());
        s.setLat(req.lat());
        s.setLng(req.lng());
        s.setStatus(req.status() == null ? 1 : req.status());
    }
}
