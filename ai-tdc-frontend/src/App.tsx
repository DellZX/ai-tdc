import { ConfigProvider } from 'antd'
import { Navigate, Route, Routes } from 'react-router-dom'
import BasicLayout from './layouts/BasicLayout'
import ChatPage from './pages/chat'
import AgentPage from './pages/agent'
import MusicPage from './pages/music'
import KnowledgePage from './pages/knowledge'
import CapabilitiesPage from './pages/capabilities'
import SkillsPage from './pages/skills'

const theme = {
  token: {
    colorPrimary: '#4f46e5',
    colorBgLayout: '#f7f8fa',
    colorTextBase: '#111215',
    colorBorder: 'rgba(0,0,0,0.06)',
    borderRadius: 8,
    fontFamily:
      "'SF Pro Display', 'Inter Tight', -apple-system, BlinkMacSystemFont, 'Segoe UI', 'PingFang SC', 'Microsoft YaHei', 'Noto Sans SC', sans-serif",
    fontSize: 14,
  },
  components: {
    Layout: {
      siderBg: '#0b0d12',
      headerBg: '#ffffff',
      headerHeight: 56,
      bodyBg: '#f7f8fa',
    },
    Menu: {
      darkItemBg: 'transparent',
      darkSubMenuItemBg: 'transparent',
      darkItemSelectedBg: 'rgba(255,255,255,0.08)',
      darkItemHoverBg: 'rgba(255,255,255,0.04)',
      itemBorderRadius: 6,
      itemMarginInline: 6,
      itemHeight: 34,
    },
    Card: {
      borderRadiusLG: 12,
      colorBorderSecondary: 'rgba(0,0,0,0.06)',
    },
    Button: {
      borderRadius: 8,
      controlHeight: 34,
    },
    Input: {
      borderRadius: 8,
      controlHeight: 36,
      colorBorder: 'rgba(0,0,0,0.09)',
    },
    TextArea: {
      borderRadius: 8,
    },
    Table: {
      borderRadius: 8,
      headerBg: '#fafafa',
      rowHoverBg: '#f7f8fa',
    },
    Tag: {
      borderRadiusSM: 4,
    },
  },
}

function App() {
  return (
    <ConfigProvider theme={theme}>
      <Routes>
        <Route path="/" element={<BasicLayout />}>
          <Route index element={<Navigate to="/chat" replace />} />
          <Route path="chat" element={<ChatPage />} />
          <Route path="agent" element={<AgentPage />} />
          <Route path="music" element={<MusicPage />} />
          <Route path="knowledge" element={<KnowledgePage />} />
          <Route path="capabilities" element={<CapabilitiesPage />} />
          <Route path="skills" element={<SkillsPage />} />
        </Route>
      </Routes>
    </ConfigProvider>
  )
}

export default App
