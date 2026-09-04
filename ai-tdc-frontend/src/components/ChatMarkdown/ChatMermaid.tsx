import { useEffect, useRef, useState } from 'react'
import { Drawer, Empty, Spin } from 'antd'
import {
  ApartmentOutlined,
  ExpandOutlined,
  ReloadOutlined,
  ShrinkOutlined,
  WarningOutlined,
  ZoomInOutlined,
  ZoomOutOutlined,
} from '@ant-design/icons'

interface ChatMermaidProps {
  /** Mermaid 图源码（不含围栏标记） */
  code: string
}

/**
 * 聊天消息内的 Mermaid 结构图组件（flowchart / sequenceDiagram / stateDiagram 等）。
 *
 * 交互与 HTML 预览保持一致：
 *  - 正文只展示一张轻量 card（不加载 mermaid，避免一屏多图占用空间与资源）；
 *  - 点击卡片弹出 Drawer，在 Drawer 内按需动态加载 mermaid 并渲染大图，长图可横向拖动；
 *  - 渲染失败时回退展示源码 + 重试按钮，内容不丢失。
 */
export function ChatMermaid({ code }: ChatMermaidProps) {
  const [open, setOpen] = useState(false)
  const [tick, setTick] = useState(0) // 重试 / 重新打开时的自增触发渲染
  const [status, setStatus] = useState<'idle' | 'loading' | 'done' | 'error'>('idle')
  const [scale, setScale] = useState(1) // 当前缩放比例
  const [fullscreen, setFullscreen] = useState(false) // 是否放大到整个浏览器窗口
  const containerRef = useRef<HTMLDivElement>(null)
  const stageRef = useRef<HTMLDivElement>(null)
  const fitScaleRef = useRef(1) // 打开时按容器宽度算出的默认比例（还原按钮回退到此值）
  // viewBox 基准尺寸 ref：渲染完成后归一化 SVG 并存下，供多个 effect 复用，避免重复解析
  const baseRef = useRef({ x: 0, y: 0, w: 1000, h: 600 })

  // 打开 Drawer 时按需渲染；关闭时清空容器，避免残留
  useEffect(() => {
    const el = containerRef.current
    if (!open) {
      if (el) el.innerHTML = ''
      setStatus('idle')
      setScale(1)
      setFullscreen(false)
      return
    }
    if (!el) return

    let cancelled = false
    setStatus('loading')

    renderDiagram(code)
      .then((svg) => {
        if (cancelled) return
        el.innerHTML = svg
        setStatus('done')
      })
      .catch(() => {
        if (!cancelled) setStatus('error')
      })

    return () => {
      cancelled = true
    }
  }, [open, code, tick])

  // 渲染完成：把 SVG 归一化出一个确定可用的 viewBox，再按容器宽度算出默认适配比例。
  // 关键点：
  //  - 不写 Math.min(1, ...)：小尺寸图允许放大，避免"本来就小还压成一团"；
  //  - 默认比例限制在 [0.4, 2]，既不缩小到看不清，也不放得溢出失去整体感；
  //  - 超长/超宽图保持节点像素清晰，随时可在 stage 内滚动并按需放大到全屏。
  useEffect(() => {
    if (!open || status !== 'done') return
    const stage = stageRef.current
    const svg = containerRef.current?.querySelector('svg')
    if (!stage || !svg) return

    let base = readViewBox(svg)
    if (!base) {
      // mermaid 个别版本可能不带 viewBox：用内容包围盒兜底，兜底失败则不缩放，交由 CSS 自适应
      const bb = svg.getBBox?.()
      base = bb && bb.width > 0 ? { x: bb.x, y: bb.y, w: bb.width, h: bb.height } : { x: 0, y: 0, w: svg.clientWidth || 1000, h: svg.clientHeight || 600 }
      if (bb && bb.width > 0) svg.setAttribute('viewBox', `${bb.x} ${bb.y} ${bb.width} ${bb.height}`)
    }
    baseRef.current = base

    // Drawer 宽度有 CSS 过渡，切全屏时双帧后再量宽，拿到稳定的最终宽度再适配
    const applyFit = () => {
      if (!baseRef.current.w) return
      const availW = Math.max(1, stage.clientWidth)
      const fit = Math.min(2, Math.max(0.4, availW / baseRef.current.w))
      fitScaleRef.current = fit
      setScale(fit)
    }
    requestAnimationFrame(() => requestAnimationFrame(applyFit))
  }, [open, status, fullscreen])

  // scale 变化：以 viewBox 宽为基数显式指定 SVG 渲染尺寸（不再交给 CSS 盲目压缩）
  useEffect(() => {
    if (!open || status !== 'done') return
    const svg = containerRef.current?.querySelector('svg')
    if (!svg) return
    const { x, y, w, h } = baseRef.current
    svg.style.width = Math.max(1, Math.round(w * scale)) + 'px'
    svg.style.height = Math.max(1, Math.round(h * scale)) + 'px'
    svg.style.maxWidth = 'none'
    // 保证 viewBox 与基准一致，浏览器按 width/height 等比缩放，避免畸形或空白
    svg.setAttribute('viewBox', `${x} ${y} ${w} ${h}`)
  }, [scale, open, status])

  const title = mermaidTypeLabel(code)
  const zoomStep = 0.25
  const zoomMin = 0.3
  const zoomMax = 8

  return (
    <>
      <button type="button" className="chat-md-html-card" onClick={() => setOpen(true)}>
        <span className="chat-md-html-card-icon">
          <ApartmentOutlined />
        </span>
        <span className="chat-md-html-card-main">
          <span className="chat-md-html-card-title">Mermaid {title}</span>
          <span className="chat-md-html-card-desc">一张流程 / 关系示意图，点击查看完整大图</span>
        </span>
        <span className="chat-md-html-card-action">
          <ExpandOutlined />
          <span>点击查看</span>
        </span>
      </button>

      <Drawer
        title={'Mermaid ' + title + (fullscreen ? '（全屏）' : '')}
        placement="right"
        width={fullscreen ? '100%' : 720}
        open={open}
        onClose={() => setOpen(false)}
        className="chat-md-mermaid-drawer"
        destroyOnClose={false}
      >
        <div className="chat-md-html-guard">
          <WarningOutlined />
          <span>图为 AI 生成的逻辑说明，超长图可滚动或放大查看。</span>
        </div>

        {code.trim() && status !== 'error' ? (
          <>
            {/* 工具条：缩放 + 全屏放大（放大到整个浏览器）+ 关闭 */}
            <div className="chat-md-mermaid-toolbar">
              <div className="chat-md-mermaid-zoom">
                <button
                  type="button"
                  className="chat-md-mermaid-zoom-btn"
                  title="缩小"
                  onClick={() => setScale((s) => Math.max(zoomMin, Math.round((s - zoomStep) * 100) / 100))}
                >
                  <ZoomOutOutlined />
                </button>
                <span className="chat-md-mermaid-zoom-value" title="当前缩放比例">
                  {Math.round(scale * 100)}%
                </span>
                <button
                  type="button"
                  className="chat-md-mermaid-zoom-btn"
                  title="放大"
                  onClick={() => setScale((s) => Math.min(zoomMax, Math.round((s + zoomStep) * 100) / 100))}
                >
                  <ZoomInOutlined />
                </button>
                <button
                  type="button"
                  className="chat-md-mermaid-zoom-btn chat-md-mermaid-zoom-reset"
                  title="还原到适配宽度"
                  onClick={() => setScale(fitScaleRef.current)}
                >
                  还原
                </button>
              </div>
              <div className="chat-md-mermaid-ops">
                <button
                  type="button"
                  className="chat-md-mermaid-op-btn"
                  title={fullscreen ? '退出全屏' : '放大到整个浏览器'}
                  onClick={() => setFullscreen((v) => !v)}
                >
                  {fullscreen ? <ShrinkOutlined /> : <ExpandOutlined />}
                  <span>{fullscreen ? '退出全屏' : '全屏'}</span>
                </button>
                <button
                  type="button"
                  className="chat-md-mermaid-op-btn chat-md-mermaid-op-close"
                  title="关闭"
                  onClick={() => setOpen(false)}
                >
                  ✕ 关闭
                </button>
              </div>
            </div>

            <div ref={stageRef} className="chat-md-mermaid-stage">
              {status === 'loading' && (
                <div className="chat-md-mermaid-loading">
                  <Spin size="small" /> Mermaid 图渲染中…
                </div>
              )}
              <div ref={containerRef} className="chat-md-mermaid-body" />
            </div>
          </>
        ) : status === 'error' ? (
          <div className="chat-md-mermaid-error">
            <div className="chat-md-mermaid-error-bar">
              <span className="chat-md-mermaid-error-text">渲染失败，可能是图表语法有误：</span>
              <button type="button" className="chat-md-mermaid-retry" onClick={() => setTick((n) => n + 1)}>
                <ReloadOutlined /> 重试
              </button>
            </div>
            <pre className="chat-md-mermaid-fallback">{code}</pre>
          </div>
        ) : (
          <Empty description="没有可预览的流程图内容" />
        )}
      </Drawer>
    </>
  )
}

/**
 * 异步解析 Mermaid 源码并返回可注入的完整 SVG。
 * @throws 解析失败时向上抛出，交由调用方回退
 */
async function renderDiagram(src: string): Promise<string> {
  // mermaid 体积较大，仅在真正打开 Drawer 时才动态加载，避免拖慢首屏
  const diagram = sanitizeMermaid(src)
  const mermaid = (await import('mermaid')).default
  // 每次渲染前重置，避免复用上一次的临时渲染状态。
  // 关键：flowchart 收紧密布（缩小节点/层级间距与画布留白），
  // 避免 LLM 生成的图节点间距过大、看起来"不关联、空隙大"。
  // useMaxWidth:false —— 让 SVG 紧贴内容真实尺寸，而不是嵌进一个巨大稀疏的画布，
  // 这是"整图被放大成一个个孤点、空隙特别大"的直接根源。
  mermaid.initialize({
    startOnLoad: false,
    securityLevel: 'strict',
    fontFamily: 'inherit',
    flowchart: {
      htmlLabels: true,
      useMaxWidth: false,
      curve: 'basis',
      padding: 8,
      nodeSpacing: 30,
      rankSpacing: 34,
      diagramPadding: 8,
      subGraphTitleMargin: { top: 6, bottom: 6 },
    },
    sequence: { mirrorActors: false },
  })
  // 每次用唯一 id，规避 React StrictMode 二次挂载时 mermaid 临时节点 id 冲突
  const { svg } = await mermaid.render('chat-mermaid-svg-' + idSeed++, diagram)
  return svg
}

/**
 * 对 LLM 生成的 mermaid 源码做轻量容错，兼容常见的不规范写法：
 *  - participant/actor 等关键词后紧贴别名、缺空格（如 `participantU用户` → `participant U 用户`）
 *  - 首行 `flowchartTD` 写成无空格或丢失空格
 * 不做语法重写，仅做空格修复；仍解析失败时由调用方回退到源码展示。
 */
function sanitizeMermaid(src: string): string {
  let lines = src.replace(/^\n+|\n+$/g, '').split('\n')

  // 时序图中，形如 `participantAlice as 用户` 的缩写粘连，拆分为 `participant Alice as 用户`
  const splitKeyword = (kw: string) => (line: string) => {
    if (line.startsWith(kw) && line.length > kw.length && /\s/.test(line.slice(kw.length)) === false) {
      let rest = line.slice(kw.length).trimStart()
      // 分隔 `别名 as 显示名`：在第一个 as 前补一个空格
      rest = rest.replace(/^(\S+)(\sas\s)/, '$1 $2')
      return kw + ' ' + rest
    }
    return line
  }

  lines = lines.map(splitKeyword('participant'))
  lines = lines.map(splitKeyword('actor'))

  // 首行类名粘连：flowchartTD → flowchart TD
  if (lines[0] && /^flowchart[A-Z]/i.test(lines[0])) {
    lines[0] = lines[0].replace(/^(flowchart)(TD|LR|RL|BT)/i, '$1 $2')
  }
  // sequenceDiagram 后紧跟中文/字母等其它字符的粘连
  if (lines[0] && /^sequenceDiagram\S/.test(lines[0])) {
    lines[0] = lines[0].replace(/^sequenceDiagram/i, 'sequenceDiagram ')
  }

  return lines.join('\n')
}

/** 从源码首行识别 Mermaid 图类型，用于卡片/抽屉标题 */
function mermaidTypeLabel(code: string): string {
  const head = code.trim().split(/\s+/)[0] || ''
  const map: Record<string, string> = {
    flowchart: '流程图',
    sequenceDiagram: '时序图',
    stateDiagram: '状态图',
    'stateDiagram-v2': '状态图',
    classDiagram: '类图',
    erDiagram: '关系图',
    gantt: '甘特图',
    pie: '饼图',
    journey: '旅程图',
  }
  return map[head] || '结构图'
}

// 自增 id 计数器：保证每次静态/动态渲染使用不同的节点 id
let idSeed = 0

/**
 * 读取 SVG 的 viewBox，返回归一化的 {x,y,w,h}。
 * 若 SVG 无有效 viewBox 返回 null，由调用方决定兜底策略（getBBox 或保持原样）。
 */
function readViewBox(svg: SVGSVGElement): { x: number; y: number; w: number; h: number } | null {
  const vb = svg.viewBox && svg.viewBox.baseVal
  if (vb && vb.width > 0 && vb.height > 0) {
    return { x: vb.x, y: vb.y, w: vb.width, h: vb.height }
  }
  return null
}

export default ChatMermaid