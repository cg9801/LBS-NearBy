-- ============================================================
-- LBS 附近券 · 表结构（MySQL 8）
-- 幂等：首行 DROP，配合 spring.sql.init.mode=always 反复启动不报错
-- ============================================================
DROP TABLE IF EXISTS user_coupon, coupon_store, coupon_product, coupon, store, product;

CREATE TABLE store (
  id         BIGINT PRIMARY KEY AUTO_INCREMENT,
  name       VARCHAR(64)  NOT NULL,
  address    VARCHAR(255) NOT NULL,
  city       VARCHAR(32)  NOT NULL,
  category   VARCHAR(32)  NOT NULL DEFAULT '其他' COMMENT '快餐/咖啡/火锅/甜品/茶饮',
  rating     DECIMAL(2,1) NOT NULL DEFAULT 4.5 COMMENT '展示用评分',
  lat        DECIMAL(10,7) NOT NULL COMMENT 'WGS-84 纬度',
  lng        DECIMAL(10,7) NOT NULL COMMENT 'WGS-84 经度',
  status     TINYINT NOT NULL DEFAULT 1 COMMENT '1=营业 0=停业',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_store_lat_lng (lat, lng),
  KEY idx_store_category (category)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE coupon (
  id               BIGINT PRIMARY KEY AUTO_INCREMENT,
  title            VARCHAR(64) NOT NULL,
  type             VARCHAR(16) NOT NULL COMMENT 'CASH=满减 DISCOUNT=折扣',
  threshold_amount DECIMAL(10,2) NOT NULL DEFAULT 0,
  discount_amount  DECIMAL(10,2) NULL,
  discount_rate    DECIMAL(4,2)  NULL COMMENT '0.85 = 85折',
  total_stock      INT NOT NULL,
  remaining_stock  INT NOT NULL,
  claim_start_at   DATETIME NOT NULL,
  claim_end_at     DATETIME NOT NULL,
  valid_from       DATE NOT NULL,
  valid_to         DATE NOT NULL,
  status           VARCHAR(16) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/ONLINE/OFFLINE',
  description      VARCHAR(255),
  created_at       DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_coupon_status (status, remaining_stock)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE product (
  id        BIGINT PRIMARY KEY AUTO_INCREMENT,
  name      VARCHAR(128) NOT NULL,
  price     DECIMAL(10,2) NOT NULL,
  category  VARCHAR(32),
  status    TINYINT NOT NULL DEFAULT 1
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE coupon_store (          -- 券 × 可用门店
  coupon_id BIGINT NOT NULL,
  store_id  BIGINT NOT NULL,
  PRIMARY KEY (coupon_id, store_id),
  KEY idx_cs_store (store_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE coupon_product (        -- 券 × 可用商品
  coupon_id  BIGINT NOT NULL,
  product_id BIGINT NOT NULL,
  PRIMARY KEY (coupon_id, product_id),
  KEY idx_cp_product (product_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE user_coupon (
  id         BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id    VARCHAR(64) NOT NULL,
  coupon_id  BIGINT NOT NULL,
  store_id   BIGINT NULL COMMENT '领取时最近可用门店，仅记录',
  status     VARCHAR(16) NOT NULL DEFAULT 'UNUSED',
  claimed_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_user_coupon (user_id, coupon_id),   -- 每人限领 1 张
  KEY idx_uc_coupon (coupon_id)                     -- 后台「已领数」统计
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
