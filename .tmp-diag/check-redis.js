// 查询 ai-tdc 本地 Redis 中的 token-email key
const net = require('net');

function sendCmd(sock, cmd) {
  return new Promise((resolve, reject) => {
    let buf = '';
    const onData = (d) => { buf += d.toString(); };
    sock.on('data', onData);
    sock.write(cmd, (err) => {
      if (err) { sock.off('data', onData); reject(err); }
    });
    setTimeout(() => {
      sock.off('data', onData);
      resolve(buf);
    }, 1500);
  });
}

(async () => {
  const sock = net.connect(6379, '192.168.11.128');
  await new Promise((r) => sock.once('connect', r));

  await sendCmd(sock, 'AUTH REDACTED_REDIS_PASSWORD\r\n');
  const token = process.argv[2] || 'b09b8da60c544f9da53a5247cb7ccd86';
  const get = await sendCmd(sock, `GET ai-tdc:token-email:${token}\r\n`);
  console.log('GET token-email =>', get.trim());
  const keys = await sendCmd(sock, 'KEYS ai-tdc:token-email:*\r\n');
  console.log('KEYS =>', keys.trim());
  const tok = await sendCmd(sock, `GET center_data:token:${token}\r\n`);
  console.log('GET center_data:token =>', tok.trim());
  sock.end();
})();
