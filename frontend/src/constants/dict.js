// 业务字典：取值必须与后端枚举逐字一致，本文件只是把它们收成单一事实源。
// 原先这些数组与 tag 映射散落在多个页面，改动容易漏改一处。

// ---- 设备运行状态 ----
export const EQUIPMENT_STATUS_OPTIONS = ['正常', '故障', '维修中', '停用']

export const EQUIPMENT_STATUS_TAG = {
  正常: 'success',
  故障: 'danger',
  维修中: 'warning',
  停用: 'info',
}

// ---- 巡检状态 ----
// 巡检状态：无法检查用于"到了但没看清"，既不报异常也不能算正常
export const INSPECTION_STATUS_OPTIONS = ['正常', '异常', '无法检查']

export const INSPECTION_STATUS_TAG = {
  正常: 'success',
  异常: 'danger',
  无法检查: 'warning',
}

// 巡检检查对象，顺序与后端 InspectionItems.ITEM_TYPES 保持一致
export const INSPECTION_ITEM_TYPES = ['坝体坝坡', '泄水建筑物', '库岸边坡', '周边排水通道']

// ---- 隐患等级 ----
export const HAZARD_LEVEL_OPTIONS = ['一般', '较大', '重大']

export const HAZARD_LEVEL_TAG = {
  一般: 'info',
  较大: 'warning',
  重大: 'danger',
}

// ---- 隐患处理状态（流转：待处理 → 处理中 → 已处理，允许待处理直通已处理）----
export const HAZARD_PROCESS_STATUS_OPTIONS = ['待处理', '处理中', '待复核', '已处理']

export const HAZARD_PROCESS_STATUS_TAG = {
  待处理: 'danger',
  处理中: 'warning',
  待复核: 'primary',
  已处理: 'success',
}

// ---- 预警类型（水位趋势提示为通道二：尚未越限但按趋势可能临近）----
export const WARNING_TYPE_OPTIONS = ['水位预警', '雨量预警', '水位趋势提示']

export const WARNING_TYPE_TAG = {
  水位预警: 'danger',
  雨量预警: 'warning',
  水位趋势提示: 'info',
}

// ---- 预警等级（水位超警戒为严重，雨量超预警值为一般，趋势提示为提示）----
export const WARNING_LEVEL_TAG = {
  严重: 'danger',
  一般: 'warning',
  提示: 'info',
}

// ---- 预警处理状态 ----
export const WARNING_PROCESS_STATUS_OPTIONS = ['未处理', '已处理']

export const WARNING_PROCESS_STATUS_TAG = {
  未处理: 'danger',
  已处理: 'success',
}

// ---- 用户启用状态（后端以 1/0 表示）----
export const USER_STATUS_TAG = {
  1: 'success',
  0: 'info',
}

export const USER_STATUS_TEXT = {
  1: '正常',
  0: '禁用',
}

// ---- 角色 ----
export const ROLE_NAMES = {
  ADMIN: '系统管理员',
  MANAGER: '水库管理员',
  INSPECTOR: '巡检人员',
}

// ---- 水位趋势风险分级（D-1，与 TrendHintVO.riskLevel 逐字一致） ----
export const TREND_RISK_LEVEL_TEXT = {
  HIGH_CONFIDENCE: '高置信度趋势提示',
  GENERAL: '一般趋势提示',
  WATCH: '观察提示（未落库）',
  NONE: '无越限风险',
}

export const TREND_RISK_LEVEL_TAG = {
  HIGH_CONFIDENCE: 'danger',
  GENERAL: 'warning',
  WATCH: 'warning',
  NONE: 'info',
}

// ---- 隐患来源（P2-1，与 hazard_record.source_type 逐字一致） ----
export const HAZARD_SOURCE_TEXT = {
  MANUAL: '人工上报',
  WARNING: '预警转入',
  INSPECTION: '巡检转入',
}

export const HAZARD_SOURCE_TAG = {
  MANUAL: 'info',
  WARNING: 'warning',
  INSPECTION: 'primary',
}

// ---- 操作日志目标类型 ----
export const LOG_TARGET_TYPE_OPTIONS = [
  { value: 'HAZARD', label: '隐患' },
  { value: 'WARNING', label: '预警' },
  { value: 'INSPECTION', label: '巡检' },
  { value: 'MONITOR_DATA', label: '监测数据' },
  { value: 'EQUIPMENT', label: '设备' },
  { value: 'MAINTENANCE', label: '设备维修' },
  { value: 'RESERVOIR', label: '水库档案' },
  { value: 'SYS_USER', label: '系统用户' },
  { value: 'AI_QUERY', label: 'AI 问答' },
]

// ---- AI 问答 7 个只读函数中文名映射 ----
export const AI_FUNCTION_LABELS = {
  get_reservoir_overview: '水库运行概况',
  get_recent_monitor_data: '近期监测明细',
  get_trend_hint: '水位趋势外推',
  get_active_warnings: '未处理预警',
  get_open_hazards: '未闭环隐患',
  get_recent_inspections: '近期巡检记录',
  get_equipment_status: '设备健康状态',
}
