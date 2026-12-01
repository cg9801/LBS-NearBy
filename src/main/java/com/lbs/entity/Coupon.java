package com.lbs.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "coupon")
@Getter
@Setter
public class Coupon {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String title;

    /** CASH=满减 DISCOUNT=折扣 */
    @Column(nullable = false, length = 16)
    private String type;

    @Column(name = "threshold_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal thresholdAmount;

    @Column(name = "discount_amount", precision = 10, scale = 2)
    private BigDecimal discountAmount;

    /** 0.85 = 85 折 */
    @Column(name = "discount_rate", precision = 4, scale = 2)
    private BigDecimal discountRate;

    @Column(name = "total_stock", nullable = false)
    private Integer totalStock;

    @Column(name = "remaining_stock", nullable = false)
    private Integer remainingStock;

    @Column(name = "claim_start_at", nullable = false)
    private LocalDateTime claimStartAt;

    @Column(name = "claim_end_at", nullable = false)
    private LocalDateTime claimEndAt;

    @Column(name = "valid_from", nullable = false)
    private LocalDate validFrom;

    @Column(name = "valid_to", nullable = false)
    private LocalDate validTo;

    /** DRAFT/ONLINE/OFFLINE */
    @Column(nullable = false, length = 16)
    private String status;

    private String description;

    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;
}
