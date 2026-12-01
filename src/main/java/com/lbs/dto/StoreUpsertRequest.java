package com.lbs.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** 门店新增 / 编辑入参 */
public record StoreUpsertRequest(

        @NotBlank(message = "门店名不能为空")
        @Size(max = 64, message = "门店名最长 64 字")
        String name,

        @NotBlank(message = "地址不能为空")
        @Size(max = 255, message = "地址最长 255 字")
        String address,

        @NotBlank(message = "城市不能为空")
        @Size(max = 32, message = "城市最长 32 字")
        String city,

        @Size(max = 32, message = "分类最长 32 字")
        String category,

        @DecimalMin(value = "0.0", message = "评分范围 0 ~ 5")
        @DecimalMax(value = "5.0", message = "评分范围 0 ~ 5")
        BigDecimal rating,

        @NotNull(message = "纬度不能为空")
        @DecimalMin(value = "-90.0", message = "纬度范围 -90 ~ 90")
        @DecimalMax(value = "90.0", message = "纬度范围 -90 ~ 90")
        BigDecimal lat,

        @NotNull(message = "经度不能为空")
        @DecimalMin(value = "-180.0", message = "经度范围 -180 ~ 180")
        @DecimalMax(value = "180.0", message = "经度范围 -180 ~ 180")
        BigDecimal lng,

        Integer status
) {
}
