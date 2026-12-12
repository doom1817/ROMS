package com.reservoir.domain.inspection.model.valobj;

import com.reservoir.domain.inspection.model.entity.HazardEntity;

/**
 * 隐患四态状态机（docs/design/改进方案.md 表 4-1）。
 * 本类只回答"当前状态能否流转到目标状态"，字段写入由 HazardEntity 的动作方法负责，
 * 避免分派、提交、复核三种语义混在同一个 onEnter 里。
 */
public final class HazardStates {

    public static final HazardState PENDING = new PendingState();
    public static final HazardState PROCESSING = new ProcessingState();
    public static final HazardState PENDING_REVIEW = new PendingReviewState();
    public static final HazardState PROCESSED = new ProcessedState();

    private static final java.util.Map<String, HazardState> ALL = java.util.Map.of(
            "待处理", PENDING,
            "处理中", PROCESSING,
            "待复核", PENDING_REVIEW,
            "已处理", PROCESSED);

    private HazardStates() {
    }

    public static HazardState of(String code) {
        HazardState state = ALL.get(code);
        if (state == null) {
            throw new com.reservoir.types.exception.BusinessException(400, "未知隐患状态：" + code);
        }
        return state;
    }

    static final class PendingState implements HazardState {
        public String code() { return "待处理"; }
        public boolean canTransitTo(String target) {
            return "处理中".equals(target) || "已处理".equals(target);
        }
        public void onEnter(HazardEntity h, Long op, String result) { h.setProcessStatus("待处理"); }
    }

    static final class ProcessingState implements HazardState {
        public String code() { return "处理中"; }
        public boolean canTransitTo(String target) {
            // 处理中→处理中 表示重新分派（换责任人/改期限），状态不变
            return "待复核".equals(target) || "处理中".equals(target);
        }
        public void onEnter(HazardEntity h, Long op, String result) { h.setProcessStatus("处理中"); }
    }

    static final class PendingReviewState implements HazardState {
        public String code() { return "待复核"; }
        public boolean canTransitTo(String target) {
            return "已处理".equals(target) || "处理中".equals(target);
        }
        public void onEnter(HazardEntity h, Long op, String result) { h.setProcessStatus("待复核"); }
    }

    /** 终态：任何动作都不允许 */
    static final class ProcessedState implements HazardState {
        public String code() { return "已处理"; }
        public boolean canTransitTo(String target) { return false; }
        public void onEnter(HazardEntity h, Long op, String result) { h.setProcessStatus("已处理"); }
    }
}
