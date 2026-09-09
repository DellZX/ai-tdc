/** 工具名格式化：去掉 tdc_ 前缀、下划线转空格、首字母大写（轨迹面板与消息卡片共用） */
export function formatToolName(name: string): string {
  if (!name) return ''
  // 文档生成工具使用中文友好名，其余走通用规则
  const friendlyNames: Record<string, string> = {
    generateWordDocument: '生成 Word 文档',
    generateExcelDocument: '生成 Excel 表格',
    generatePdfDocument: '生成 PDF 文档',
  }
  if (friendlyNames[name]) return friendlyNames[name]
  return name
    .replace(/^tdc_/, '')
    .replace(/_/g, ' ')
    .replace(/\b\w/g, (s) => s.toUpperCase())
}
