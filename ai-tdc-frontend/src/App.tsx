import { Navigate, Route, Routes } from 'react-router-dom'
import BasicLayout from './layouts/BasicLayout'
import ChatPage from './pages/chat'
import AgentPage from './pages/agent'
import MusicPage from './pages/music'
import McpPage from './pages/mcp'
import RagPage from './pages/rag'

function App() {
  return (
    <Routes>
      <Route path="/" element={<BasicLayout />}>
        <Route index element={<Navigate to="/chat" replace />} />
        <Route path="chat" element={<ChatPage />} />
        <Route path="agent" element={<AgentPage />} />
        <Route path="music" element={<MusicPage />} />
        <Route path="rag" element={<RagPage />} />
        <Route path="mcp" element={<McpPage />} />
      </Route>
    </Routes>
  )
}

export default App
