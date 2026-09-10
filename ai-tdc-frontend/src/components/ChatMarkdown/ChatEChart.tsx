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
  // 缓存上一次渲染的 option 序列化结果，用于判断内容是否真正变化
  const optionJsonRef = useRef<string>('')

  // 挂载阶段：实例只初始化一次并跟随容器尺寸自适应，仅在卸载时销毁。
  // 不能依赖 [option]：流式渲染中父组件每拍都产出新 option 引用，
  // 若在此销毁重建实例，图表会每秒闪动约 40 次
  useEffect(() => {
    const el = domRef.current
    if (!el) return

    const chart = echarts.init(el)
    chartRef.current = chart

    // 跟随容器尺寸变化自适应（气泡宽度改变、窗口缩放）
    const observer = new ResizeObserver(() => chart.resize())
    observer.observe(el)

    return () => {
      observer.disconnect()
      chart.dispose()
      chartRef.current = null
    }
  }, [])

  // 更新阶段：option 内容真正变化时才重绘（notMerge 保证与全新 init 语义一致），
  // 内容没变则跳过，消除流式期间的销毁重建闪烁
  useEffect(() => {
    const json = JSON.stringify(option)
    if (json === optionJsonRef.current) return
    optionJsonRef.current = json
    chartRef.current?.setOption(baseOption(option) as EChartsOption, { notMerge: true })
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