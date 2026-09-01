// 临时诊断脚本：用与 DynamicApiToolCallback 相同的 schema 形状生成 N 个工具，
// 直接请求 MiniMax，定位 500 unknown error 999 是工具数量问题还是个别 schema 问题
const API_KEY = 'sk-api-ZZOBH9_kP3w5L9t8JrSeJ9KUYxH59WtHRm9Lq7TNuIOzZckGgLJaCMdingb21lHYY808jISANrxjVMDW8RZ0BeIFpeEBHN437ZPxixZVrv_T-nT5hJLHDmw';
const URL = 'https://api.minimaxi.com/v1/chat/completions';

// 与后端 generateInputSchema 完全一致的 schema（带路径参数版本，最长那种）
function buildTool(i) {
  const withPath = i % 2 === 0;
  const schema = {
    type: 'object',
    additionalProperties: false,
    properties: {
      ...(withPath ? {
        pathParams: {
          type: 'object',
          description: '路径参数，URL 中 {xxx} 或 * 位置的值',
          additionalProperties: false,
          properties: { id: { type: 'string', description: '路径参数 id' } },
          required: ['id'],
        },
      } : {}),
      params: {
        type: 'object',
        description: '查询参数或请求体参数键值对，具体字段参见工具描述',
        additionalProperties: true,
      },
    },
    ...(withPath ? { required: ['pathParams'] } : {}),
  };
  return {
    type: 'function',
    function: {
      // 模拟后端命名：tdc_get_backend_xxx_yyy_i
      name: `tdc_get_backend_chart_query_${i}`,
      // padLen>0 时用长描述模拟真实工具的体积（后端 description 来自 DB，平均 3KB+）
      description: `查询榜单数据接口 ${i}。接口路径：/backend/chart/query/${i}，请求方法：GET。路径参数：id。调用时将查询/请求体参数以 JSON 对象放在 params 字段中传入，路径参数可放在 pathParams 字段或直接放在 params 中。` + '数据说明'.repeat(Math.ceil((global.padLen || 0) / 4)),
      parameters: schema,
    },
  };
}

async function testWithNTools(n) {
  const body = {
    model: 'abab6.5s-chat',
    messages: [{ role: 'user', content: 'hi' }],
    tools: Array.from({ length: n }, (_, i) => buildTool(i)),
  };
  const payload = JSON.stringify(body);
  const t0 = Date.now();
  try {
    const res = await fetch(URL, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${API_KEY}` },
      body: payload,
    });
    const text = await res.text();
    const sizeMB = (Buffer.byteLength(payload) / 1024 / 1024).toFixed(2);
    let summary = text.slice(0, 200);
    try {
      const j = JSON.parse(text);
      if (j.choices) summary = `OK content="${j.choices[0].message.content.slice(0, 30)}" base_resp=${j.base_resp?.status_code}`;
      else if (j.base_resp) summary = `ERR status=${j.base_resp.status_code} msg=${j.base_resp.status_msg}`;
    } catch { /* keep raw */ }
    console.log(`n=${String(n).padStart(4)} size=${sizeMB}MB http=${res.status} ${Date.now() - t0}ms -> ${summary}`);
  } catch (e) {
    console.log(`n=${n} FAILED: ${e.message}`);
  }
}

(async () => {
  // 用法: node test-tools.js <padLen> <n1> <n2> ...，padLen 为每个工具描述的填充字节数
  const [padLen, ...counts] = process.argv.slice(2).map(Number);
  global.padLen = padLen || 0;
  for (const n of counts) {
    await testWithNTools(n);
  }
})();
