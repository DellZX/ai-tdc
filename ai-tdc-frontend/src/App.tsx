import { App as AntApp, ConfigProvider } from 'antd'
import { Navigate, Route, Routes } from 'react-router-dom'
import { ProtectedRoute } from './components/ProtectedRoute'
import { theme } from './theme'
import LoginPage from './pages/login'
import BasicLayout from './layouts/BasicLayout'
import ChatPage from './pages/chat'
import KnowledgePage from './pages/knowledge'
import CapabilitiesPage from './pages/capabilities'
import SkillsPage from './pages/skills'
import WorkspacePage from './pages/workspace'
import DashboardPage from './pages/dashboard'
import AiMusicPage from './pages/ai-music'
import InnovationPage from './pages/innovation'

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
            <Route path="ai-music" element={<AiMusicPage />} />
            <Route path="innovation" element={<InnovationPage />} />
          </Route>
        </Routes>
      </AntApp>
    </ConfigProvider>
  )
}

export default App
