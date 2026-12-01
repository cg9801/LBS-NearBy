package com.lbs.controller;

import com.lbs.common.ApiResponse;
import com.lbs.common.BizException;
import com.lbs.service.ClaimService;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 领券接口。限领靠 X-User-Id（H5 首次访问生成 uid 存 localStorage）
 */
@RestController
@RequestMapping("/api/coupons")
public class ClaimController {

    private final ClaimService claimService;

    public ClaimController(ClaimService claimService) {
        this.claimService = claimService;
    }

    @PostMapping("/{id}/claim")
    public ApiResponse<Void> claim(
            @PathVariable long id,
            @RequestHeader(value = "X-User-Id", required = false) String userId,
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng) {
        if ((lat == null) != (lng == null)) {
            throw new BizException(400, "lat 与 lng 必须同传");
        }
        if (lat != null && (lat < -90 || lat > 90 || lng < -180 || lng > 180)) {
            throw new BizException(400, "坐标不合法");
        }
        claimService.claim(userId, id, lat, lng);
        return ApiResponse.ok(null);
    }
}
