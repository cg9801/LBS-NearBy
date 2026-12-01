package com.lbs.common;

/**
 * 地理工具：bbox 粗筛（Java 侧算边界）+ 参数校验
 */
public final class GeoUtils {

    /**
     * 每度纬度米数取「最小值」110574，保证 bbox 只会偏大不会偏小。
     * 用 111320（中纬均值）会让 dLat 偏小 0.26%，4.995km 的边界门店被粗筛掉。
     */
    public static final double M_PER_DEG = 110574.0;

    private GeoUtils() {
    }

    /** 返回 [minLat, maxLat, minLng, maxLng] */
    public static double[] bbox(double lat, double lng, double radiusMeters) {
        double dLat = radiusMeters / M_PER_DEG;
        double cos = Math.cos(Math.toRadians(lat));
        // 高纬 cos→0，经度跨度会爆炸，必须防除零并 clamp 到 ±180
        double dLng = cos < 1e-9 ? 180.0 : radiusMeters / (M_PER_DEG * cos);
        return new double[]{
                clamp(lat - dLat, -90, 90),
                clamp(lat + dLat, -90, 90),
                clamp(lng - dLng, -180, 180),
                clamp(lng + dLng, -180, 180)
        };
    }

    public static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    /** 入参校验：非法直接 400，避免 bbox 全 NaN 静默返回空列表 */
    public static void validate(double lat, double lng, double radius) {
        if (Double.isNaN(lat) || lat < -90 || lat > 90) {
            throw new BizException(400, "lat 必须在 [-90, 90]");
        }
        if (Double.isNaN(lng) || lng < -180 || lng > 180) {
            throw new BizException(400, "lng 必须在 [-180, 180]");
        }
        if (Double.isNaN(radius) || radius <= 0 || radius > 50000) {
            throw new BizException(400, "radius 必须在 (0, 50000] 米");
        }
    }
}
