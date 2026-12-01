package com.lbs.vo;

import java.util.List;

/** 我的券汇总：一共领了几张、几张现在能用、几张过期 */
public record MyCouponSummary(
        int total,
        int usable,
        int expired,
        List<MyCouponVO> list
) {
}
