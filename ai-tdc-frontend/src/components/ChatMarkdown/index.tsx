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

/**
 * 解析 echarts 代码块为 option 对象。
 * 模型输出不一定都是严格 JSON：可能混入 JS 箭头函数（如 valueFormatter: v => ...）、
 * 注释、尾逗号。先严格 JSON.parse，失败后净化重试；仍失败返回 null 回退代码块。
 */
function parseEchartsOption(code: string): Record<string, unknown> | null {
  const asObject = (v: unknown): Record<string, unknown> | null =>
    v && typeof v === 'object' && !Array.isArray(v) ? (v as Record<string, unknown>) : null

  const text = code.trim()

  try {
    return asObject(JSON.parse(text))
  } catch {
    /* 走宽松净化重试 */
  }

  // 剥离 JS 函数 → 去注释 → 去尾逗号，再重试一次
  const cleaned = stripJsFunctions(text)
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/(^|[^:"'\\\w])\/\/[^\n]*/g, '$1')
    .replace(/,(\s*[}\]])/g, '$1')

  try {
    return asObject(JSON.parse(cleaned))
  } catch {
    return null
  }
}

/** 把文本里的 JS 函数表达式（箭头函数 / function 声明）整体替换为 null，字符串内容原样保留 */
function stripJsFunctions(text: string): string {
  let out = ''
  let i = 0

  while (i < text.length) {
    const ch = text[i]

    // 字符串字面量整体拷贝，内部不做任何处理
    if (ch === '"' || ch === "'") {
      const end = skipString(text, i)
      out += text.slice(i, end)
      i = end
      continue
    }

    // 箭头函数：回退吃掉参数（v 或 (a, b)），表达式体替换为 null
    if (ch === '=' && text[i + 1] === '>') {
      out = out.replace(/[\s]*([A-Za-z_$][\w$]*|\([^)]*\))[\s]*$/, '')
      out += 'null'
      i = skipExpression(text, i + 2)
      continue
    }

    // function 声明：跳过函数名、(参数)、{函数体}，替换为 null
    if (/^function[\s\w$]*\(/.test(text.slice(i, i + 60))) {
      let j = i + 8
      const name = /^\s*[\w$]+/.exec(text.slice(j))
      if (name) j += name[0].length
      while (j < text.length && text[j] !== '(') j++
      if (text[j] === '(') j = skipPaired(text, j)
      while (j < text.length && /\s/.test(text[j])) j++
      if (text[j] === '{') j = skipPaired(text, j)
      out += 'null'
      i = j
      continue
    }

    out += ch
    i++
  }

  return out
}

/** 从 pos 开始跳过表达式（箭头函数右侧），停在深度归零的 , } ] 处 */
function skipExpression(text: string, pos: number): number {
  let depth = 0

  while (pos < text.length) {
    const ch = text[pos]

    if (ch === '"' || ch === "'") {
      pos = skipString(text, pos)
      continue
    }

    if (ch === '(' || ch === '[' || ch === '{') depth++
    else if (ch === ')' || ch === ']' || ch === '}') {
      if (depth === 0) break
      depth--
    } else if (ch === ',' && depth === 0) break

    pos++
  }

  return pos
}

/** 从 text[pos]（应为 ( [ { 之一）跳到配对结束符之后，正确处理字符串与转义 */
function skipPaired(text: string, pos: number): number {
  const pairs: Record<string, string> = { '(': ')', '[': ']', '{': '}' }
  const open = text[pos]
  const close = pairs[open]
  let depth = 0
  let i = pos

  while (i < text.length) {
    const ch = text[i]

    if (ch === '"' || ch === "'") {
      i = skipString(text, i)
      continue
    }

    if (ch === open) depth++
    else if (ch === close) {
      depth--
      if (depth === 0) return i + 1
    }

    i++
  }

  return i
}

/** 跳过字符串字面量，返回结束引号之后的位置（处理 \ 转义） */
function skipString(text: string, start: number): number {
  const quote = text[start]
  let i = start + 1

  while (i < text.length) {
    if (text[i] === '\\') {
      i += 2
      continue
    }
    if (text[i] === quote) return i + 1
    i++
  }

  return i
}

/** 代码块分发：根据围栏语言决定渲染方式，兜底为带复制功能的普通代码块 */
function BlockCode(props: ComponentPropsWithoutRef<'pre'>) {
  const { children, ...rest } = props
  const { language, codeText } = extractCodeMeta(children)

  // 数据图表：`echarts` + 可解析 option → 渲染真实图表；解析失败则回退代码块，内容不丢失
  if (language === 'echarts') {
    const parsed = parseEchartsOption(codeText)
    if (parsed) {
      return <ChatEChart option={parsed as EChartsOption} />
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