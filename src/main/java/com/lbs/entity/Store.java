package com.lbs.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "store")
@Getter
@Setter
public class Store {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String name;

    @Column(nullable = false)
    private String address;

    @Column(nullable = false, length = 32)
    private String city;

    /** 快餐/咖啡/火锅/甜品/茶饮 */
    @Column(nullable = false, length = 32)
    private String category;

    /** 展示用评分 */
    @Column(nullable = false, precision = 2, scale = 1)
    private BigDecimal rating;

    /** WGS-84 纬度 */
    @Column(nullable = false, precision = 10, scale = 7)
    private BigDecimal lat;

    /** WGS-84 经度 */
    @Column(nullable = false, precision = 10, scale = 7)
    private BigDecimal lng;

    /** 1=营业 0=停业 */
    @Column(nullable = false)
    private Integer status;

    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;
}
