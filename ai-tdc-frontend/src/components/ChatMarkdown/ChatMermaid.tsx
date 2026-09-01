import { useEffect, useRef, useState } from 'react'
import { Drawer, Empty, Spin } from 'antd'
import { ApartmentOutlined, ExpandOutlined, ReloadOutlined, WarningOutlined } from '@ant-design/icons'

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
  const containerRef = useRef<HTMLDivElement>(null)

  // 打开 Drawer 时按需渲染；关闭时清空容器，避免残留
  useEffect(() => {
    const el = containerRef.current
    if (!open) {
      if (el) el.innerHTML = ''
      setStatus('idle')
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

  const title = mermaidTypeLabel(code)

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
        title={'Mermaid ' + title}
        placement="right"
        width={720}
        open={open}
        onClose={() => setOpen(false)}
        className="chat-md-mermaid-drawer"
      >
        <div className="chat-md-html-guard">
          <WarningOutlined />
          <span>图为 AI 生成的逻辑说明，长图可横向拖动查看。</span>
        </div>

        {code.trim() && status !== 'error' ? (
          <div className="chat-md-mermaid-stage">
            {status === 'loading' && (
              <div className="chat-md-mermaid-loading">
                <Spin size="small" /> Mermaid 图渲染中…
              </div>
            )}
            <div ref={containerRef} className="chat-md-mermaid-body" />
          </div>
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
  // 每次渲染前重置，避免复用上一次的临时渲染状态
  mermaid.initialize({ startOnLoad: false, securityLevel: 'strict', fontFamily: 'inherit' })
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

export default ChatMermaid