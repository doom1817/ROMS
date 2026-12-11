package com.reservoir.types.common;

import java.util.List;

/**
 * 通用分页查询结果包装结构。
 */
public record PageResult<T>(List<T> records, long total, long current, long size) {
}
