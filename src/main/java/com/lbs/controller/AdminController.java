package com.lbs.controller;

import com.lbs.common.ApiResponse;
import com.lbs.dto.CouponUpsertRequest;
import com.lbs.dto.StoreUpsertRequest;
import com.lbs.entity.Product;
import com.lbs.entity.Store;
import com.lbs.repo.CouponRepository;
import com.lbs.repo.ProductRepository;
import com.lbs.repo.StoreRepository;
import com.lbs.service.AdminService;
import com.lbs.vo.AdminCouponRow;
import jakarta.validation.Valid;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 管理端（B 端）接口。本轮不做鉴权，见 §14。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final StoreRepository storeRepo;
    private final CouponRepository couponRepo;
    private final ProductRepository productRepo;
    private final AdminService adminService;

    public AdminController(StoreRepository storeRepo, CouponRepository couponRepo,
                           ProductRepository productRepo, AdminService adminService) {
        this.storeRepo = storeRepo;
        this.couponRepo = couponRepo;
        this.productRepo = productRepo;
        this.adminService = adminService;
    }

    // ---------------- 门店 ----------------

    @GetMapping("/stores")
    public ApiResponse<List<Store>> stores() {
        return ApiResponse.ok(storeRepo.findAllByOrderByIdAsc());
    }

    @PostMapping("/stores")
    public ApiResponse<Long> createStore(@Valid @RequestBody StoreUpsertRequest req) {
        return ApiResponse.ok(adminService.createStore(req));
    }

    @PutMapping("/stores/{id}")
    public ApiResponse<Void> updateStore(@PathVariable long id, @Valid @RequestBody StoreUpsertRequest req) {
        adminService.updateStore(id, req);
        return ApiResponse.ok(null);
    }

    // ---------------- 券 ----------------

    /** 券列表：带门店数 / 商品数 / 已领数 */
    @GetMapping("/coupons")
    public ApiResponse<List<AdminCouponRow>> coupons(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status) {
        return ApiResponse.ok(couponRepo.searchForAdmin(
                StringUtils.hasText(keyword) ? keyword.trim() : null,
                StringUtils.hasText(status) ? status.trim() : null));
    }

    @PostMapping("/coupons")
    public ApiResponse<Long> createCoupon(@Valid @RequestBody CouponUpsertRequest req) {
        return ApiResponse.ok(adminService.createCoupon(req));
    }

    /** 券详情：编辑弹窗回填用（含已绑定 storeIds / productIds） */
    @GetMapping("/coupons/{id}")
    public ApiResponse<AdminService.CouponDetail> couponDetail(@PathVariable long id) {
        return ApiResponse.ok(adminService.detail(id));
    }

    /** 编辑：全量覆盖（上下架、补库存、改时间窗都走这里） */
    @PutMapping("/coupons/{id}")
    public ApiResponse<Void> updateCoupon(@PathVariable long id, @Valid @RequestBody CouponUpsertRequest req) {
        adminService.updateCoupon(id, req);
        return ApiResponse.ok(null);
    }

    /** 整体覆盖可用门店：请求体是门店 id 数组，如 [1,2,3] */
    @PutMapping("/coupons/{id}/stores")
    public ApiResponse<Void> bindStores(@PathVariable long id, @RequestBody List<Long> storeIds) {
        adminService.bindStores(id, storeIds);
        return ApiResponse.ok(null);
    }

    /** 整体覆盖可用商品 */
    @PutMapping("/coupons/{id}/products")
    public ApiResponse<Void> bindProducts(@PathVariable long id, @RequestBody List<Long> productIds) {
        adminService.bindProducts(id, productIds);
        return ApiResponse.ok(null);
    }

    // ---------------- 商品 ----------------

    @GetMapping("/products")
    public ApiResponse<List<Product>> products() {
        return ApiResponse.ok(productRepo.findAllByOrderByIdAsc());
    }
}
