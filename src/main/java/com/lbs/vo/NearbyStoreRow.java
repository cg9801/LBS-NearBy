package com.lbs.vo;

import java.math.BigDecimal;

/** 附近门店行投影（地图 marker 数据源） */
public interface NearbyStoreRow {

    Long getId();

    String getName();

    String getAddress();

    String getCity();

    String getCategory();

    BigDecimal getRating();

    BigDecimal getLat();

    BigDecimal getLng();

    Double getDistanceM();
}
