-- MoBoxGame-VIP MySQL 表结构
-- 默认表前缀为 mg_；若修改 mysql.yml 的 tablePrefix，请同步替换以下表名。
-- 所有时间戳均为 Unix 毫秒。
-- 启动时会把 mg_player_profile 中的旧单等级 VIP 数据无损迁移到 mg_vip_grant。
-- mg_player_profile.vip_level / vip_expires_at 继续保存当前最高等级兼容镜像。

CREATE TABLE IF NOT EXISTS `mg_player_profile` (
  `uuid` CHAR(36) NOT NULL,
  `username` VARCHAR(32) NOT NULL DEFAULT '',
  `points` BIGINT NOT NULL DEFAULT 0,
  `level` INT NOT NULL DEFAULT 1,
  `experience` BIGINT NOT NULL DEFAULT 0,
  `vip_level` INT NOT NULL DEFAULT 0,
  `vip_expires_at` BIGINT NOT NULL DEFAULT 0,
  `created_at` BIGINT NOT NULL,
  `updated_at` BIGINT NOT NULL,
  PRIMARY KEY (`uuid`),
  KEY `idx_vip_expires_at` (`vip_expires_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8;

CREATE TABLE IF NOT EXISTS `mg_vip_grant` (
  `uuid` CHAR(36) NOT NULL,
  `vip_level` INT NOT NULL,
  `username` VARCHAR(32) NOT NULL DEFAULT '',
  `expires_at` BIGINT NOT NULL,
  `source` VARCHAR(64) NOT NULL DEFAULT '',
  `operator` VARCHAR(64) NOT NULL DEFAULT '',
  `created_at` BIGINT NOT NULL,
  `updated_at` BIGINT NOT NULL,
  PRIMARY KEY (`uuid`, `vip_level`),
  KEY `idx_uuid_expires` (`uuid`, `expires_at`),
  KEY `idx_grant_expires` (`expires_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8;

CREATE TABLE IF NOT EXISTS `mg_vip_daily_reward` (
  `uuid` CHAR(36) NOT NULL,
  `claim_date` CHAR(10) NOT NULL,
  `vip_level` INT NOT NULL,
  `reward_key` VARCHAR(64) NOT NULL DEFAULT '',
  `claimed_at` BIGINT NOT NULL,
  PRIMARY KEY (`uuid`, `claim_date`),
  KEY `idx_claim_date` (`claim_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8;

CREATE TABLE IF NOT EXISTS `mg_vip_audit_log` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `uuid` CHAR(36) NOT NULL,
  `username` VARCHAR(32) NOT NULL DEFAULT '',
  `action` VARCHAR(32) NOT NULL,
  `old_level` INT NOT NULL DEFAULT 0,
  `new_level` INT NOT NULL DEFAULT 0,
  `old_expires_at` BIGINT NOT NULL DEFAULT 0,
  `new_expires_at` BIGINT NOT NULL DEFAULT 0,
  `source` VARCHAR(64) NOT NULL DEFAULT '',
  `operator` VARCHAR(64) NOT NULL DEFAULT '',
  `created_at` BIGINT NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_uuid_created_at` (`uuid`, `created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8;
