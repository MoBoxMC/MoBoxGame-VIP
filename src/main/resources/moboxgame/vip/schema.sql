-- MoBoxGame-VIP MySQL 表结构
-- 默认表前缀为 mg_；若修改 mysql.yml 的 table-prefix，请同步替换以下表名。
-- 所有时间戳与剩余时长均为 Unix 毫秒。
-- mg_vip_account + mg_vip_balance 是余额模型权威来源；旧 mg_vip_grant 与
-- mg_vip_audit_log 保留为升级迁移来源和历史审计。
-- mg_player_profile.vip_level / vip_expires_at 仅作为兼容投影镜像。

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

CREATE TABLE IF NOT EXISTS `mg_vip_account` (
  `uuid` CHAR(36) NOT NULL,
  `username` VARCHAR(32) NOT NULL DEFAULT '',
  `active_level` INT NOT NULL DEFAULT 0,
  `last_switch_at` BIGINT NOT NULL DEFAULT 0,
  `last_accounted_at` BIGINT NOT NULL DEFAULT 0,
  `created_at` BIGINT NOT NULL,
  `updated_at` BIGINT NOT NULL,
  PRIMARY KEY (`uuid`),
  KEY `idx_active_level` (`active_level`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8;

CREATE TABLE IF NOT EXISTS `mg_vip_balance` (
  `uuid` CHAR(36) NOT NULL,
  `vip_level` INT NOT NULL,
  `remaining_millis` BIGINT NOT NULL DEFAULT 0,
  `source` VARCHAR(64) NOT NULL DEFAULT '',
  `operator` VARCHAR(64) NOT NULL DEFAULT '',
  `updated_at` BIGINT NOT NULL,
  PRIMARY KEY (`uuid`, `vip_level`),
  KEY `idx_balance_remaining` (`remaining_millis`)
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

CREATE TABLE IF NOT EXISTS `mg_vip_duration_audit` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `uuid` CHAR(36) NOT NULL,
  `username` VARCHAR(32) NOT NULL DEFAULT '',
  `action` VARCHAR(32) NOT NULL,
  `vip_level` INT NOT NULL DEFAULT 0,
  `old_remaining_millis` BIGINT NOT NULL DEFAULT 0,
  `new_remaining_millis` BIGINT NOT NULL DEFAULT 0,
  `old_active_level` INT NOT NULL DEFAULT 0,
  `new_active_level` INT NOT NULL DEFAULT 0,
  `source` VARCHAR(64) NOT NULL DEFAULT '',
  `operator` VARCHAR(64) NOT NULL DEFAULT '',
  `created_at` BIGINT NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_duration_uuid_created` (`uuid`, `created_at`)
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
