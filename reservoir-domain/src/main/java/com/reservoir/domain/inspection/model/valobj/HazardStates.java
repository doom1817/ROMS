package com.reservoir.domain.inspection.model.valobj;

import com.reservoir.domain.inspection.model.entity.HazardEntity;
import com.reservoir.types.exception.BusinessException;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 四态实现。用静态Map统一查表，避免调用方 if-else。
 */
public final class HazardStates {

    public static final HazardState PENDING = new PendingState();
    public static final HazardState PROCESSING = new ProcessingState();
    public static final HazardState PENDING_REVIEW = new PendingReviewState();
    public static final HazardState PROCESSED = new ProcessedState();

    private static final Map<String, HazardState> ALL = Map.of(
            "待处理", PENDING,
            "处理中", PROCESSING,
            "待复核", PENDING_REVIEW,
            "已处理", PROCESSED);

    private HazardStates() {
    }

    public static HazardState of(String code) {
        HazardState s = ALL.get(code);
        if (s == null) {
            throw new BusinessException(400, "未知隐患状态：" + code);
        }
        return s;
    }

    static final class PendingState implements HazardState {
        public String code() { return "待处理"; }
        public boolean canTransitTo(String target) {
            return "处理中".equals(target) || "已处理".equals(target);
        }
        public void onEnter(HazardEntity h, Long op, String result) {
            throw new BusinessException(400, "待处理状态不能直接进入");
        }
    }

    static final class ProcessingState implements HazardState {
        public String code() { return "处理中"; }
        public boolean canTransitTo(String target) {
            // 四态正常路径为 处理中→待复核；为兼容任务书三态流程与既有用例，保留 处理中→已处理 直通
            return "待复核".equals(target) || "已处理".equals(target);
        }
        public void onEnter(HazardEntity h, Long op, String result) {
            h.setAssigneeId(op);
            h.setHandlerId(op);
            h.setAssignTime(LocalDateTime.now());
            h.setProcessStatus("处理中");
        }
    }

    static final class PendingReviewState implements HazardState {
        public String code() { return "待复核"; }
        public boolean canTransitTo(String target) {
            return "已处理".equals(target) || "处理中".equals(target);
        }
        public void onEnter(HazardEntity h, Long op, String result) {
            validateResult(result);
            h.setHandlerId(op);
            h.setHandleResult(result);
            h.setSubmitTime(LocalDateTime.now());
            h.setProcessStatus("待复核");
        }
    }

    static final class ProcessedState implements HazardState {
        public String code() { return "已处理"; }
        public void onEnter(HazardEntity h, Long op, String result) {
            validateResult(result);
            h.setHandlerId(op);
            h.setRecheckId(op);
            h.setRecheckTime(LocalDateTime.now());
            h.setHandleTime(LocalDateTime.now());
            h.setHandleResult(result);
            h.setProcessStatus("已处理");
        }
    }

    private static void validateResult(String result) {
        if (result == null || result.isBlank()) {
            throw new BusinessException(400, "处理结果不能为空");
        }
    }
}
