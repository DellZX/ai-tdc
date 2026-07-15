import { useState } from 'react'
import { Alert, Button, Form, Input, Select, Typography } from 'antd'
import { MailOutlined, SafetyOutlined } from '@ant-design/icons'
import { useNavigate } from 'react-router-dom'
import { sendCaptcha, login } from '../../services/auth'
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
  const [captchaLoading, setCaptchaLoading] = useState(false)
  const [countdown, setCountdown] = useState(0)
  const [suffix, setSuffix] = useState('@taihe.com')
  const [loginError, setLoginError] = useState('')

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
    const email = form.getFieldValue('email')
    if (!email) {
      setLoginError('请先输入邮箱前缀')
      return
    }
    setLoginError('')
    const fullEmail = `${email}${suffix}`
    setCaptchaLoading(true)
    try {
      await sendCaptcha(fullEmail)
      startCountdown()
    } catch (err) {
      const errData = (err as { response?: { data?: { message?: string } } })?.response?.data
      const status = (err as { response?: { status?: number } })?.response?.status
      if (status === 429) {
        setLoginError('获取验证码过于频繁,请稍后重试')
      } else if (status === 503) {
        setLoginError('TDC 后端服务不可达,请稍后重试')
      } else {
        setLoginError(errData?.message || '发送验证码失败,请检查邮箱是否正确')
      }
    } finally {
      setCaptchaLoading(false)
    }
  }

  const handleSubmit = async (values: { email: string; captcha: string }) => {
    setLoading(true)
    setLoginError('')
    try {
      const fullEmail = `${values.email}${suffix}`
      const result = await login(fullEmail, values.captcha)
      localStorage.setItem('token', result.accessToken)
      navigate('/')
    } catch (err) {
      const errData = (err as { response?: { data?: { message?: string } } })?.response?.data
      setLoginError(errData?.message || '登录失败,请检查验证码是否正确')
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="login-page">
      <div className="login-content">
        <div className="login-header">
          <img src="/logo-small-red.png" alt="AI-TDC" className="login-logo" />
          <Title level={4} className="login-title">AI-TDC</Title>
          <Text className="login-subtitle">智能数据助手</Text>
        </div>

        {loginError && (
          <Alert
            message={loginError}
            type="error"
            showIcon
            closable
            onClose={() => setLoginError('')}
            style={{ marginBottom: 16, textAlign: 'left' }}
          />
        )}

        <Form form={form} onFinish={handleSubmit} className="login-form" size="large">
          <Form.Item
            name="email"
            rules={[{ required: true, message: '请输入邮箱前缀' }]}
          >
            <Input
              prefix={<MailOutlined className="login-input-icon" />}
              placeholder="邮箱前缀"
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
              prefix={<SafetyOutlined className="login-input-icon" />}
              placeholder="验证码"
              suffix={
                <Button
                  type="link"
                  size="small"
                  loading={captchaLoading}
                  disabled={countdown > 0 || captchaLoading}
                  onClick={handleGetCaptcha}
                  className="login-captcha-btn"
                >
                  {countdown > 0 ? `${countdown}s` : '获取验证码'}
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
            className="login-submit-btn"
          >
            登录
          </Button>
        </Form>

        <div className="login-footer">
          <Text>与 TDC 账号体系打通,邮箱验证码登录</Text>
        </div>
      </div>
    </div>
  )
}

export default LoginPage
