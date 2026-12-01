package com.lbs.controller;

import com.lbs.common.ApiResponse;
import com.lbs.service.NearbyService;
import com.lbs.vo.NearbyStoreRow;
import com.lbs.vo.StoreCardVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * C 端附近查询
 */
@RestController
@RequestMapping("/api")
public class NearbyController {

    private final NearbyService nearbyService;

    public NearbyController(NearbyService nearbyService) {
        this.nearbyService = nearbyService;
    }

    /** 地图 marker 数据源：范围内所有营业门店（不看有没有券） */
    @GetMapping("/stores/nearby")
    public ApiResponse<List<NearbyStoreRow>> storesNearby(
            @RequestParam double lat,
            @RequestParam double lng,
            @RequestParam(defaultValue = "5000") double radius,
            @RequestParam(required = false) String category) {
        return ApiResponse.ok(nearbyService.nearbyStores(lat, lng, radius, category));
    }

    /** 商家聚合列表：门店 + 本店可领券 + 可用商品，按距离升序 */
    @GetMapping("/coupons/nearby")
    public ApiResponse<List<StoreCardVO>> couponsNearby(
            @RequestParam double lat,
            @RequestParam double lng,
            @RequestParam(defaultValue = "5000") double radius,
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "distance") String sort,
            @RequestHeader(value = "X-User-Id", required = false) String userId) {
        return ApiResponse.ok(nearbyService.storeCards(lat, lng, radius, category, sort, userId));
    }
}
