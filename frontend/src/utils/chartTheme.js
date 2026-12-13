// Cold Stone Engineering Console — 集中 ECharts 主题与工具
// 任何页面不得各自硬编码图表系列颜色或忽略容器 ResizeObserver。

export const CHART_COLORS = {
  water: '#2E746B',            // 实测水位
  forecast: '#AD6D2B',         // 6h 外推水位
  forecastBand: 'rgba(173, 109, 43, 0.14)',
  rainfall: '#436275',         // 雨量柱状
  storage: '#1F3D34',          // 库容曲线
  storageArea: 'rgba(31, 61, 52, 0.07)',
  normalLevel: '#2F6A4E',      // 正常蓄水位
  warningLevel: '#AD6D2B',     // 警戒水位
  guaranteeLevel: '#B3433D',   // 保证水位
  ink: '#13201C',
  axis: '#56645E',
  axisLine: '#CBD3CF',
  grid: 'rgba(19, 32, 28, 0.08)',
  tooltipBg: '#FFFFFF',
  tooltipBorder: '#DCE2DF',
}

export function baseAxisStyle() {
  return {
    axisLine: { lineStyle: { color: CHART_COLORS.axisLine } },
    axisTick: { lineStyle: { color: CHART_COLORS.axisLine } },
    axisLabel: { color: CHART_COLORS.axis, fontSize: 11 },
    splitLine: { lineStyle: { color: CHART_COLORS.grid, type: 'solid' } },
  }
}

export function baseTooltipStyle(formatter) {
  return {
    trigger: 'axis',
    backgroundColor: CHART_COLORS.tooltipBg,
    borderColor: CHART_COLORS.tooltipBorder,
    borderWidth: 1,
    padding: [8, 10],
    extraCssText: 'border-radius: 3px; box-shadow: 0 2px 10px rgba(19,32,28,0.08);',
    textStyle: { color: CHART_COLORS.ink, fontSize: 12 },
    axisPointer: {
      type: 'line',
      lineStyle: { color: CHART_COLORS.water, width: 1, type: 'dashed' },
    },
    ...(formatter ? { formatter } : {}),
  }
}

/** 构造正常蓄水位 / 警戒水位 / 保证水位三条水平参考线（缺省自动跳过） */
export function buildWaterThresholdLines(reservoir) {
  const data = []
  if (!reservoir) return data
  if (reservoir.normalWaterLevel != null) {
    data.push({
      yAxis: Number(reservoir.normalWaterLevel),
      name: '正常蓄水位',
      lineStyle: { color: CHART_COLORS.normalLevel, type: 'dotted', width: 1.4 },
      label: {
        formatter: `正常 ${reservoir.normalWaterLevel} m`,
        color: '#22503B',
        fontSize: 11,
        position: 'insideEndTop',
      },
    })
  }
  if (reservoir.warningWaterLevel != null) {
    data.push({
      yAxis: Number(reservoir.warningWaterLevel),
      name: '警戒水位',
      lineStyle: { color: CHART_COLORS.warningLevel, type: 'dashed', width: 1.4 },
      label: {
        formatter: `警戒 ${reservoir.warningWaterLevel} m`,
        color: '#7D4A14',
        fontSize: 11,
        position: 'insideEndTop',
      },
    })
  }
  if (reservoir.guaranteeWaterLevel != null) {
    data.push({
      yAxis: Number(reservoir.guaranteeWaterLevel),
      name: '保证水位',
      lineStyle: { color: CHART_COLORS.guaranteeLevel, type: 'solid', width: 1.5 },
      label: {
        formatter: `保证 ${reservoir.guaranteeWaterLevel} m`,
        color: '#8F302B',
        fontSize: 11,
        position: 'insideEndTop',
      },
    })
  }
  return data
}

/** 基于容器元素监听尺寸变化，确保分栏拖拽与侧栏切换时图表同步自适应 */
export function bindChartResize(el, chart) {
  if (!el || !chart) return () => {}
  if (typeof ResizeObserver !== 'undefined') {
    const ro = new ResizeObserver(() => {
      if (!chart.isDisposed()) chart.resize()
    })
    ro.observe(el)
    return () => ro.disconnect()
  }
  const onResize = () => {
    if (!chart.isDisposed()) chart.resize()
  }
  window.addEventListener('resize', onResize)
  return () => window.removeEventListener('resize', onResize)
}
