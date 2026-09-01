// 用原生 RESP 协议扫描本地 Redis 中 center-data 真实 token（验证码登录时写入的）
const net = require('net');

const HOST = '192.168.11.128';
const PORT = 6379;
const PASSWORD = 'REDACTED_REDIS_PASSWORD';

function sendCommand(sock, ...args) {
  let payload = `*${args.length}\r\n`;
  for (const arg of args) {
    const s = String(arg);
    payload += `$${Buffer.byteLength(s)}\r\n${s}\r\n`;
  }
  sock.write(payload);
}

const sock = net.createConnection({ host: HOST, port: PORT }, () => {
  sendCommand(sock, 'AUTH', PASSWORD);
});
let buffer = '';

sock.on('data', (chunk) => {
  buffer += chunk.toString();
  if (buffer.includes('+OK\r\n') && !sock.authed) {
    sock.authed = true;
    buffer = '';
    sendCommand(sock, 'SELECT', '0');
    setTimeout(() => sendCommand(sock, 'KEYS', 'center_data:token:*'), 200);
  }
  // 最后统一输出结果
  if (buffer.includes('*')) {
    clearTimeout(sock._t);
    sock._t = setTimeout(() => {
      console.log(buffer);
      sock.end();
    }, 500);
  }
});

sock.on('error', (e) => console.error('ERROR:', e.message));
setTimeout(() => { console.log('TIMEOUT:', buffer); sock.end(); }, 5000);
