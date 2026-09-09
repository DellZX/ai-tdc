import { App as AntApp, ConfigProvider } from 'antd'
import { Navigate, Route, Routes } from 'react-router-dom'
import { ProtectedRoute } from './components/ProtectedRoute'
import { theme } from './theme'
import LoginPage from './pages/login'
import BasicLayout from './layouts/BasicLayout'
import ChatPage from './pages/chat'
import KnowledgePage from './pages/knowledge'
import SkillsPage from './pages/skills'
import InnovationPage from './pages/innovation'
import ReflectionPage from './pages/reflection'

function App() {
  return (
    <ConfigProvider theme={theme}>
      <AntApp>
        <Routes>
          <Route path="/login" element={<LoginPage />} />
          <Route path="/" element={<ProtectedRoute><BasicLayout /></ProtectedRoute>}>
            <Route index element={<Navigate to="/chat" replace />} />
            <Route path="chat" element={<ChatPage />} />
            <Route path="knowledge" element={<KnowledgePage />} />
            <Route path="skills" element={<SkillsPage />} />
            <Route path="innovation" element={<InnovationPage />} />
            <Route path="reflection" element={<ReflectionPage />} />
          </Route>
        </Routes>
      </AntApp>
    </ConfigProvider>
  )
}

export default App
