-- ===================================================================
-- 演示库补齐脚本（P1a / P3 / P5 / P6 阶段新增对象）
-- 目标库：reservoir_management
-- 用途：已有库从早期版本升级到当前代码所需结构
-- 特性：可重复执行（列/索引/表均先判断存在性）
-- 说明：schema.sql 是新库建库脚本；本文件是存量库增量升级脚本
-- 日期：2026-12-12
-- ===================================================================

-- -------------------------------------------------------------------
-- 1. hazard_record 补齐 P1a 字段与索引
--    早期库只有"上报—处理"两段，缺分派/期限/复核/乐观锁/逻辑作废
-- -------------------------------------------------------------------
DROP PROCEDURE IF EXISTS migrate_hazard_record;

DELIMITER $$
CREATE PROCEDURE migrate_hazard_record()
BEGIN
    -- 隐患位置（开题⑪）
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
                     AND COLUMN_NAME = 'location') THEN
        ALTER TABLE hazard_record ADD COLUMN location VARCHAR(200) COMMENT '隐患位置（开题⑪）' AFTER hazard_content;
    END IF;

    -- 分派链路
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
                     AND COLUMN_NAME = 'assignee_id') THEN
        ALTER TABLE hazard_record ADD COLUMN assignee_id BIGINT AFTER handle_time;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
                     AND COLUMN_NAME = 'assign_time') THEN
        ALTER TABLE hazard_record ADD COLUMN assign_time DATETIME AFTER assignee_id;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
                     AND COLUMN_NAME = 'due_date') THEN
        ALTER TABLE hazard_record ADD COLUMN due_date DATE AFTER assign_time;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
                     AND COLUMN_NAME = 'priority') THEN
        ALTER TABLE hazard_record ADD COLUMN priority VARCHAR(20) NOT NULL DEFAULT '一般'
            COMMENT '内部处理优先级：一般/紧急' AFTER due_date;
    END IF;

    -- 处理反馈与复核关闭
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
                     AND COLUMN_NAME = 'submit_time') THEN
        ALTER TABLE hazard_record ADD COLUMN submit_time DATETIME AFTER priority;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
                     AND COLUMN_NAME = 'recheck_id') THEN
        ALTER TABLE hazard_record ADD COLUMN recheck_id BIGINT AFTER submit_time;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
                     AND COLUMN_NAME = 'recheck_time') THEN
        ALTER TABLE hazard_record ADD COLUMN recheck_time DATETIME AFTER recheck_id;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
                     AND COLUMN_NAME = 'recheck_result') THEN
        ALTER TABLE hazard_record ADD COLUMN recheck_result VARCHAR(500) AFTER recheck_time;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
                     AND COLUMN_NAME = 'recheck_passed') THEN
        ALTER TABLE hazard_record ADD COLUMN recheck_passed TINYINT COMMENT '1通过 0退回' AFTER recheck_result;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
                     AND COLUMN_NAME = 'close_type') THEN
        ALTER TABLE hazard_record ADD COLUMN close_type VARCHAR(20) COMMENT 'normal/direct' AFTER recheck_passed;
    END IF;

    -- P1a 乐观锁与逻辑作废（存量行补默认值 0，不会失败）
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
                     AND COLUMN_NAME = 'version') THEN
        ALTER TABLE hazard_record ADD COLUMN version INT NOT NULL DEFAULT 0 COMMENT 'P1a 乐观锁预留' AFTER close_type;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
                     AND COLUMN_NAME = 'voided') THEN
        ALTER TABLE hazard_record ADD COLUMN voided TINYINT NOT NULL DEFAULT 0 COMMENT 'P1a 逻辑作废预留' AFTER version;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
                     AND COLUMN_NAME = 'void_reason') THEN
        ALTER TABLE hazard_record ADD COLUMN void_reason VARCHAR(500) AFTER voided;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
                     AND COLUMN_NAME = 'voided_by') THEN
        ALTER TABLE hazard_record ADD COLUMN voided_by BIGINT AFTER void_reason;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
                     AND COLUMN_NAME = 'void_time') THEN
        ALTER TABLE hazard_record ADD COLUMN void_time DATETIME AFTER voided_by;
    END IF;

    -- 索引：状态筛选与"我的待办"都靠这两个
    IF NOT EXISTS (SELECT 1 FROM information_schema.STATISTICS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
                     AND INDEX_NAME = 'idx_hazard_status') THEN
        ALTER TABLE hazard_record ADD INDEX idx_hazard_status (process_status);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.STATISTICS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
                     AND INDEX_NAME = 'idx_hazard_assignee') THEN
        ALTER TABLE hazard_record ADD INDEX idx_hazard_assignee (assignee_id, process_status);
    END IF;
END$$
DELIMITER ;

CALL migrate_hazard_record();
DROP PROCEDURE IF EXISTS migrate_hazard_record;

-- -------------------------------------------------------------------
-- 2. 通用附件表（P0a）——隐患、巡检、设备、维修四类业务共用
-- -------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS sys_attachment (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    target_type VARCHAR(30) NOT NULL COMMENT 'INSPECTION/HAZARD/EQUIPMENT/MAINTENANCE',
    target_id BIGINT NOT NULL,
    file_name VARCHAR(200) NOT NULL,
    file_path VARCHAR(500) NOT NULL,
    file_size BIGINT,
    mime_type VARCHAR(30),
    caption VARCHAR(200) COMMENT '图片文字说明，可选',
    uploader_id BIGINT NOT NULL,
    upload_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_attachment_target (target_type, target_id)
) ENGINE=InnoDB COMMENT='通用附件表';

-- -------------------------------------------------------------------
-- 3. 操作日志表（P3）——@OperationLog 切面写入
-- -------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS sys_operation_log (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT,
    user_name VARCHAR(50),
    module VARCHAR(30) NOT NULL,
    action VARCHAR(30) NOT NULL,
    target_type VARCHAR(30),
    target_id BIGINT,
    detail VARCHAR(500),
    ip VARCHAR(50),
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_log_target (target_type, target_id),
    INDEX idx_log_time (create_time),
    INDEX idx_log_user (user_id)
) ENGINE=InnoDB COMMENT='操作日志表';

-- -------------------------------------------------------------------
-- 4. 巡检检查项表（P5）——随主记录整体替换
-- -------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS inspection_item (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    inspection_id BIGINT NOT NULL,
    item_type VARCHAR(50) NOT NULL COMMENT '坝体坝坡/泄水建筑物/库岸边坡/周边排水通道',
    result VARCHAR(20) NOT NULL COMMENT '正常/异常/无法检查',
    location VARCHAR(200) COMMENT '具体部位',
    description VARCHAR(300),
    CONSTRAINT fk_item_inspection FOREIGN KEY (inspection_id) REFERENCES inspection_record(id),
    INDEX idx_item_inspection (inspection_id)
) ENGINE=InnoDB COMMENT='巡检检查项表';

-- -------------------------------------------------------------------
-- 5. V2.1 P2 增量列：巡检转隐患溯源、保证水位二级阈值、预警持续越限计数
-- -------------------------------------------------------------------
DROP PROCEDURE IF EXISTS migrate_v21_p2;

DELIMITER $$
CREATE PROCEDURE migrate_v21_p2()
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'reservoir_info'
                     AND COLUMN_NAME = 'guarantee_water_level') THEN
        ALTER TABLE reservoir_info ADD COLUMN guarantee_water_level DECIMAL(8,2)
            COMMENT '保证水位（二级高危阈值，可选）' AFTER warning_water_level;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
                     AND COLUMN_NAME = 'source_type') THEN
        ALTER TABLE hazard_record ADD COLUMN source_type VARCHAR(20) NOT NULL DEFAULT 'MANUAL'
            COMMENT '来源类型：MANUAL/WARNING/INSPECTION' AFTER void_time;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
                     AND COLUMN_NAME = 'inspection_id') THEN
        ALTER TABLE hazard_record ADD COLUMN inspection_id BIGINT
            COMMENT '巡检异常转隐患的来源巡检ID' AFTER source_type;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.STATISTICS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
                     AND INDEX_NAME = 'idx_hazard_inspection') THEN
        ALTER TABLE hazard_record ADD INDEX idx_hazard_inspection (inspection_id);
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'warning_record'
                     AND COLUMN_NAME = 'trigger_count') THEN
        ALTER TABLE warning_record ADD COLUMN trigger_count INT NOT NULL DEFAULT 1
            COMMENT '持续越限累计触发次数' AFTER process_decision;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'warning_record'
                     AND COLUMN_NAME = 'last_trigger_time') THEN
        ALTER TABLE warning_record ADD COLUMN last_trigger_time DATETIME
            COMMENT '最近一次持续越限触发时间' AFTER trigger_count;
    END IF;
END$$
DELIMITER ;

CALL migrate_v21_p2();
DROP PROCEDURE IF EXISTS migrate_v21_p2;

-- -------------------------------------------------------------------
-- 6. 持久化登录令牌表（重启不丢会话，支持按用户即时撤销）
-- -------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS sys_user_token (
    token VARCHAR(64) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    username VARCHAR(50) NOT NULL,
    real_name VARCHAR(50),
    role_code VARCHAR(30) NOT NULL,
    expires_at DATETIME NOT NULL,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_token_user_id (user_id),
    INDEX idx_token_expires (expires_at)
) ENGINE=InnoDB COMMENT='用户登录令牌表';

-- -------------------------------------------------------------------
-- 执行结果核对
-- -------------------------------------------------------------------
SELECT '--- 表清单 ---' AS section;
SELECT TABLE_NAME FROM information_schema.TABLES
WHERE TABLE_SCHEMA = DATABASE() ORDER BY TABLE_NAME;

SELECT '--- hazard_record 新增列 ---' AS section;
SELECT COLUMN_NAME FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'hazard_record'
  AND COLUMN_NAME IN ('location','assignee_id','assign_time','due_date','priority','submit_time',
                      'recheck_id','recheck_time','recheck_result','recheck_passed','close_type',
                      'version','voided','void_reason','voided_by','void_time')
ORDER BY ORDINAL_POSITION;
