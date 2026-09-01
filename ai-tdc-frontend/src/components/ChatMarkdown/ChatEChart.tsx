import { useEffect, useRef } from 'react'
import * as echarts from 'echarts'
import type { EChartsOption } from 'echarts'

interface ChatEChartProps {
  /** 已解析的 ECharts option（纯数据结构，不含 JS 函数） */
  option: EChartsOption
}

/**
 * 聊天消息内的数据图表组件。
 * 支持 AI 输出的 ```echarts 代码块，内部为 ECharts option 的 JSON。
 * 渲染柱状图 / 折线图 / 饼图 / 面积图等数据趋势图。
 *
 * 安全说明：只解析纯数据结构（option），不执行任意 JS，无 XSS 风险。
 */
export function ChatEChart({ option }: ChatEChartProps) {
  const domRef = useRef<HTMLDivElement>(null)
  const chartRef = useRef<echarts.ECharts | null>(null)

  useEffect(() => {
    const el = domRef.current
    if (!el) return

    const chart = echarts.init(el)
    chartRef.current = chart

    // 渲染图表：merge 默认底座 + 传入 option，避免 AI 输出缺失字段直接白屏
    chart.setOption(baseOption(option) as EChartsOption)

    // 跟随容器尺寸变化自适应（气泡宽度改变、窗口缩放）
    const observer = new ResizeObserver(() => chart.resize())
    observer.observe(el)

    return () => {
      observer.disconnect()
      chart.dispose()
      chartRef.current = null
    }
  }, [option])

  return <div ref={domRef} className="chat-md-echart" />
}

/** 补齐基础视觉底座：透明底色、自适应宽高、数值提示框默认开启 */
function baseOption(option: EChartsOption): Record<string, unknown> {
  return {
    backgroundColor: 'transparent',
    grid: {
      left: 8,
      right: 24,
      bottom: 8,
      top: 40,
      containLabel: true,
    },
    tooltip: { trigger: 'axis' },
    // 默认轴样式贴近气泡浅色主题；series 类型/数据完全由 model 给出
    xAxis: { axisLine: { lineStyle: { color: '#c0c4cc' } }, axisLabel: { color: '#4e5969' } },
    yAxis: { axisLabel: { color: '#4e5969' }, splitLine: { lineStyle: { color: '#eef0f4' } } },
    ...(option as Record<string, unknown>),
  }
}

export default ChatEChart