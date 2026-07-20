import type { ReactNode } from 'react'
import { App as AntApp, ConfigProvider } from 'antd'
import { Navigate, Route, Routes } from 'react-router-dom'
import LoginPage from './pages/login'
import BasicLayout from './layouts/BasicLayout'
import ChatPage from './pages/chat'
import KnowledgePage from './pages/knowledge'
import CapabilitiesPage from './pages/capabilities'
import SkillsPage from './pages/skills'
import WorkspacePage from './pages/workspace'
import DashboardPage from './pages/dashboard'

/**
 * 路由级认证守卫。
 * 未登录（localStorage 无 token）时直接跳转 /login，不渲染任何页面内容。
 */
function ProtectedRoute({ children }: { children: ReactNode }) {
  const token = localStorage.getItem('token')
  if (!token) {
    return <Navigate to="/login" replace />
  }
  return <>{children}</>
}

const theme = {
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
    TextArea: {
      borderRadius: 6,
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

function App() {
  return (
    <ConfigProvider theme={theme}>
      <AntApp>
        <Routes>
          <Route path="/login" element={<LoginPage />} />
          <Route path="/" element={<ProtectedRoute><BasicLayout /></ProtectedRoute>}>
            <Route index element={<Navigate to="/dashboard" replace />} />
            <Route path="dashboard" element={<DashboardPage />} />
            <Route path="chat" element={<ChatPage />} />
            <Route path="knowledge" element={<KnowledgePage />} />
            <Route path="capabilities" element={<CapabilitiesPage />} />
            <Route path="skills" element={<SkillsPage />} />
            <Route path="workspace" element={<WorkspacePage />} />
          </Route>
        </Routes>
      </AntApp>
    </ConfigProvider>
  )
}

export default App
