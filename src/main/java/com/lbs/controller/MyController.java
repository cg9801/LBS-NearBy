package com.lbs.controller;

import com.lbs.common.ApiResponse;
import com.lbs.service.MyCouponService;
import com.lbs.vo.MyCouponSummary;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 「我的」页：我领过的券
 */
@RestController
@RequestMapping("/api")
public class MyController {

    private final MyCouponService myCouponService;

    public MyController(MyCouponService myCouponService) {
        this.myCouponService = myCouponService;
    }

    /**
     * @param lat/lng 可选：传了就带上每张券的最近可用门店距离
     */
    @GetMapping("/my/coupons")
    public ApiResponse<MyCouponSummary> myCoupons(
            @RequestHeader(value = "X-User-Id", required = false) String userId,
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng) {
        return ApiResponse.ok(myCouponService.myCoupons(userId, lat, lng));
    }
}
