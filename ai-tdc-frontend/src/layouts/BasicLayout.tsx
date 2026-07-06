import { Layout, Menu } from 'antd'
import { Outlet, useLocation, useNavigate } from 'react-router-dom'
import {
  CustomerServiceOutlined,
  MessageOutlined,
  RobotOutlined,
  ToolOutlined,
  FileSearchOutlined,
} from '@ant-design/icons'

const { Sider, Header, Content } = Layout

const menuItems = [
  { key: '/chat', icon: <MessageOutlined />, label: '对话' },
  { key: '/agent', icon: <RobotOutlined />, label: '智能体' },
  { key: '/music', icon: <CustomerServiceOutlined />, label: 'AI音乐' },
  { key: '/rag', icon: <FileSearchOutlined />, label: '知识库' },
  { key: '/mcp', icon: <ToolOutlined />, label: 'MCP管理' },
]

function BasicLayout() {
  const location = useLocation()
  const navigate = useNavigate()

  const firstSegment = location.pathname.split('/')[1] || 'chat'
  const selectedKey = `/${firstSegment}`

  return (
    <Layout style={{ minHeight: '100vh' }}>
      <Sider breakpoint="lg" collapsedWidth="0" theme="dark">
        <div
          style={{
            height: 56,
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            color: '#fff',
            fontSize: 18,
            fontWeight: 600,
            letterSpacing: 1,
          }}
        >
          AI-TDC
        </div>
        <Menu
          theme="dark"
          mode="inline"
          selectedKeys={[selectedKey]}
          items={menuItems}
          onClick={({ key }) => navigate(key)}
        />
      </Sider>
      <Layout>
        <Header
          style={{
            background: '#fff',
            padding: '0 24px',
            display: 'flex',
            alignItems: 'center',
            boxShadow: '0 1px 4px rgba(0, 21, 41, 0.08)',
          }}
        >
          <h1 style={{ margin: 0, fontSize: 16, fontWeight: 600 }}>
            AI-TDC 智能音乐平台
          </h1>
        </Header>
        <Content style={{ margin: 24 }}>
          <Outlet />
        </Content>
      </Layout>
    </Layout>
  )
}

export default BasicLayout
