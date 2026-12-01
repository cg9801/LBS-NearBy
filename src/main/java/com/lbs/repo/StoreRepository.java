package com.lbs.repo;

import com.lbs.entity.Store;
import com.lbs.vo.NearbyStoreRow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface StoreRepository extends JpaRepository<Store, Long> {

    List<Store> findAllByOrderByIdAsc();

    /**
     * 附近门店（地图 marker 数据源）：
     * bbox 粗筛走 (lat,lng) 索引 -> Haversine 精算 -> 可选按 category 过滤。
     *
     * LIMIT 500：数据扩充后 5km 内有 300+ 家店，若还按 50 截断，
     * 4.9km 的棠下店会被更近的店挤掉，§10 的边界用例就演示不出来了。
     * 500 足够覆盖 5km 内全部门店，又留了上限防极端数据。
     */
    @Query(value = """
            SELECT t.id         AS id,
                   t.name       AS name,
                   t.address    AS address,
                   t.city       AS city,
                   t.category   AS category,
                   t.rating     AS rating,
                   t.lat        AS lat,
                   t.lng        AS lng,
                   t.distanceM  AS distanceM
            FROM (
              SELECT s.id, s.name, s.address, s.city, s.category, s.rating, s.lat, s.lng,
                     ROUND(6371000 * 2 * ASIN(SQRT(
                       POW(SIN(RADIANS(s.lat - :lat) / 2), 2) +
                       COS(RADIANS(:lat)) * COS(RADIANS(s.lat)) *
                       POW(SIN(RADIANS(s.lng - :lng) / 2), 2)
                     ))) AS distanceM
              FROM store s
              WHERE s.status = 1
                AND s.lat BETWEEN :minLat AND :maxLat
                AND s.lng BETWEEN :minLng AND :maxLng
            ) t
            WHERE t.distanceM <= :maxDist
            ORDER BY t.distanceM ASC, t.id ASC
            LIMIT 500
            """, nativeQuery = true)
    List<NearbyStoreRow> findNearbyStores(@Param("lat") double lat,
                                          @Param("lng") double lng,
                                          @Param("minLat") double minLat,
                                          @Param("maxLat") double maxLat,
                                          @Param("minLng") double minLng,
                                          @Param("maxLng") double maxLng,
                                          @Param("maxDist") double maxDist);
}
