import { useState } from 'react'
import type { ComponentPropsWithoutRef } from 'react'
import ReactMarkdown from 'react-markdown'
import remarkGfm from 'remark-gfm'
import rehypeHighlight from 'rehype-highlight'
import { CheckOutlined, CopyOutlined } from '@ant-design/icons'
import ChatEChart from './ChatEChart'
import ChatHtmlPreview from './ChatHtmlPreview'
import ChatMermaid from './ChatMermaid'
import ThinkingBlock from './ThinkingBlock'
import type { EChartsOption } from 'echarts'
import './ChatMarkdown.css'

interface ChatMarkdownProps {
  source: string
}

/**
 * 聊天消息 Markdown 渲染组件（对标 DeepSeek 等大模型对话的展示效果）。
 *
 * 支持的语法：
 *  - GFM 表格（含对齐、横向滚动）
 *  - 围栏代码块 + highlight.js 语法高亮 + 语言标签 + 一键复制
 *  - 数据图表：```echarts 代码块（内部为 ECharts option 的 JSON）→ 渲染为图表
 *  - HTML 预览：```html-preview 代码块（内部为 HTML）→ 正文展示 card，点击弹 Drawer 预览
 *  - 结构图：```mermaid 代码块（flowchart / sequenceDiagram / stateDiagram 等）→ 渲染为流程图
 *  - 标题 / 引用 / 有序无序列表 / 任务列表
 *  - 行内代码 / 加粗 / 斜体 / 删除线 / 链接
 */
export function ChatMarkdown({ source }: ChatMarkdownProps) {
  return (
    <div className="chat-md-body">
      {splitThinking(source).map((seg, idx) =>
        seg.type === 'thinking' ? (
          <ThinkingBlock key={idx} content={seg.text} />
        ) : (
          <MarkdownSegment key={idx} source={seg.text} />
        ),
      )}
    </div>
  )
}

/** 单段 markdown 渲染（供 ChatMarkdown 内使用） */
function MarkdownSegment({ source }: { source: string }) {
  return (
    <ReactMarkdown
      remarkPlugins={[remarkGfm]}
      rehypePlugins={[rehypeHighlight]}
      components={{
        // 表格外包一层容器，列多时可横向滚动而不撑破气泡
        table: (props: ComponentPropsWithoutRef<'table'>) => (
          <div className="chat-md-table-wrap">
            <table {...props} />
          </div>
        ),
        // 代码块：按语言分流 —— echarts 渲染数据图表 / html-preview 渲染预览 / 其余走代码块
        pre: (props: ComponentPropsWithoutRef<'pre'>) => (
          <BlockCode {...props} />
        ),
        a: (props: ComponentPropsWithoutRef<'a'>) => (
          <a {...props} target="_blank" rel="noreferrer" />
        ),
      }}
    >
      {source}
    </ReactMarkdown>
  )
}

/**
 * 把 AI 回复按 <thinking>...</thinking> 标记切分为段落序列。
 * - thinking 段：渲染为可折叠的思考过程块；
 * - 其余段：正常 markdown 渲染。
 * 支持标记出现在正文任意位置；无标记时整体视为一个普通段。
 */
function splitThinking(source: string): { type: 'text' | 'thinking'; text: string }[] {
  const segs: { type: 'text' | 'thinking'; text: string }[] = []
  const re = /<thinking>([\s\S]*?)<\/thinking>/g
  let last = 0
  let match: RegExpExecArray | null
  while ((match = re.exec(source)) !== null) {
    if (match.index > last) {
      segs.push({ type: 'text', text: source.slice(last, match.index) })
    }
    const thinkText = match[1].trim()
    if (thinkText) {
      segs.push({ type: 'thinking', text: thinkText })
    }
    last = match.index + match[0].length
  }
  if (last < source.length) {
    segs.push({ type: 'text', text: source.slice(last) })
  }
  if (segs.length === 0 && source) {
    segs.push({ type: 'text', text: source })
  }
  return segs
}

/** 代码块分发：根据围栏语言决定渲染方式，兜底为带复制功能的普通代码块 */
function BlockCode(props: ComponentPropsWithoutRef<'pre'>) {
  const { children, ...rest } = props
  const { language, codeText } = extractCodeMeta(children)

  // 数据图表：`echarts` + 合法 JSON → 渲染真实图表；解析失败则回退代码块，内容不丢失
  if (language === 'echarts') {
    try {
      const parsed = JSON.parse(codeText) as unknown
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
        return <ChatEChart option={parsed as EChartsOption} />
      }
    } catch {
      /* 回退到普通代码块 */
    }
  }

  // HTML 预览：正文展示 card，点击弹出 Drawer 渲染
  if (language === 'html-preview') {
    return <ChatHtmlPreview html={codeText} />
  }

  // Mermaid 结构图：flowchart / sequenceDiagram / stateDiagram 等，渲染失败回退代码块
  if (language === 'mermaid') {
    return <ChatMermaid code={codeText} />
  }

  return (
    <CodeBlock language={language} codeText={codeText} {...rest}>
      {children}
    </CodeBlock>
  )
}

/** 代码块包装：提取语言名展示，并提供复制按钮 */
function CodeBlock({
  language,
  codeText,
  children,
  ...rest
}: ComponentPropsWithoutRef<'pre'> & { language: string; codeText: string }) {
  const [copied, setCopied] = useState(false)

  const handleCopy = async () => {
    try {
      await navigator.clipboard.writeText(codeText)
      setCopied(true)
      setTimeout(() => setCopied(false), 1500)
    } catch {
      // 剪贴板不可用时静默失败，不影响阅读
    }
  }

  return (
    <div className="chat-md-code-block">
      <div className="chat-md-code-bar">
        <span className="chat-md-code-lang">{language || 'code'}</span>
        <button type="button" className="chat-md-copy-btn" onClick={handleCopy}>
          {copied ? <CheckOutlined /> : <CopyOutlined />}
          <span>{copied ? '已复制' : '复制'}</span>
        </button>
      </div>
      <pre {...rest}>{children}</pre>
    </div>
  )
}

/** 从代码块子元素中提取语言名与纯文本（rehype-highlight 会把语言写成 language-xxx） */
function extractCodeMeta(children: unknown): { language: string; codeText: string } {
  let language = ''
  let codeText = ''
  if (children && typeof children === 'object' && 'props' in (children as Record<string, unknown>)) {
    const childProps = (children as { props?: { className?: string; children?: unknown } }).props
    const className = childProps?.className ?? ''
    const match = className.match(/language-([\w-]+)/)
    if (match) language = match[1]
    codeText = extractText(childProps?.children)
  }
  return { language, codeText }
}

/** 递归提取 React 子节点中的纯文本（用于复制代码内容 / 解析图表 JSON） */
function extractText(node: unknown): string {
  if (node == null) return ''
  if (typeof node === 'string') return node
  if (Array.isArray(node)) return node.map(extractText).join('')
  if (typeof node === 'object' && 'props' in (node as Record<string, unknown>)) {
    return extractText((node as { props?: { children?: unknown } }).props?.children)
  }
  return ''
}

export default ChatMarkdown