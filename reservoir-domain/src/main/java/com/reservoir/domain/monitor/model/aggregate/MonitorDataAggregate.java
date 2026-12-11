package com.reservoir.domain.monitor.model.aggregate;

import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;

import java.time.LocalDateTime;

/**
 * 监测数据聚合根。目前只含单一实体，未来如需"监测批次"可在此扩展。
 * 注意：本类不依赖 api 层 DTO，转换在 trigger/assembler 完成。
 */
public class MonitorDataAggregate {
    private final MonitorDataEntity monitorData;

    public MonitorDataAggregate(MonitorDataEntity monitorData) {
        this.monitorData = monitorData;
    }

    public MonitorDataEntity getMonitorData() {
        return monitorData;
    }

    public boolean isVoided() {
        return monitorData.isVoided();
    }

    public LocalDateTime getMonitorTime() {
        return monitorData.getMonitorTime();
    }
}
