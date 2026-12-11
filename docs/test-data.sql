-- =============================================================================
-- 水库运行管理系统 —— 前后端联调测试数据
-- =============================================================================
-- 定位：本文件是「联调演示数据」脚本，不是正式初始化脚本。
--       正式建库请使用 docs/schema.sql（只含表结构与 3 个登录账号 + 示例水库）。
--
-- 用法：mysql -uroot -p123456 --default-character-set=utf8mb4 < docs/test-data.sql
--
-- 特性：
--   1. 可重复执行：开头会先清掉本脚本自己生成的数据（含示例水库的业务数据，
--      但保留示例水库本身——它来自 schema.sql 的种子数据）。
--   2. 时间全部相对「执行当天」生成，任何一天执行都能得到最近 14 天的数据。
--   3. 数据严格遵守后端业务规则，可直接用于联调：
--      · 预警等级：水位预警=严重、雨量预警=一般（docs/后端设计.md §7）
--      · 预警去重：每条预警都带 monitor_data_id，改监测数据时能被正确重算
--      · 隐患流转：待处理→处理中→已处理，处理中有处理人无处理时间，
--                  已处理有处理人/处理时间/处理结果
--      · 设备：last_maintenance_date = 该设备维修记录的最大日期
--      · 枚举一律取自后端常量：设备状态 正常/故障/维修中/停用，
--        巡检状态 正常/异常，隐患等级 一般/较大/重大，
--        隐患状态 待处理/处理中/已处理，预警状态 未处理/已处理，
--        报告类型 日报/周报/月报
-- =============================================================================

USE reservoir_management;
SET NAMES utf8mb4;

-- -----------------------------------------------------------------------------
-- 0) 幂等清理：先清子表，再清主表，避免外键报错
-- -----------------------------------------------------------------------------
DROP TEMPORARY TABLE IF EXISTS tmp_seed_reservoir;
CREATE TEMPORARY TABLE tmp_seed_reservoir (
    reservoir_name VARCHAR(100) PRIMARY KEY,
    is_seed        TINYINT NOT NULL DEFAULT 0 COMMENT '1=来自 schema.sql 种子，不删除水库本身'
);
INSERT INTO tmp_seed_reservoir (reservoir_name, is_seed) VALUES
    ('示例水库', 1), ('清泉水库', 0), ('石门水库', 0),
    ('龙泉水库', 0), ('白沙河水库', 0);

-- 三个演示账号的 id 用会话变量缓存：MySQL 限制临时表不能在同一个查询里被引用两次，
-- 而隐患表要同时写入「上报人」和「处理人」，所以这里不用临时表、改用变量。
SET @uid_admin     = (SELECT id FROM sys_user WHERE username = 'admin');
SET @uid_manager   = (SELECT id FROM sys_user WHERE username = 'manager01');
SET @uid_inspector = (SELECT id FROM sys_user WHERE username = 'inspector01');

-- 设备维修记录（三级子表）
DELETE m FROM equipment_maintenance_record m
    JOIN equipment_info e ON e.id = m.equipment_id
    JOIN reservoir_info r ON r.id = e.reservoir_id
    JOIN tmp_seed_reservoir t ON t.reservoir_name = r.reservoir_name;

DELETE e FROM equipment_info e
    JOIN reservoir_info r ON r.id = e.reservoir_id
    JOIN tmp_seed_reservoir t ON t.reservoir_name = r.reservoir_name;

DELETE i FROM inspection_record i
    JOIN reservoir_info r ON r.id = i.reservoir_id
    JOIN tmp_seed_reservoir t ON t.reservoir_name = r.reservoir_name;

DELETE h FROM hazard_record h
    JOIN reservoir_info r ON r.id = h.reservoir_id
    JOIN tmp_seed_reservoir t ON t.reservoir_name = r.reservoir_name;

DELETE a FROM ai_report a
    JOIN reservoir_info r ON r.id = a.reservoir_id
    JOIN tmp_seed_reservoir t ON t.reservoir_name = r.reservoir_name;

DELETE w FROM warning_record w
    JOIN reservoir_info r ON r.id = w.reservoir_id
    JOIN tmp_seed_reservoir t ON t.reservoir_name = r.reservoir_name;

DELETE m FROM monitor_data m
    JOIN reservoir_info r ON r.id = m.reservoir_id
    JOIN tmp_seed_reservoir t ON t.reservoir_name = r.reservoir_name;

-- 只删本脚本新增的 4 座水库，示例水库保留
DELETE r FROM reservoir_info r
    JOIN tmp_seed_reservoir t ON t.reservoir_name = r.reservoir_name
 WHERE t.is_seed = 0;

-- 重置自增计数器：DELETE 不会重置它，不重置的话反复执行本脚本会让自增 id 越来越大。
-- 表为空时重置为 1；若表里仍有非本脚本的数据，MySQL 会自动取 max(id)+1，不会撞号。
ALTER TABLE reservoir_info                AUTO_INCREMENT = 1;
ALTER TABLE monitor_data                  AUTO_INCREMENT = 1;
ALTER TABLE warning_record                AUTO_INCREMENT = 1;
ALTER TABLE equipment_info                AUTO_INCREMENT = 1;
ALTER TABLE equipment_maintenance_record  AUTO_INCREMENT = 1;
ALTER TABLE inspection_record             AUTO_INCREMENT = 1;
ALTER TABLE hazard_record                 AUTO_INCREMENT = 1;
ALTER TABLE ai_report                     AUTO_INCREMENT = 1;


-- -----------------------------------------------------------------------------
-- 1) 水库基础信息：在示例水库之外再补 4 座，覆盖不同规模与阈值
-- -----------------------------------------------------------------------------
INSERT INTO reservoir_info (reservoir_name, location, management_unit, designed_capacity,
                            normal_water_level, warning_water_level, warning_rainfall, description)
VALUES
    ('清泉水库',  '浙江省衢州市柯城区', '清泉水库管理处', 8600.00, 132.50, 136.00, 60.00,
     '中型水库，以灌溉、防洪为主，兼有发电功能'),
    ('石门水库',  '福建省南平市建阳区', '石门水库管理所', 5200.00, 108.00, 112.50, 55.00,
     '以城乡供水、防洪为主，坝型为混凝土重力坝'),
    ('龙泉水库',  '江西省吉安市青原区', '龙泉水库管理局', 3100.00,  95.20,  98.00, 45.00,
     '小型水库，承担下游农田灌溉与防洪任务'),
    ('白沙河水库', '广东省韶关市曲江区', '白沙河水库管理处', 12000.00, 145.00, 148.50, 70.00,
     '大型水库，流域面积广，汛期调度频繁');


-- -----------------------------------------------------------------------------
-- 2) 监测数据：近 14 天、每天 4 个整点时段（00/06/12/18 时），去掉未来的时段
--    水位分三段模拟：前天起超警戒（触发预警）→ 前 2~5 天涨水期 → 更早平稳期
--    雨量只在最近两天的 12:00 时段超过预警雨量，用于触发雨量预警
-- -----------------------------------------------------------------------------
INSERT INTO monitor_data (reservoir_id, monitor_time, water_level, rainfall,
                          storage_capacity, data_source, remark)
SELECT x.reservoir_id,
       x.monitor_time,
       ROUND(x.wl, 2),
       ROUND(x.rf, 2),
       ROUND(x.designed_capacity * LEAST(0.95, GREATEST(0.30, 0.62 + 0.030 * (x.wl - x.normal_water_level))), 2),
       x.data_source,
       x.remark
FROM (
    SELECT g.reservoir_id,
           g.designed_capacity,
           g.normal_water_level,
           DATE_SUB(DATE_ADD(CURDATE(), INTERVAL g.st * 6 HOUR), INTERVAL g.dy DAY) AS monitor_time,
           CASE
               WHEN g.dy <= 1 THEN g.warning_water_level + 0.35 + 0.20 * (1 - g.dy) + 0.05 * g.st
               WHEN g.dy <= 5 THEN g.warning_water_level - 0.25 - 0.28 * (g.dy - 2) + 0.05 * g.st
               ELSE g.warning_water_level - 1.20 - 0.16 * (g.dy - 6) + 0.04 * g.st
           END AS wl,
           g.warning_rainfall * CASE
               WHEN g.dy <= 1 THEN CASE g.st WHEN 0 THEN 0.15 WHEN 1 THEN 0.45 WHEN 2 THEN 1.25 ELSE 0.60 END
               WHEN g.dy <= 5 THEN CASE g.st WHEN 0 THEN 0.10 WHEN 1 THEN 0.30 WHEN 2 THEN 0.55 ELSE 0.25 END
               ELSE CASE g.st WHEN 0 THEN 0.00 WHEN 1 THEN 0.08 WHEN 2 THEN 0.12 ELSE 0.00 END
           END AS rf,
           CASE WHEN g.st IN (0, 3) THEN '人工录入' ELSE '自动监测站' END AS data_source,
           CASE WHEN g.dy <= 1 THEN '汛期加密观测'
                WHEN g.dy <= 5 THEN '降雨过程加密观测'
                ELSE NULL END AS remark
    FROM (
        SELECT r.id AS reservoir_id, r.designed_capacity, r.normal_water_level,
               r.warning_water_level, r.warning_rainfall,
               ga.n * 4 + gb.n AS dy,
               gs.n            AS st
        FROM reservoir_info r
        JOIN tmp_seed_reservoir t ON t.reservoir_name = r.reservoir_name
        CROSS JOIN (SELECT 0 AS n UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3) ga
        CROSS JOIN (SELECT 0 AS n UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3) gb
        CROSS JOIN (SELECT 0 AS n UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3) gs
        WHERE ga.n * 4 + gb.n <= 13
    ) g
) x
WHERE x.monitor_time <= NOW()
ORDER BY x.monitor_time, x.reservoir_id;   -- 让自增 id 与监测时间同序，数据看起来更自然


-- -----------------------------------------------------------------------------
-- 3) 预警记录：按 docs/后端设计.md §7 的规则从监测数据派生
--    水位 >= 警戒水位 -> 水位预警（严重）；雨量 >= 预警雨量 -> 雨量预警（一般）
--    今天产生的保持「未处理」，更早的标记「已处理」并补齐处理人/时间/结果
-- -----------------------------------------------------------------------------
INSERT INTO warning_record (reservoir_id, monitor_data_id, warning_type, warning_value,
                            warning_threshold, warning_level, warning_content,
                            process_status, handler_id, process_result, create_time, process_time)
SELECT m.reservoir_id,
       m.id,
       '水位预警',
       m.water_level,
       r.warning_water_level,
       '严重',
       CONCAT('水位达到警戒水位，当前值 ', m.water_level, ' m，警戒水位 ', r.warning_water_level, ' m'),
       CASE WHEN DATEDIFF(CURDATE(), DATE(m.monitor_time)) >= 1 THEN '已处理' ELSE '未处理' END,
       CASE WHEN DATEDIFF(CURDATE(), DATE(m.monitor_time)) >= 1
            THEN @uid_manager END,
       CASE WHEN DATEDIFF(CURDATE(), DATE(m.monitor_time)) >= 1
            THEN '按调度方案开启溢洪道预泄，水位已回落至警戒水位以下，观测频次加密至每 1 小时一次。' END,
       m.monitor_time,
       CASE WHEN DATEDIFF(CURDATE(), DATE(m.monitor_time)) >= 1
            THEN DATE_ADD(m.monitor_time, INTERVAL 3 HOUR) END
FROM monitor_data m
JOIN reservoir_info r ON r.id = m.reservoir_id
JOIN tmp_seed_reservoir t ON t.reservoir_name = r.reservoir_name
WHERE m.water_level >= r.warning_water_level;

INSERT INTO warning_record (reservoir_id, monitor_data_id, warning_type, warning_value,
                            warning_threshold, warning_level, warning_content,
                            process_status, handler_id, process_result, create_time, process_time)
SELECT m.reservoir_id,
       m.id,
       '雨量预警',
       m.rainfall,
       r.warning_rainfall,
       '一般',
       CONCAT('雨量达到预警雨量，当前值 ', m.rainfall, ' mm，预警雨量 ', r.warning_rainfall, ' mm'),
       CASE WHEN DATEDIFF(CURDATE(), DATE(m.monitor_time)) >= 1 THEN '已处理' ELSE '未处理' END,
       CASE WHEN DATEDIFF(CURDATE(), DATE(m.monitor_time)) >= 1
            THEN @uid_admin END,
       CASE WHEN DATEDIFF(CURDATE(), DATE(m.monitor_time)) >= 1
            THEN '已通知下游乡镇做好防范，完成排水沟渠与涵管巡查，雨后复查无异常。' END,
       m.monitor_time,
       CASE WHEN DATEDIFF(CURDATE(), DATE(m.monitor_time)) >= 1
            THEN DATE_ADD(m.monitor_time, INTERVAL 2 HOUR) END
FROM monitor_data m
JOIN reservoir_info r ON r.id = m.reservoir_id
JOIN tmp_seed_reservoir t ON t.reservoir_name = r.reservoir_name
WHERE m.rainfall >= r.warning_rainfall;


-- -----------------------------------------------------------------------------
-- 4) 设备台账：14 台，覆盖 正常 / 故障 / 维修中 / 停用 四种状态
--    设备名全局唯一，便于后续维修记录用子查询定位
-- -----------------------------------------------------------------------------
INSERT INTO equipment_info (reservoir_id, equipment_name, equipment_type, location, status,
                            purchase_date, last_maintenance_date, description)
VALUES
    ((SELECT id FROM reservoir_info WHERE reservoir_name = '示例水库'),
     '示例水库主坝', '大坝', '坝轴线 0+000～0+320', '正常', '2015-06-18', NULL,
     '黏土心墙土石坝，坝长 320 m，最大坝高 28.5 m'),
    ((SELECT id FROM reservoir_info WHERE reservoir_name = '示例水库'),
     '示例水库溢洪道闸门', '闸门', '溢洪道进口', '维修中', '2016-04-02', NULL,
     '弧形钢闸门 2 孔，单孔净宽 6 m，配卷扬式启闭机'),
    ((SELECT id FROM reservoir_info WHERE reservoir_name = '示例水库'),
     '示例水库水位自动监测站', '监测设备', '坝前左岸', '正常', '2021-09-10', NULL,
     '雷达水位计，数据每 6 小时自动上报'),

    ((SELECT id FROM reservoir_info WHERE reservoir_name = '清泉水库'),
     '清泉水库主坝', '大坝', '坝轴线 0+000～0+480', '正常', '2012-11-25', NULL,
     '均质土坝，坝长 480 m，最大坝高 22.0 m'),
    ((SELECT id FROM reservoir_info WHERE reservoir_name = '清泉水库'),
     '清泉水库输水隧洞闸门', '闸门', '输水隧洞进口', '故障', '2013-07-19', NULL,
     '平板钢闸门，启闭机限位装置失灵，待更换'),
    ((SELECT id FROM reservoir_info WHERE reservoir_name = '清泉水库'),
     '清泉水库雨量监测站', '监测设备', '库区右岸', '正常', '2020-05-16', NULL,
     '翻斗式雨量计，采样间隔 5 分钟'),

    ((SELECT id FROM reservoir_info WHERE reservoir_name = '石门水库'),
     '石门水库重力坝', '大坝', '坝轴线 0+000～0+265', '正常', '2010-03-08', NULL,
     '混凝土重力坝，坝长 265 m，最大坝高 45.0 m'),
    ((SELECT id FROM reservoir_info WHERE reservoir_name = '石门水库'),
     '石门水库坝后灌溉泵站', '泵站', '坝后灌溉泵站', '正常', '2014-08-30', NULL,
     '3 台卧式离心泵，单机设计流量 1.2 m³/s'),
    ((SELECT id FROM reservoir_info WHERE reservoir_name = '石门水库'),
     '石门水库备用柴油发电机', '备用电源', '管理房配电室', '停用', '2014-08-30', NULL,
     '120 kW 备用电源，长期停用待报废'),

    ((SELECT id FROM reservoir_info WHERE reservoir_name = '龙泉水库'),
     '龙泉水库均质土坝', '大坝', '坝轴线 0+000～0+180', '维修中', '2008-05-12', NULL,
     '均质土坝，坝长 180 m，正在实施坝面护坡修复'),
    ((SELECT id FROM reservoir_info WHERE reservoir_name = '龙泉水库'),
     '龙泉水库放水涵管闸门', '闸门', '放水涵管出口', '正常', '2009-10-21', NULL,
     '铸铁闸门，手动螺杆启闭'),

    ((SELECT id FROM reservoir_info WHERE reservoir_name = '白沙河水库'),
     '白沙河水库主坝', '大坝', '坝轴线 0+000～0+620', '正常', '2009-12-05', NULL,
     '黏土斜墙堆石坝，坝长 620 m，最大坝高 52.0 m'),
    ((SELECT id FROM reservoir_info WHERE reservoir_name = '白沙河水库'),
     '白沙河水库水位监测站', '监测设备', '坝前右岸', '故障', '2019-04-18', NULL,
     '压力式水位计，通讯模块离线'),
    ((SELECT id FROM reservoir_info WHERE reservoir_name = '白沙河水库'),
     '白沙河水库泄洪闸门', '闸门', '泄洪闸', '正常', '2010-06-24', NULL,
     '弧形钢闸门 5 孔，液压启闭机');


-- -----------------------------------------------------------------------------
-- 5) 设备维修记录：8 条，登记后把设备的最近维护日期同步为最新一条维修日期
--    （与后端 EquipmentServiceImpl 的"仅当本次更晚时同步"规则结果一致）
-- -----------------------------------------------------------------------------
INSERT INTO equipment_maintenance_record (equipment_id, maintenance_time, maintenance_content,
                                          maintenance_person, maintenance_cost, remark)
VALUES
    ((SELECT id FROM equipment_info WHERE equipment_name = '示例水库溢洪道闸门'),
     DATE_SUB(NOW(), INTERVAL 120 HOUR), '更换左侧启闭机钢丝绳与行程限位开关，闸门开度重新校准',
     '张建国', 8600.00, '停机检修，预计 3 天完成'),
    ((SELECT id FROM equipment_info WHERE equipment_name = '示例水库溢洪道闸门'),
     DATE_SUB(NOW(), INTERVAL 4400 HOUR), '闸门止水橡皮更换，门叶防腐涂层局部修补',
     '张建国', 12400.00, '汛前例行检修'),
    ((SELECT id FROM equipment_info WHERE equipment_name = '示例水库水位自动监测站'),
     DATE_SUB(NOW(), INTERVAL 2300 HOUR), '雷达探头清洁与零点标定，更换太阳能蓄电池',
     '李伟', 1800.00, '标定后与人工读数偏差 0.01 m'),
    ((SELECT id FROM equipment_info WHERE equipment_name = '清泉水库输水隧洞闸门'),
     DATE_SUB(NOW(), INTERVAL 70 HOUR), '排查启闭机限位失灵，初步判断为行程开关损坏，待备件到货',
     '王海涛', 0.00, '临时采用手动螺杆启闭并挂牌警示'),
    ((SELECT id FROM equipment_info WHERE equipment_name = '清泉水库输水隧洞闸门'),
     DATE_SUB(NOW(), INTERVAL 4500 HOUR), '年度启闭试验与门槽清淤',
     '王海涛', 3200.00, '启闭试验 3 次，动作正常'),
    ((SELECT id FROM equipment_info WHERE equipment_name = '清泉水库雨量监测站'),
     DATE_SUB(NOW(), INTERVAL 1900 HOUR), '翻斗机构清洗，更换计数干簧管',
     '李伟', 900.00, '与邻站比对雨量偏差在允许范围内'),
    ((SELECT id FROM equipment_info WHERE equipment_name = '石门水库坝后灌溉泵站'),
     DATE_SUB(NOW(), INTERVAL 2000 HOUR), '更换联轴器弹性块，机组重新找正',
     '陈志强', 5600.00, '试运行振动值 2.1 mm/s，合格'),
    ((SELECT id FROM equipment_info WHERE equipment_name = '龙泉水库均质土坝'),
     DATE_SUB(NOW(), INTERVAL 170 HOUR), '坝面护坡局部拆除重建，铺设反滤层与干砌石',
     '刘国庆', 28600.00, '施工中，计划汛后完成'),
    ((SELECT id FROM equipment_info WHERE equipment_name = '白沙河水库水位监测站'),
     DATE_SUB(NOW(), INTERVAL 100 HOUR), '检查通讯模块供电与天线，判断模块损坏待更换',
     '李伟', 0.00, '已临时恢复人工观测频次'),
    ((SELECT id FROM equipment_info WHERE equipment_name = '白沙河水库泄洪闸门'),
     DATE_SUB(NOW(), INTERVAL 1130 HOUR), '液压系统换油、油泵检修，闸门全行程动作试验',
     '陈志强', 15800.00, '压力恢复至额定值 16 MPa');

-- 同步最近维护日期（仅限本脚本涉及的水库，避免影响其他数据）
UPDATE equipment_info e
   SET e.last_maintenance_date = (
        SELECT MAX(DATE(m.maintenance_time))
          FROM equipment_maintenance_record m
         WHERE m.equipment_id = e.id)
 WHERE EXISTS (SELECT 1 FROM equipment_maintenance_record m WHERE m.equipment_id = e.id)
   AND e.reservoir_id IN (SELECT r.id FROM reservoir_info r
                           JOIN tmp_seed_reservoir t ON t.reservoir_name = r.reservoir_name);


-- -----------------------------------------------------------------------------
-- 6) 巡检记录：14 天内隔天一次，5 座水库共 35 条；含 5 条「异常」
--    巡检人统一为 inspector01，便于验证 INSPECTOR 的「仅本人数据」范围过滤
-- -----------------------------------------------------------------------------
INSERT INTO inspection_record (reservoir_id, inspector_id, inspection_time, inspection_content,
                               inspection_result, status, attachment_url)
SELECT r.id,
       @uid_inspector,
       DATE_SUB(DATE_ADD(CURDATE(), INTERVAL 8 HOUR), INTERVAL g.dy DAY),
       CASE MOD(g.dy, 3)
           WHEN 0 THEN '巡查坝顶路面、坝坡排水沟及溢洪道进口，重点检查有无裂缝、渗水与塌陷。'
           WHEN 1 THEN '检查启闭机房设备运行状况、闸门止水与电气控制回路，记录闸门开度指示。'
           ELSE '巡查库区周边岸坡、监测设施供电与通讯状态，核对遥测数据与人工观测读数。'
       END,
       CASE WHEN g.dy = 4
            THEN '坝坡右岸发现局部渗水痕迹，已拍照记录并上报隐患，安排持续观察。'
            ELSE '各项设施运行正常，未发现明显异常。'
       END,
       CASE WHEN g.dy = 4 THEN '异常' ELSE '正常' END,
       NULL
FROM (
    SELECT ga.n * 4 + gb.n AS dy
    FROM (SELECT 0 AS n UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3) ga
    CROSS JOIN (SELECT 0 AS n UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3) gb
    WHERE ga.n * 4 + gb.n <= 12 AND MOD(ga.n * 4 + gb.n, 2) = 0
) g
CROSS JOIN reservoir_info r
WHERE r.reservoir_name IN (SELECT reservoir_name FROM tmp_seed_reservoir);


-- -----------------------------------------------------------------------------
-- 7) 隐患记录：12 条，覆盖 3 个等级 × 3 个处理状态
--    待处理：无处理人/无结果/无处理时间
--    处理中：有处理人/有处置进展/无处理时间
--    已处理：有处理人/有处理结果/有处理时间（后端仅在转为「已处理」时才写 handle_time）
--    派生表列含义：rep_h = 上报时间距今小时数，hdl_h = 处理时间距今小时数
--    （NULL 表示不写该时间；hdl_h 必须小于 rep_h，取值越小代表时间越晚）
-- -----------------------------------------------------------------------------
INSERT INTO hazard_record (reservoir_id, reporter_id, hazard_title, hazard_content, hazard_level,
                           process_status, handler_id, handle_result, report_time, handle_time)
SELECT r.id,
       CASE x.rep_k WHEN 'admin' THEN @uid_admin WHEN 'manager' THEN @uid_manager
                    ELSE @uid_inspector END,
       x.title,
       x.content,
       x.lvl,
       x.st,
       CASE x.hdl_k WHEN 'admin' THEN @uid_admin WHEN 'manager' THEN @uid_manager
                    WHEN 'inspector' THEN @uid_inspector ELSE NULL END,
       x.result,
       DATE_SUB(NOW(), INTERVAL x.rep_h HOUR),
       CASE WHEN x.hdl_h IS NULL THEN NULL ELSE DATE_SUB(NOW(), INTERVAL x.hdl_h HOUR) END
FROM (
    SELECT '示例水库' AS rn, 'inspector' AS rep_k, '溢洪道左侧翼墙勾缝脱落' AS title,
           '溢洪道左侧翼墙砂浆勾缝大面积脱落，局部砌石松动，汛期过流存在冲蚀风险。' AS content,
           '一般' AS lvl, '待处理' AS st,
           CAST(NULL AS CHAR(20)) AS hdl_k, CAST(NULL AS CHAR(500)) AS result,
           26 AS rep_h, CAST(NULL AS SIGNED) AS hdl_h
    UNION ALL
    SELECT '清泉水库', 'inspector', '输水隧洞闸门启闭机限位失灵',
           '输水隧洞闸门卷扬启闭机上限位开关失灵，闸门到达全开位置后无法自动停机。',
           '较大', '待处理', NULL, NULL, 49, NULL
    UNION ALL
    SELECT '白沙河水库', 'inspector', '主坝下游坡脚发现渗水点',
           '主坝下游坡脚 0+180 附近出现明显渗水点，渗水清澈但流量随库水位上升而增大。',
           '重大', '待处理', NULL, NULL, 20, NULL
    UNION ALL
    SELECT '龙泉水库', 'inspector', '坝顶照明线路老化',
           '坝顶照明线路绝缘层老化开裂，雨天存在漏电隐患，夜间巡查照明不足。',
           '一般', '处理中', 'manager', '已联系供电所更换线缆，材料已进场，施工进行中。', 122, NULL
    UNION ALL
    SELECT '示例水库', 'inspector', '水位自动监测站数据偶发中断',
           '水位自动监测站近一周出现 3 次数据中断，每次持续约 2 小时，恢复后数据正常。',
           '较大', '处理中', 'manager', '现场勘察完成，判定为通讯模块接触不良，正在更换模块。', 97, NULL
    UNION ALL
    SELECT '石门水库', 'manager', '重力坝坝体出现竖向裂缝',
           '重力坝 3 号坝段上游面发现一条竖向裂缝，长度约 4.5 m，宽度约 0.3 mm。',
           '重大', '处理中', 'admin', '已委托省水利科学研究院开展裂缝深度检测，等待检测报告。', 145, NULL
    UNION ALL
    SELECT '示例水库', 'inspector', '坝顶路面局部积水',
           '坝顶路面 0+120 处排水不畅，降雨后积水深度约 5 cm，影响巡查车辆通行。',
           '一般', '已处理', 'manager', '已疏通排水沟并修补路面，复查降雨后无积水。', 288, 283
    UNION ALL
    SELECT '清泉水库', 'inspector', '库区警示标识牌倾倒',
           '库区取水口附近两块禁止游泳警示牌因基础松动倾倒。',
           '一般', '已处理', 'manager', '已重新安装警示牌并加装混凝土基座加固。', 336, 312
    UNION ALL
    SELECT '石门水库', 'inspector', '灌溉泵站机组振动异常',
           '灌溉泵站 2 号机组运行时振动明显增大，伴有周期性异响。',
           '较大', '已处理', 'manager', '更换联轴器弹性块并重新找正，试运行振动值合格。', 432, 384
    UNION ALL
    SELECT '龙泉水库', 'inspector', '库区围栏局部破损',
           '库区北侧围栏两处立柱倒伏、网片缺失，存在人员误入风险。',
           '一般', '已处理', 'manager', '已修复围栏立柱并加装防攀爬网片。', 480, 456
    UNION ALL
    SELECT '白沙河水库', 'manager', '泄洪闸液压系统压力不足',
           '泄洪闸 3 号孔液压启闭机系统压力不足，闸门启闭时间明显延长。',
           '较大', '已处理', 'admin', '更换液压油并检修油泵，压力恢复至额定值 16 MPa。', 600, 592
    UNION ALL
    SELECT '示例水库', 'inspector', '管理房消防器材过期',
           '管理房配置的 4 具干粉灭火器已超过检验有效期。',
           '一般', '已处理', 'admin', '已更换全部灭火器并重新登记消防器材台账。', 672, 668
) x
JOIN reservoir_info r ON r.reservoir_name = x.rn;


-- -----------------------------------------------------------------------------
-- 8) AI 运行报告：6 份，覆盖 日报 / 周报 / 月报 三种类型
-- -----------------------------------------------------------------------------
INSERT INTO ai_report (reservoir_id, report_title, report_type, report_content, generated_by, create_time)
SELECT r.id,
       CONCAT(r.reservoir_name, ' ',
              DATE_FORMAT(DATE_SUB(NOW(), INTERVAL x.h HOUR), '%Y-%m-%d'), ' 运行', x.rtype),
       x.rtype,
       x.content,
       CASE x.gen_k WHEN 'admin' THEN @uid_admin ELSE @uid_manager END,
       DATE_SUB(NOW(), INTERVAL x.h HOUR)
FROM (
    SELECT '示例水库' AS rn, '日报' AS rtype, 'manager' AS gen_k, 5 AS h,
           CONCAT('示例水库运行日报\n',
                  '一、水情概况：当前水位 125.45 m，已超警戒水位 125.00 m，库容 998.51 万m³，占总库容 78.0%。\n',
                  '二、雨情概况：本日累计雨量 30.0 mm，已达预警雨量 50.00 mm 的 60%。\n',
                  '三、预警情况：本日新生成水位预警 3 条（严重），均已推送值班人员。\n',
                  '四、设备情况：主坝、水位自动监测站运行正常；溢洪道闸门处于维修中状态。\n',
                  '五、建议：维持汛期加密观测频次，密切关注上游来水，做好预泄调度准备。') AS content
    UNION ALL
    SELECT '清泉水库', '日报', 'manager', 8,
           CONCAT('清泉水库运行日报\n',
                  '一、水情概况：当前水位 136.40 m，超出警戒水位 136.00 m，库容 5927.30 万m³。\n',
                  '二、雨情概况：本日累计雨量 27.0 mm，未达预警雨量 60.00 mm。\n',
                  '三、预警情况：水位预警 3 条（严重）待处理，已通知水库管理所负责人。\n',
                  '四、设备情况：输水隧洞闸门启闭机限位失灵，处于故障状态，已转为手动操作并挂牌警示。\n',
                  '五、建议：优先安排闸门备件采购，避免影响后续调度操作。') 
    UNION ALL
    SELECT '石门水库', '周报', 'admin', 30,
           CONCAT('石门水库运行周报（近 7 天）\n',
                  '一、水情概况：周内水位由 111.05 m 回升至 112.85 m，最高超出警戒水位 0.35 m，呈先涨后落走势。\n',
                  '二、雨情概况：周内出现两次降雨过程，单日最大雨量 33.0 mm。\n',
                  '三、预警情况：累计生成预警 25 条，其中水位预警 20 条（严重）、雨量预警 5 条（一般），已处理 20 条。\n',
                  '四、隐患情况：在册隐患 3 条，其中重力坝坝体裂缝为重大隐患，正在等待检测报告。\n',
                  '五、建议：加快裂缝检测进度，汛期加强对裂缝渗水情况的观测记录。') 
    UNION ALL
    SELECT '龙泉水库', '周报', 'manager', 52,
           CONCAT('龙泉水库运行周报（近 7 天）\n',
                  '一、水情概况：周内水位稳定在 97.20～98.75 m 区间，最高超出警戒水位 0.75 m。\n',
                  '二、雨情概况：周内累计雨量 65.0 mm，以小雨为主。\n',
                  '三、设备情况：均质土坝坝面护坡修复施工中；放水涵管闸门运行正常。\n',
                  '四、隐患情况：坝顶照明线路老化隐患处理中，坝面护坡修复预计汛后完工。\n',
                  '五、建议：施工期间加强坝体渗流观测，严禁在坝面堆载。') 
    UNION ALL
    SELECT '白沙河水库', '月报', 'admin', 96,
           CONCAT('白沙河水库运行月报\n',
                  '一、水情概况：月内水位在 146.20～149.16 m 区间波动，两次超出警戒水位 148.50 m，最高超出 0.66 m。\n',
                  '二、雨情概况：月内累计雨量 286.0 mm，共出现 5 次有效降雨过程。\n',
                  '三、预警情况：累计生成预警 25 条，全部处置完毕，无超期未处理预警。\n',
                  '四、设备情况：水位监测站通讯模块故障待更换，泄洪闸门已完成年度检修。\n',
                  '五、隐患情况：月内上报隐患 2 条，均已处置闭环。\n',
                  '六、建议：汛末开展一次全库设备状态复核，补装水位监测站备用通讯链路。') 
    UNION ALL
    SELECT '示例水库', '月报', 'admin', 120,
           CONCAT('示例水库运行月报\n',
                  '一、水情概况：本月水位总体呈上涨趋势，由月初 121.80 m 升至月末 125.45 m，月末持续超警戒运行。\n',
                  '二、雨情概况：本月累计雨量 246.0 mm，降水集中在月末连续降雨过程。\n',
                  '三、预警情况：累计生成水位预警 40 条（严重）、雨量预警 10 条（一般），已处理 25 条，未处理 20 条。\n',
                  '四、设备情况：溢洪道闸门维修中，水位自动监测站正常运行且已完成年度标定。\n',
                  '五、隐患情况：本月上报隐患 4 条，其中 2 条已闭环、1 条处理中、1 条待处理。\n',
                  '六、建议：月末水位持续超警戒，建议按调度方案实施预泄，并做好下游预警通知。') 
) x
JOIN reservoir_info r ON r.reservoir_name = x.rn;


-- -----------------------------------------------------------------------------
-- 9) 汇总核对：执行完可直接看这段输出确认数据规模
--    临时表在同一查询里只能引用一次，故把涉及的水库 id 先缓存进变量
-- -----------------------------------------------------------------------------
SET @seed_ids = (SELECT GROUP_CONCAT(id) FROM reservoir_info
                  WHERE reservoir_name IN (SELECT reservoir_name FROM tmp_seed_reservoir));

SELECT 'reservoir_info' AS `表`, COUNT(*) AS `行数`,
       CONCAT('其中本脚本新增 ', SUM(reservoir_name <> '示例水库')) AS `备注`
  FROM reservoir_info WHERE FIND_IN_SET(id, @seed_ids)
UNION ALL SELECT 'monitor_data', COUNT(*), '近 14 天每 6 小时一条，已剔除未来时段'
  FROM monitor_data WHERE FIND_IN_SET(reservoir_id, @seed_ids)
UNION ALL SELECT 'warning_record', COUNT(*), CONCAT('未处理 ', SUM(process_status = '未处理'), ' / 已处理 ', SUM(process_status = '已处理'))
  FROM warning_record WHERE FIND_IN_SET(reservoir_id, @seed_ids)
UNION ALL SELECT 'equipment_info', COUNT(*), CONCAT('正常 ', SUM(status = '正常'), ' / 故障 ', SUM(status = '故障'), ' / 维修中 ', SUM(status = '维修中'), ' / 停用 ', SUM(status = '停用'))
  FROM equipment_info WHERE FIND_IN_SET(reservoir_id, @seed_ids)
UNION ALL SELECT 'equipment_maintenance_record', COUNT(*), '关联设备维修历史'
  FROM equipment_maintenance_record
 WHERE equipment_id IN (SELECT id FROM equipment_info WHERE FIND_IN_SET(reservoir_id, @seed_ids))
UNION ALL SELECT 'inspection_record', COUNT(*), CONCAT('正常 ', SUM(status = '正常'), ' / 异常 ', SUM(status = '异常'))
  FROM inspection_record WHERE FIND_IN_SET(reservoir_id, @seed_ids)
UNION ALL SELECT 'hazard_record', COUNT(*), CONCAT('待处理 ', SUM(process_status = '待处理'), ' / 处理中 ', SUM(process_status = '处理中'), ' / 已处理 ', SUM(process_status = '已处理'))
  FROM hazard_record WHERE FIND_IN_SET(reservoir_id, @seed_ids)
UNION ALL SELECT 'ai_report', COUNT(*), CONCAT('日报 ', SUM(report_type = '日报'), ' / 周报 ', SUM(report_type = '周报'), ' / 月报 ', SUM(report_type = '月报'))
  FROM ai_report WHERE FIND_IN_SET(reservoir_id, @seed_ids);

DROP TEMPORARY TABLE IF EXISTS tmp_seed_reservoir;

-- ============================================================
-- P0 趋势提示演示序列（白沙河水库）
-- 24 小时内每小时一条，共 25 条；水位 147.60 → 148.368 m（+0.032 m/h），
-- 警戒水位 148.50 m。窗口右端取 2026-09-21 00:00，
-- 外推 6h = 148.56 m 越限，预计约 5h 后接近警戒，可稳定触发趋势提示。
-- 该序列与 9-19 的存量数据间隔 12h，但恰好落在 24h 分析窗口之外，
-- 不会触发 GAP_TOO_LARGE。
-- ============================================================
SET @trend_rsv = (SELECT id FROM reservoir_info WHERE reservoir_name = '白沙河水库' LIMIT 1);

DROP TEMPORARY TABLE IF EXISTS tmp_trend_seq;
CREATE TEMPORARY TABLE tmp_trend_seq (n INT NOT NULL);
INSERT INTO tmp_trend_seq (n) VALUES
 (0),(1),(2),(3),(4),(5),(6),(7),(8),(9),(10),(11),(12),
 (13),(14),(15),(16),(17),(18),(19),(20),(21),(22),(23),(24);

INSERT INTO monitor_data (reservoir_id, monitor_time, water_level, rainfall,
                          storage_capacity, data_source, remark)
SELECT @trend_rsv,
       DATE_ADD('2026-09-20 00:00:00', INTERVAL n HOUR),
       ROUND(147.60 + 0.032 * n, 2),
       NULL,
       ROUND(8000 + 12 * n, 2),
       '趋势演示',
       CONCAT('P0趋势演示 第 ', n, ' 小时')
  FROM tmp_trend_seq;

DROP TEMPORARY TABLE IF EXISTS tmp_trend_seq;

SELECT COUNT(*) AS trend_demo_points,
       MIN(monitor_time) AS window_start,
       MAX(monitor_time) AS window_end,
       MIN(water_level) AS first_level,
       MAX(water_level) AS last_level
  FROM monitor_data
 WHERE reservoir_id = @trend_rsv AND data_source = '趋势演示';
