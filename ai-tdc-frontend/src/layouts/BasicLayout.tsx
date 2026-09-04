import { useState } from 'react'
import { Layout, Menu } from 'antd'
import { Outlet, useLocation, useNavigate } from 'react-router-dom'
import {
  MessageOutlined,
  FileSearchOutlined,
  ApiOutlined,
  TeamOutlined,
  DashboardOutlined,
  DatabaseOutlined,
  CustomerServiceOutlined,
  BulbOutlined,
} from '@ant-design/icons'
import './BasicLayout.css'

const { Sider, Content } = Layout

const menuItems = [
  { key: '/dashboard', icon: <DashboardOutlined />, label: '工作台' },
  { key: '/chat', icon: <MessageOutlined />, label: '对话' },
  { key: '/ai-music', icon: <CustomerServiceOutlined />, label: 'AI 音乐' },
  { key: '/knowledge', icon: <FileSearchOutlined />, label: '知识库' },
  { key: '/workspace', icon: <DatabaseOutlined />, label: '数据沙箱' },
  { key: '/capabilities', icon: <ApiOutlined />, label: 'TDC 能力' },
  { key: '/skills', icon: <TeamOutlined />, label: 'Skill 社区' },
  { key: '/innovation', icon: <BulbOutlined />, label: '创新中心' },
]

function BasicLayout() {
  const location = useLocation()
  const navigate = useNavigate()
  const [collapsed, setCollapsed] = useState(false)

  const firstSegment = location.pathname.split('/')[1] || 'chat'
  const selectedKey = `/${firstSegment}`

  return (
    <Layout className="app-layout" hasSider>
      <Sider
        width={220}
        breakpoint="lg"
        collapsedWidth="0"
        collapsible
        collapsed={collapsed}
        onCollapse={(value) => setCollapsed(value)}
        theme="light"
        className="app-sider"
        trigger={null}
      >
        <div className="sider-inner">
          <div className="sider-header">
            <div className="logo">
              <img src="/logo-84-30.svg" alt="AI-TDC" className="logo-mark" />
              <span className="logo-text">AI-TDC</span>
            </div>
          </div>

          <nav className="sider-nav" aria-label="主导航">
            <Menu
              theme="light"
              mode="inline"
              selectedKeys={[selectedKey]}
              items={menuItems}
              onClick={({ key }) => navigate(key)}
              className="sider-menu"
            />
          </nav>
        </div>
      </Sider>

      <Layout className="app-main">
        <Content className="app-content">
          <div className="page-wrapper anim-fade-in">
            <Outlet />
          </div>
        </Content>
      </Layout>
    </Layout>
  )
}

export default BasicLayout
