package com.lbs.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 新建 / 编辑券的入参（全量覆盖语义） */
public record CouponUpsertRequest(

        @NotBlank(message = "标题不能为空")
        @Size(max = 64, message = "标题最长 64 字")
        String title,

        @NotNull(message = "类型不能为空")
        @Pattern(regexp = "CASH|DISCOUNT", message = "type 只能是 CASH 或 DISCOUNT")
        String type,

        @DecimalMin(value = "0.0", message = "门槛金额不能为负")
        BigDecimal thresholdAmount,

        @DecimalMin(value = "0.0", message = "优惠金额不能为负")
        BigDecimal discountAmount,

        @DecimalMin(value = "0.01", message = "折扣率必须大于 0")
        @DecimalMax(value = "0.99", message = "折扣率必须小于 1，0.85=85折")
        BigDecimal discountRate,

        @NotNull(message = "总库存不能为空")
        @Min(value = 0, message = "总库存不能为负")
        Integer totalStock,

        @Min(value = 0, message = "剩余库存不能为负")
        Integer remainingStock,

        @NotNull(message = "领取开始时间不能为空")
        LocalDateTime claimStartAt,

        @NotNull(message = "领取结束时间不能为空")
        LocalDateTime claimEndAt,

        @NotNull(message = "有效期开始不能为空")
        LocalDate validFrom,

        @NotNull(message = "有效期结束不能为空")
        LocalDate validTo,

        @Pattern(regexp = "DRAFT|ONLINE|OFFLINE", message = "status 只能是 DRAFT/ONLINE/OFFLINE")
        String status,

        @Size(max = 255, message = "描述最长 255 字")
        String description
) {
}
