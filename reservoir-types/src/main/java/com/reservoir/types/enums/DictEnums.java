package com.reservoir.types.enums;

/**
 * 业务状态字典。取值必须与数据库及前端 constants/dict.js 逐字一致。
 * 本文件是后端枚举的单一事实源。
 */
public final class DictEnums {

    private DictEnums() {
    }

    /** 设备运行状态 */
    public enum EquipmentStatus {
        NORMAL("正常"), FAULT("故障"), MAINTAINING("维修中"), DISABLED("停用");
        private final String code;
        EquipmentStatus(String code) { this.code = code; }
        public String getCode() { return code; }
    }

    /** 巡检状态 */
    public enum InspectionStatus {
        NORMAL("正常"), ABNORMAL("异常"), UNCHECKED("无法检查");
        private final String code;
        InspectionStatus(String code) { this.code = code; }
        public String getCode() { return code; }
    }

    /** 隐患等级（工程安全等级） */
    public enum HazardLevel {
        GENERAL("一般"), MAJOR("较大"), CRITICAL("重大");
        private final String code;
        HazardLevel(String code) { this.code = code; }
        public String getCode() { return code; }
    }

    /** 隐患内部处理优先级，不替代工程安全等级 */
    public enum HazardPriority {
        GENERAL("一般"), URGENT("紧急");
        private final String code;
        HazardPriority(String code) { this.code = code; }
        public String getCode() { return code; }
    }

    /** 隐患处理状态（四态） */
    public enum HazardProcessStatus {
        PENDING("待处理"), PROCESSING("处理中"), PENDING_REVIEW("待复核"), PROCESSED("已处理");
        private final String code;
        HazardProcessStatus(String code) { this.code = code; }
        public String getCode() { return code; }
    }

    /** 预警类型 */
    public enum WarningType {
        WATER_LEVEL("水位预警"), RAINFALL("雨量预警"), TREND("水位趋势提示");
        private final String code;
        WarningType(String code) { this.code = code; }
        public String getCode() { return code; }
    }

    /** 预警处理方式（P2）：转隐患为默认"已处理"之外的处置出口 */
    public enum WarningProcessDecision {
        PROCESSED("已处理"), NO_NEED("无需处理"), TRANSFER("转隐患");
        private final String code;
        WarningProcessDecision(String code) { this.code = code; }
        public String getCode() { return code; }
    }

    /** 预警等级 */
    public enum WarningLevel {
        SEVERE("严重"), GENERAL("一般"), HINT("提示");
        private final String code;
        WarningLevel(String code) { this.code = code; }
        public String getCode() { return code; }
    }

    /** 预警处理状态 */
    public enum WarningProcessStatus {
        UNPROCESSED("未处理"), PROCESSED("已处理");
        private final String code;
        WarningProcessStatus(String code) { this.code = code; }
        public String getCode() { return code; }
    }

    /** 预警处置方式 */
    public enum WarningDecision {
        IGNORED("无需处理"), RESOLVED("已处理"), TRANSFERRED("转隐患");
        private final String code;
        WarningDecision(String code) { this.code = code; }
        public String getCode() { return code; }
    }

    /** 报告类型 */
    public enum ReportType {
        DAILY("日报"), WEEKLY("周报"), MONTHLY("月报");
        private final String code;
        ReportType(String code) { this.code = code; }
        public String getCode() { return code; }
    }
}
