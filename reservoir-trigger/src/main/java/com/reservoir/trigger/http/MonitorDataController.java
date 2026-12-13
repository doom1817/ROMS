package com.reservoir.trigger.http;

import com.reservoir.api.dto.MonitorDataCreateRequest;
import com.reservoir.api.dto.MonitorDataResponse;
import com.reservoir.api.dto.MonitorDataUpdateRequest;
import com.reservoir.api.dto.MonitorImportResponse;
import com.reservoir.api.dto.MonitorStatisticsResponse;
import com.reservoir.api.dto.TrendHintResponse;
import com.reservoir.api.dto.VoidRequest;
import com.reservoir.application.service.MonitorCsvAppService;
import com.reservoir.application.service.MonitorDataAppService;
import com.reservoir.application.service.TrendAppService;
import com.reservoir.domain.monitor.model.entity.MonitorDataEntity;
import com.reservoir.trigger.assembler.ApiAssemblers;
import com.reservoir.trigger.interceptor.AuthInterceptor;
import com.reservoir.types.annotations.RequireRoles;
import com.reservoir.types.common.ApiResponse;
import com.reservoir.types.common.PageResult;
import com.reservoir.types.common.RoleCodes;
import com.reservoir.types.context.LoginUser;
import com.reservoir.types.exception.BusinessException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

/**
 * 监测数据接口：分页查询、统计、录入、修改与删除，以及 CSV 模板导入与当前筛选结果导出；
 * 录入/修改在同一事务内按水库阈值重算预警，导入则不自动生成预警。
 */
@Tag(name = "监测数据")
@RestController
@RequestMapping("/monitor-data")
public class MonitorDataController {

    private final MonitorDataAppService service;
    private final TrendAppService trendAppService;
    private final MonitorCsvAppService csvAppService;

    public MonitorDataController(MonitorDataAppService service, TrendAppService trendAppService,
                                 MonitorCsvAppService csvAppService) {
        this.service = service;
        this.trendAppService = trendAppService;
        this.csvAppService = csvAppService;
    }

    @Operation(summary = "监测数据分页查询", description = "按监测时间倒序；时间格式 yyyy-MM-dd HH:mm:ss，开始时间不能晚于结束时间")
    @GetMapping
    public ApiResponse<PageResult<MonitorDataResponse>> list(
            @RequestParam(required = false) Long reservoirId,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime startTime,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime endTime,
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long size) {
        PageResult<MonitorDataEntity> page = service.page(reservoirId, startTime, endTime,
                Math.max(1, current), Math.min(Math.max(1, size), 100));
        return ApiResponse.success(ApiAssemblers.toPage(page, ApiAssemblers::toMonitorDataResponse));
    }

    @Operation(summary = "监测数据统计", description = "返回数据条数、最高水位、平均雨量；水库不存在返回 404")
    @GetMapping("/statistics")
    public ApiResponse<MonitorStatisticsResponse> statistics(@RequestParam Long reservoirId) {
        return ApiResponse.success(
                ApiAssemblers.toStatisticsResponse(service.statistics(reservoirId)));
    }

    @Operation(summary = "水位趋势提示", description = "按该水库最近观测时刻向前取分析窗口（默认 24h），做时间衰减加权二次拟合，外推 6h 并与警戒水位比对。只计算不落库；estimable=false 时返回原因码与中文说明")
    @GetMapping("/trend-hint")
    public ApiResponse<TrendHintResponse> trendHint(
            @RequestParam Long reservoirId,
            @RequestParam(required = false) Integer analysisHours,
            @RequestParam(required = false) Integer forecastHours) {
        return ApiResponse.success(ApiAssemblers.toTrendHintResponse(
                trendAppService.estimate(reservoirId, analysisHours, forecastHours)));
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "录入监测数据", description = "需要 ADMIN 或 MANAGER 角色；水位/雨量/库容至少填一项，保存后自动按阈值生成预警")
    @PostMapping
    public ApiResponse<MonitorDataResponse> create(
            @Valid @RequestBody MonitorDataCreateRequest request) {
        return ApiResponse.success(
                ApiAssemblers.toMonitorDataResponse(service.create(request)));
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "修改监测数据", description = "需要 ADMIN 或 MANAGER 角色；修改后按最新值重算预警（未处理预警重建，已处理保留）")
    @PutMapping("/{id}")
    public ApiResponse<MonitorDataResponse> update(
            @PathVariable Long id,
            @Valid @RequestBody MonitorDataUpdateRequest request) {
        return ApiResponse.success(
                ApiAssemblers.toMonitorDataResponse(service.update(id, request)));
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "删除监测数据", description = "需要 ADMIN 或 MANAGER 角色；同时删除其未处理预警")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.success(null);
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "作废监测数据", description = "需要 ADMIN 或 MANAGER 角色；误录数据逻辑作废（必须填原因），同事务删除其未处理预警，列表/统计/趋势不再计入；二次作废返回 409")
    @PostMapping("/{id}/void")
    public ApiResponse<Void> voidData(
            @PathVariable Long id,
            @Valid @RequestBody VoidRequest request,
            @RequestAttribute(AuthInterceptor.ATTR_LOGIN_USER) LoginUser user) {
        service.voidData(id, request, user);
        return ApiResponse.success(null);
    }

    @RequireRoles({RoleCodes.ADMIN, RoleCodes.MANAGER})
    @Operation(summary = "CSV 模板导入", description = "需要 ADMIN 或 MANAGER 角色；UTF-8 编码，单文件≤5MB、单次≤2000 行；"
            + "逐行校验，失败行不落库并返回文件实际行号与原因；导入不自动生成预警，仅返回超阈值条数供二次确认")
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<MonitorImportResponse> importCsv(
            @RequestPart("file") MultipartFile file) throws IOException {
        return ApiResponse.success(
                csvAppService.importCsv(file.getBytes(), file.getSize(), file.getOriginalFilename()));
    }

    @Operation(summary = "下载导入模板", description = "CSV UTF-8（含 BOM），7 列中文表头（含单位）；仅表头无示例数据，填写后可直接导入")
    @GetMapping("/import-template")
    public ResponseEntity<byte[]> importTemplate() {
        return csvResponse(csvAppService.buildTemplate(), "monitor-data-template.csv", "水情监测数据导入模板.csv");
    }

    @Operation(summary = "导出监测数据 CSV", description = "导出当前筛选结果，单次上限 1000 行，超出返回 400 并提示缩小范围；"
            + "响应带 UTF-8 BOM、8 列中文表头（含单位与只读监测状态）并按水库归类排序，字段走白名单")
    @GetMapping("/export")
    public ResponseEntity<byte[]> export(
            @RequestParam(required = false) Long reservoirId,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime startTime,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime endTime) {
        String csv = csvAppService.exportCsv(reservoirId, startTime, endTime);
        String stamp = LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        return csvResponse(csv, "monitor-data-" + stamp + ".csv", "水情监测数据-" + stamp + ".csv");
    }

    /**
     * CSV 下载响应。{@code filename} 保持纯 ASCII 避免容器校验失败，{@code filename*=UTF-8''<encoded>} 提供中文文件名。
     */
    private ResponseEntity<byte[]> csvResponse(String csv, String asciiName, String utf8Name) {
        String encoded = java.net.URLEncoder.encode(utf8Name, StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + asciiName + "\"; filename*=UTF-8''" + encoded)
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }
}
