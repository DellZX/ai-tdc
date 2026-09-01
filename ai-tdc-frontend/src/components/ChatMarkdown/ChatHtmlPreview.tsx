import { useRef, useState } from 'react'
import { Drawer, Empty } from 'antd'
import { CodeOutlined, ExpandOutlined, WarningOutlined } from '@ant-design/icons'

interface ChatHtmlPreviewProps {
  /** AI 输出的完整 HTML 字符串 */
  html: string
}

/**
 * 聊天消息内的 HTML 预览组件。
 * 支持 AI 输出的 ```html-preview 代码块：在正文中以一张轻量 card 呈现，
 * 点击卡片弹出 Drawer，在 iframe 中全屏渲染 HTML。
 *
 * 安全说明：HTML 在 <iframe sandbox> 中渲染，禁 allow-same-origin，
 * 脚本运行于隔离 origin，无法访问父页面 localStorage / cookie / DOM。
 */
export function ChatHtmlPreview({ html }: ChatHtmlPreviewProps) {
  const [open, setOpen] = useState(false)
  // srcDoc 用累计计数强制刷新：同一 HTML 多次打开也能重新加载
  const [nonce, setNonce] = useState(0)
  const iframeRef = useRef<HTMLIFrameElement>(null)

  // 打包 srcdoc：补全基础 document 结构，避免只有片段时样式错乱
  const fullHtml = wrapHtml(html)

  const handleOpen = () => {
    // 打开时自增 nonce 触发 iframe 重载
    setNonce((n) => n + 1)
    setOpen(true)
  }

  return (
    <>
      <button type="button" className="chat-md-html-card" onClick={handleOpen}>
        <span className="chat-md-html-card-icon">
          <CodeOutlined />
        </span>
        <span className="chat-md-html-card-main">
          <span className="chat-md-html-card-title">HTML 预览</span>
          <span className="chat-md-html-card-desc">这是一段可直接渲染的 HTML 内容</span>
        </span>
        <span className="chat-md-html-card-action">
          <ExpandOutlined />
          <span>点击预览</span>
        </span>
      </button>

      <Drawer
        title="HTML 预览"
        placement="right"
        width={720}
        open={open}
        onClose={() => setOpen(false)}
        className="chat-md-html-drawer"
      >
        <div className="chat-md-html-guard">
          <WarningOutlined />
          <span>内容由 AI 生成，已在隔离沙箱中渲染，请勿输入敏感信息。</span>
        </div>
        {html.trim() ? (
          <iframe
            key={nonce}
            ref={iframeRef}
            title="HTML 预览"
            className="chat-md-html-frame"
            srcDoc={fullHtml}
            // 隔离沙箱：禁 allow-same-origin，脚本无法读写父页面数据
            sandbox="allow-scripts allow-popups"
          />
        ) : (
          <Empty description="没有可预览的 HTML 内容" />
        )}
      </Drawer>
    </>
  )
}

/** 用基础 document 骨架包裹片段，保证 iframe 内样式、比例正常 */
function wrapHtml(raw: string): string {
  const trimmed = raw.trim()
  // 已是完整文档（含 <html>)则原样返回
  if (/^<!doctype\s+html/i.test(trimmed) || /<html[\s>]/i.test(trimmed)) {
    return trimmed
  }
  return `<!doctype html>\n<html lang="zh-CN">\n<head>\n<meta charset="utf-8" />\n<meta name="viewport" content="width=device-width, initial-scale=1" />\n<style>\nhtml, body { margin: 0; padding: 12px; }\n</style>\n</head>\n<body>\n${trimmed}\n</body>\n</html>`
}

export default ChatHtmlPreview