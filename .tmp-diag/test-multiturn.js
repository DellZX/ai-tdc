// 诊断：MiniMax 多轮 function calling 对照实验
// 第1轮：用户提问 + 两个元工具 → 期望模型发起 search_tools 调用
// 第2轮：回传 assistant(tool_calls) + tool(结果) → 看模型能否正确发起第二个工具调用
const API_KEY = 'sk-api-ZZOBH9_kP3w5L9t8JrSeJ9KUYxH59WtHRm9Lq7TNuIOzZckGgLJaCMdingb21lHYY808jISANrxjVMDW8RZ0BeIFpeEBHN437ZPxixZVrv_T-nT5hJLHDmw';
const URL = 'https://api.minimaxi.com/v1/chat/completions';

const tools = [
  {
    type: 'function',
    function: {
      name: 'search_tools',
      description: '搜索当前用户可用的数据查询工具。回答任何数据相关问题前，先用本工具按业务关键词搜索（如：监控歌曲、侵权、榜单、播放量），再从结果中挑选最相关的工具，用 call_tool 调用。',
      parameters: {
        type: 'object',
        properties: {
          query: { type: 'string', description: '业务关键词' },
          limit: { type: 'integer', description: '返回条数，默认10' },
        },
        required: ['query'],
      },
    },
  },
  {
    type: 'function',
    function: {
      name: 'call_tool',
      description: '调用指定工具执行数据查询。name 必须是 search_tools 返回的工具名，禁止凭空猜测。查询参数放 params。',
      parameters: {
        type: 'object',
        properties: {
          name: { type: 'string', description: '工具名' },
          params: { type: 'object', description: '查询参数键值对' },
          pathParams: { type: 'object', description: '路径参数' },
        },
        required: ['name'],
      },
    },
  },
];

async function round(messages) {
  const model = process.argv[2] || 'abab6.5s-chat';
  const res = await fetch(URL, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${API_KEY}` },
    body: JSON.stringify({ model, messages, tools }),
  });
  return res.json();
}

(async () => {
  const sys = {
    role: 'system',
    content: '你是 AI-TDC 智能助手。你只有 search_tools 和 call_tool 两个工具，必须配合使用：先 search_tools 搜索，再用 call_tool 调用。两个工具都必须通过工具调用机制发起，绝对禁止在回复文本中书写 call_tool(...) 等伪代码。',
  };
  const user = { role: 'user', content: '帮我查看一下tdc中大石监控歌曲中采集到的排名前十的歌曲' };

  // 第 1 轮
  const r1 = await round([sys, user]);
  const msg1 = r1.choices[0].message;
  console.log('=== ROUND 1 ===');
  console.log('content:', JSON.stringify(msg1.content));
  console.log('tool_calls:', JSON.stringify(msg1.tool_calls));

  if (!msg1.tool_calls || !msg1.tool_calls.length) {
    console.log('模型第1轮未发起工具调用');
    return;
  }

  // 第 2 轮：回传 assistant.tool_calls + tool 结果（模拟 search_tools 命中 listMonitorTracks）
  const searchResult = JSON.stringify([
    {
      name: 'listMonitorTracks',
      type: 'static',
      params_schema: {
        type: 'object',
        properties: {
          pageNum: { type: 'integer', description: '页码，默认1' },
          pageSize: { type: 'integer', description: '每页条数，默认10，最大500' },
          keyword: { type: 'string', description: '关键词，歌曲名/歌手模糊搜索，可选' },
          monitorStatus: { type: 'boolean', description: '监控开关状态，可选' },
        },
      },
      description: '查询大咖追踪监控页分页列表（按歌曲维度）。用于查看监控中的歌曲列表。参数：page_num（页码）、page_size（每页条数）、keyword（歌曲名/歌手搜索）',
    },
  ]);
  const messages = [
    sys,
    user,
    { role: 'assistant', content: msg1.content || '', tool_calls: msg1.tool_calls },
    { role: 'tool', tool_call_id: msg1.tool_calls[0].id, content: searchResult },
  ];

  const r2 = await round(messages);
  const msg2 = r2.choices[0].message;
  console.log('=== ROUND 2 ===');
  console.log('content:', JSON.stringify(msg2.content));
  console.log('tool_calls:', JSON.stringify(msg2.tool_calls));
})();
