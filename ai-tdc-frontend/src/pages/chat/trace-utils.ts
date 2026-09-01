/** 工具名格式化：去掉 tdc_ 前缀、下划线转空格、首字母大写（轨迹面板与消息卡片共用） */
export function formatToolName(name: string): string {
  if (!name) return ''
  return name
    .replace(/^tdc_/, '')
    .replace(/_/g, ' ')
    .replace(/\b\w/g, (s) => s.toUpperCase())
}
