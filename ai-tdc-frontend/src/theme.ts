import type { ThemeConfig } from 'antd'

/**
 * antd 全局主题配置。
 *
 * 颜色 token 与项目品牌色对齐(主色 #ee3f2f),
 * 组件级 token 用于细调 Layout / Menu / Card / Button / Input / Table 等显示。
 */
export const theme: ThemeConfig = {
  token: {
    colorPrimary: '#ee3f2f',
    colorBgLayout: '#f7f8fa',
    colorTextBase: '#262626',
    colorBorder: '#f0f0f0',
    borderRadius: 6,
    fontFamily:
      "-apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'PingFang SC', 'Microsoft YaHei', 'Noto Sans SC', sans-serif",
    fontSize: 14,
  },
  components: {
    Layout: {
      siderBg: '#ffffff',
      headerBg: '#ffffff',
      headerHeight: 56,
      bodyBg: '#f7f8fa',
    },
    Menu: {
      darkItemBg: 'transparent',
      darkSubMenuItemBg: 'transparent',
      darkItemSelectedBg: '#fff1f0',
      darkItemHoverBg: '#f5f5f5',
      itemBorderRadius: 4,
      itemMarginInline: 4,
      itemHeight: 40,
    },
    Card: {
      borderRadiusLG: 8,
      colorBorderSecondary: '#f0f0f0',
    },
    Button: {
      borderRadius: 6,
      controlHeight: 32,
    },
    Input: {
      borderRadius: 6,
      controlHeight: 36,
      colorBorder: '#d9d9d9',
    },
    Table: {
      borderRadius: 6,
      headerBg: '#fafafa',
      rowHoverBg: '#f7f8fa',
    },
    Tag: {
      borderRadiusSM: 4,
    },
  },
}

export default theme
