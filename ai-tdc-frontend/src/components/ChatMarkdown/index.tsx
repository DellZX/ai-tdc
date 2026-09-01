import { useState } from 'react'
import type { ComponentPropsWithoutRef } from 'react'
import ReactMarkdown from 'react-markdown'
import remarkGfm from 'remark-gfm'
import rehypeHighlight from 'rehype-highlight'
import { CheckOutlined, CopyOutlined } from '@ant-design/icons'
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
 *  - 标题 / 引用 / 有序无序列表 / 任务列表
 *  - 行内代码 / 加粗 / 斜体 / 删除线 / 链接
 */
export function ChatMarkdown({ source }: ChatMarkdownProps) {
  return (
    <div className="chat-md-body">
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
          // 代码块：右上角语言标签 + 复制按钮
          pre: (props: ComponentPropsWithoutRef<'pre'>) => (
            <CodeBlock {...props} />
          ),
          a: (props: ComponentPropsWithoutRef<'a'>) => (
            <a {...props} target="_blank" rel="noreferrer" />
          ),
        }}
      >
        {source}
      </ReactMarkdown>
    </div>
  )
}

/** 代码块包装：提取语言名展示，并提供复制按钮 */
function CodeBlock({ children, ...rest }: ComponentPropsWithoutRef<'pre'>) {
  const [copied, setCopied] = useState(false)

  // 从子元素 className 中提取语言名（rehype-highlight 会写成 language-xxx）
  let language = ''
  let codeText = ''
  const child: unknown = children
  if (child && typeof child === 'object' && 'props' in (child as Record<string, unknown>)) {
    const childProps = (child as { props?: { className?: string; children?: unknown } }).props
    const className = childProps?.className ?? ''
    const match = className.match(/language-([\w-]+)/)
    if (match) language = match[1]
    codeText = extractText(childProps?.children)
  }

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

/** 递归提取 React 子节点中的纯文本（用于复制代码内容） */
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
