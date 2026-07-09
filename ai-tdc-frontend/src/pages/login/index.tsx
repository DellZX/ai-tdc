import { useState } from 'react'
import { Button, Card, Form, Input, Select, Typography, message } from 'antd'
import { MailOutlined, LockOutlined } from '@ant-design/icons'
import { useNavigate } from 'react-router-dom'
import './login.css'

const { Title, Text } = Typography

const EMAIL_SUFFIXES = [
  { value: '@taihe.com', label: '@taihe.com' },
  { value: '@lovinc.com', label: '@lovinc.com' },
  { value: '@ob-i.net', label: '@ob-i.net' },
]

function LoginPage() {
  const navigate = useNavigate()
  const [form] = Form.useForm()
  const [loading, setLoading] = useState(false)
  const [countdown, setCountdown] = useState(0)
  const [suffix, setSuffix] = useState('@taihe.com')

  const startCountdown = () => {
    setCountdown(60)
    const timer = setInterval(() => {
      setCountdown((prev) => {
        if (prev <= 1) {
          clearInterval(timer)
          return 0
        }
        return prev - 1
      })
    }, 1000)
  }

  const handleGetCaptcha = async () => {
    try {
      const email = form.getFieldValue('email')
      if (!email) {
        message.warning('请先输入邮箱前缀')
        return
      }
      const fullEmail = `${email}${suffix}`
      // TODO: 调用后端发送验证码接口
      console.log('send captcha to', fullEmail)
      message.success('验证码已发送')
      startCountdown()
    } catch {
      message.error('发送验证码失败')
    }
  }

  const handleSubmit = async (values: { email: string; captcha: string }) => {
    setLoading(true)
    try {
      const fullEmail = `${values.email}${suffix}`
      // TODO: 调用后端登录接口
      console.log('login with', fullEmail, values.captcha)
      localStorage.setItem('token', 'mock-token')
      message.success('登录成功')
      navigate('/')
    } catch {
      message.error('登录失败,请检查验证码')
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="login-page">
      <Card className="login-card anim-fade-in-scale">
        <div className="login-header">
          <div className="login-logo" />
          <Title level={3} className="login-title">AI-TDC</Title>
          <Text className="login-subtitle">智能数据助手</Text>
        </div>

        <Form form={form} onFinish={handleSubmit} className="login-form">
          <Form.Item
            name="email"
            rules={[{ required: true, message: '请输入邮箱前缀' }]}
          >
            <Input
              prefix={<MailOutlined className="login-input-icon" />}
              placeholder="邮箱前缀"
              size="large"
              addonAfter={
                <Select
                  value={suffix}
                  onChange={setSuffix}
                  options={EMAIL_SUFFIXES}
                  variant="borderless"
                  popupMatchSelectWidth={false}
                  className="login-suffix-select"
                />
              }
              className="login-input"
            />
          </Form.Item>

          <Form.Item
            name="captcha"
            rules={[{ required: true, message: '请输入验证码' }]}
          >
            <Input
              prefix={<LockOutlined className="login-input-icon" />}
              placeholder="验证码"
              size="large"
              suffix={
                <Button
                  type="link"
                  size="small"
                  disabled={countdown > 0}
                  onClick={handleGetCaptcha}
                  className="login-captcha-btn"
                >
                  {countdown > 0 ? `${countdown}s 后重试` : '获取验证码'}
                </Button>
              }
              className="login-input"
            />
          </Form.Item>

          <Button
            type="primary"
            htmlType="submit"
            size="large"
            loading={loading}
            block
            className="login-submit-btn press"
          >
            登录
          </Button>
        </Form>

        <div className="login-footer">
          <Text type="secondary">与 TDC 账号体系打通,邮箱验证码登录</Text>
        </div>
      </Card>
    </div>
  )
}

export default LoginPage
