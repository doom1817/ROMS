CREATE TABLE IF NOT EXISTS sys_role (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    role_name VARCHAR(50) NOT NULL,
    role_code VARCHAR(50) NOT NULL UNIQUE,
    description VARCHAR(200),
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB COMMENT='系统角色表';

CREATE TABLE IF NOT EXISTS sys_user (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    username VARCHAR(50) NOT NULL UNIQUE,
    password_hash VARCHAR(128) NOT NULL,
    real_name VARCHAR(50) NOT NULL,
    phone VARCHAR(20),
    role_id BIGINT NOT NULL,
    status TINYINT NOT NULL DEFAULT 1 COMMENT '1正常 0禁用',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_user_role FOREIGN KEY (role_id) REFERENCES sys_role(id)
) ENGINE=InnoDB COMMENT='系统用户表';

CREATE TABLE IF NOT EXISTS reservoir_info (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    reservoir_name VARCHAR(100) NOT NULL,
    location VARCHAR(200),
    management_unit VARCHAR(100),
    designed_capacity DECIMAL(12,2),
    normal_water_level DECIMAL(8,2),
    warning_water_level DECIMAL(8,2),
    guarantee_water_level DECIMAL(8,2),
    warning_rainfall DECIMAL(8,2),
    description VARCHAR(500),
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB COMMENT='水库基础信息表';

-- 存量测试库若已存在 reservoir_info，幂等补齐 guarantee_water_level 列
SET @has_gwl := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'reservoir_info' AND COLUMN_NAME = 'guarantee_water_level');
SET @sql_gwl := IF(@has_gwl = 0,
    'ALTER TABLE reservoir_info ADD COLUMN guarantee_water_level DECIMAL(8,2) AFTER warning_water_level',
    'SELECT 1');
PREPARE stmt_gwl FROM @sql_gwl;
EXECUTE stmt_gwl;
DEALLOCATE PREPARE stmt_gwl;

CREATE TABLE IF NOT EXISTS monitor_data (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    reservoir_id BIGINT NOT NULL,
    monitor_time DATETIME NOT NULL,
    water_level DECIMAL(8,2),
    rainfall DECIMAL(8,2),
    storage_capacity DECIMAL(12,2),
    data_source VARCHAR(30) NOT NULL DEFAULT '人工录入',
    remark VARCHAR(200),
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version INT NOT NULL DEFAULT 0 COMMENT 'P1a 乐观锁',
    voided TINYINT NOT NULL DEFAULT 0 COMMENT 'P1a 逻辑作废：误录数据保留证据、系统内纠正',
    void_reason VARCHAR(500),
    voided_by BIGINT,
    void_time DATETIME,
    CONSTRAINT fk_monitor_reservoir FOREIGN KEY (reservoir_id) REFERENCES reservoir_info(id),
    INDEX idx_monitor_reservoir_time (reservoir_id, monitor_time)
) ENGINE=InnoDB COMMENT='水位雨量监测数据表';

CREATE TABLE IF NOT EXISTS equipment_info (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    reservoir_id BIGINT NOT NULL,
    equipment_name VARCHAR(100) NOT NULL,
    equipment_type VARCHAR(50),
    location VARCHAR(200),
    status VARCHAR(30) NOT NULL DEFAULT '正常',
    purchase_date DATE,
    last_maintenance_date DATE,
    description VARCHAR(500),
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_equipment_reservoir FOREIGN KEY (reservoir_id) REFERENCES reservoir_info(id)
) ENGINE=InnoDB COMMENT='设备信息表';

CREATE TABLE IF NOT EXISTS equipment_maintenance_record (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    equipment_id BIGINT NOT NULL,
    maintenance_time DATETIME NOT NULL,
    maintenance_content VARCHAR(500) NOT NULL,
    maintenance_person VARCHAR(100),
    maintenance_cost DECIMAL(10,2),
    remark VARCHAR(500),
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_maintenance_equipment FOREIGN KEY (equipment_id) REFERENCES equipment_info(id),
    INDEX idx_maintenance_equipment_time (equipment_id, maintenance_time)
) ENGINE=InnoDB COMMENT='设备维修记录表';

CREATE TABLE IF NOT EXISTS inspection_record (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    reservoir_id BIGINT NOT NULL,
    inspector_id BIGINT NOT NULL,
    inspection_time DATETIME NOT NULL,
    inspection_content VARCHAR(500),
    inspection_result VARCHAR(500),
    status VARCHAR(30) NOT NULL DEFAULT '正常',
    attachment_url VARCHAR(255),
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version INT NOT NULL DEFAULT 0 COMMENT 'P1a 乐观锁',
    voided TINYINT NOT NULL DEFAULT 0 COMMENT 'P1a 逻辑作废',
    void_reason VARCHAR(500),
    voided_by BIGINT,
    void_time DATETIME,
    CONSTRAINT fk_inspection_reservoir FOREIGN KEY (reservoir_id) REFERENCES reservoir_info(id),
    CONSTRAINT fk_inspection_user FOREIGN KEY (inspector_id) REFERENCES sys_user(id)
) ENGINE=InnoDB COMMENT='日常巡检记录表';

-- P5：巡检检查项。必须放在 inspection_record 之后（外键依赖），并先删表再建，
-- 因为 CREATE TABLE IF NOT EXISTS 不会为已存在的旧表补列。
DROP TABLE IF EXISTS inspection_item;
CREATE TABLE inspection_item (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    inspection_id BIGINT NOT NULL,
    item_type VARCHAR(50) NOT NULL COMMENT '坝体坝坡/泄水建筑物/库岸边坡/周边排水通道',
    result VARCHAR(20) NOT NULL COMMENT '正常/异常/无法检查',
    location VARCHAR(200) COMMENT '具体部位',
    description VARCHAR(300),
    CONSTRAINT fk_item_inspection FOREIGN KEY (inspection_id) REFERENCES inspection_record(id),
    INDEX idx_item_inspection (inspection_id)
) ENGINE=InnoDB COMMENT='巡检检查项表';

-- P1 表结构变更后需重建；P2 起 warning_record 外键引用 hazard_record，须先删预警表再重建
DROP TABLE IF EXISTS warning_record;
DROP TABLE IF EXISTS hazard_record;
CREATE TABLE hazard_record (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    reservoir_id BIGINT NOT NULL,
    reporter_id BIGINT NOT NULL,
    hazard_title VARCHAR(100) NOT NULL,
    hazard_content VARCHAR(500),
    location VARCHAR(200) COMMENT '隐患位置（开题⑪）',
    hazard_level VARCHAR(30) NOT NULL DEFAULT '一般',
    process_status VARCHAR(30) NOT NULL DEFAULT '待处理',
    handler_id BIGINT,
    handle_result VARCHAR(500),
    report_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    handle_time DATETIME,
    assignee_id BIGINT,
    assign_time DATETIME,
    due_date DATE,
    priority VARCHAR(20) NOT NULL DEFAULT '一般',
    submit_time DATETIME,
    recheck_id BIGINT,
    recheck_time DATETIME,
    recheck_result VARCHAR(500),
    recheck_passed TINYINT,
    close_type VARCHAR(20),
    version INT NOT NULL DEFAULT 0,
    voided TINYINT NOT NULL DEFAULT 0,
    void_reason VARCHAR(500),
    voided_by BIGINT,
    void_time DATETIME,
    source_type VARCHAR(20) NOT NULL DEFAULT 'MANUAL',
    inspection_id BIGINT,
    INDEX idx_hazard_status (process_status),
    INDEX idx_hazard_assignee (assignee_id, process_status),
    INDEX idx_hazard_inspection (inspection_id),
    CONSTRAINT fk_hazard_reservoir FOREIGN KEY (reservoir_id) REFERENCES reservoir_info(id),
    CONSTRAINT fk_hazard_reporter FOREIGN KEY (reporter_id) REFERENCES sys_user(id),
    CONSTRAINT fk_hazard_handler FOREIGN KEY (handler_id) REFERENCES sys_user(id),
    CONSTRAINT fk_hazard_assignee FOREIGN KEY (assignee_id) REFERENCES sys_user(id),
    CONSTRAINT fk_hazard_rechecker FOREIGN KEY (recheck_id) REFERENCES sys_user(id),
    CONSTRAINT fk_hazard_inspection FOREIGN KEY (inspection_id) REFERENCES inspection_record(id) ON DELETE SET NULL
) ENGINE=InnoDB COMMENT='安全隐患记录表';

CREATE TABLE IF NOT EXISTS warning_record (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    reservoir_id BIGINT NOT NULL,
    warning_type VARCHAR(30) NOT NULL,
    warning_value DECIMAL(8,2),
    warning_threshold DECIMAL(8,2),
    warning_level VARCHAR(30) NOT NULL DEFAULT '一般',
    warning_content VARCHAR(500),
    process_status VARCHAR(30) NOT NULL DEFAULT '未处理',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    process_time DATETIME,
    monitor_data_id BIGINT COMMENT '关联的监测数据，用于预警去重与重算',
    handler_id BIGINT COMMENT '处理人',
    process_result VARCHAR(500) COMMENT '处理结果',
    version INT NOT NULL DEFAULT 0 COMMENT 'P1a 乐观锁',
    voided TINYINT NOT NULL DEFAULT 0 COMMENT 'P1a 逻辑作废',
    void_reason VARCHAR(500),
    voided_by BIGINT,
    void_time DATETIME,
    hazard_id BIGINT COMMENT 'P2：由该预警转出的隐患，只存预警侧避免双写不一致',
    process_decision VARCHAR(20) COMMENT 'P2 处理方式：已处理/无需处理/转隐患',
    trigger_count INT NOT NULL DEFAULT 1 COMMENT '持续越限累计触发次数',
    last_trigger_time DATETIME COMMENT '最近一次持续越限触发时间',
    CONSTRAINT fk_warning_reservoir FOREIGN KEY (reservoir_id) REFERENCES reservoir_info(id),
    CONSTRAINT fk_warning_monitor FOREIGN KEY (monitor_data_id) REFERENCES monitor_data(id) ON DELETE SET NULL,
    CONSTRAINT fk_warning_handler FOREIGN KEY (handler_id) REFERENCES sys_user(id),
    CONSTRAINT fk_warning_hazard FOREIGN KEY (hazard_id) REFERENCES hazard_record(id) ON DELETE SET NULL,
    INDEX idx_warning_status (process_status),
    INDEX idx_warning_monitor (monitor_data_id, warning_type)
) ENGINE=InnoDB COMMENT='运行预警记录表';

CREATE TABLE IF NOT EXISTS ai_report (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    reservoir_id BIGINT NOT NULL,
    report_title VARCHAR(100) NOT NULL,
    report_type VARCHAR(30) NOT NULL,
    report_content TEXT NOT NULL,
    generated_by BIGINT NOT NULL,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_ai_report_reservoir FOREIGN KEY (reservoir_id) REFERENCES reservoir_info(id),
    CONSTRAINT fk_ai_report_user FOREIGN KEY (generated_by) REFERENCES sys_user(id)
) ENGINE=InnoDB COMMENT='AI运行报告表';

-- 通用附件表：巡检/隐患/设备/维修共用，两步式上传时 target_type=PENDING、target_id=0
CREATE TABLE IF NOT EXISTS sys_attachment (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    target_type VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    target_id BIGINT NOT NULL DEFAULT 0,
    file_name VARCHAR(200) NOT NULL,
    file_path VARCHAR(500) NOT NULL,
    file_size BIGINT,
    mime_type VARCHAR(30),
    caption VARCHAR(200) COMMENT '图片文字说明，可选',
    uploader_id BIGINT NOT NULL,
    upload_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_attachment_target (target_type, target_id)
) ENGINE=InnoDB COMMENT='通用附件表';

DROP TABLE IF EXISTS sys_operation_log;
CREATE TABLE sys_operation_log (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    user_name VARCHAR(50) COMMENT '冗余存用户名',
    module VARCHAR(30) NOT NULL,
    action VARCHAR(50) NOT NULL,
    target_type VARCHAR(30),
    target_id BIGINT,
    detail VARCHAR(500),
    ip VARCHAR(50),
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_log_target (target_type, target_id),
    INDEX idx_log_user_time (user_id, create_time),
    INDEX idx_log_time (create_time)
) ENGINE=InnoDB COMMENT='操作日志表';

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

INSERT IGNORE INTO sys_role (id, role_name, role_code, description) VALUES
    (1, '系统管理员', 'ADMIN', '维护用户和系统基础数据'),
    (2, '水库管理员', 'MANAGER', '负责水库运行数据和预警管理'),
    (3, '巡检人员', 'INSPECTOR', '负责日常巡检和隐患上报');
