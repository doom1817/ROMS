package com.reservoir.domain.reservoir.adapter.repository;

import com.reservoir.domain.reservoir.model.entity.ReservoirEntity;
import java.util.Optional;
import java.util.List;

/** ReservoirEntity 仓储端口，实现由 infrastructure 提供，查询默认排除作废数据。 */
public interface IReservoirRepository {
        Optional<ReservoirEntity> findById(Long id);
    List<ReservoirEntity> findAll();
    List<ReservoirEntity> findPage(String keyword, int offset, int size);
    long countPage(String keyword);
    ReservoirEntity save(ReservoirEntity entity);
    void deleteById(Long id);
    boolean hasAnyReference(Long reservoirId);
}
