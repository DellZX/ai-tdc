package com.aitdc.model.workflow;

import java.util.Map;

import org.bsc.langgraph4j.state.AgentState;
import org.bsc.langgraph4j.state.AgentStateFactory;

/**
 * AI 音乐工作流运行状态，基于 LangGraph4j AgentState。
 *
 * <p>持有音乐生成全流程的中间产物：
 * <ul>
 *   <li>prompt/lyrics/title/style/mode：用户输入参数</li>
 *   <li>generated_lyrics：LLM 生成的歌词（mode=auto 时）</li>
 *   <li>task_id：MiniMax 音乐生成任务 ID</li>
 *   <li>audio_url / song_name / song_id：任务成功后返回的音频信息</li>
 *   <li>result：最终组装结果</li>
 * </ul>
 *
 * @author ai-tdc
 * @date 2026-09-03
 */
public class MusicWorkflowState extends AgentState {

    public MusicWorkflowState(Map<String, Object> initData) {
        super(initData);
    }

    /** 生成参数 */
    public Map<String, Object> params() {
        return value("params", Map.of());
    }

    /** LLM 生成的歌词（mode=auto 时返回） */
    public String generatedLyrics() {
        return value("generated_lyrics", "");
    }

    /** MiniMax 音乐任务 ID */
    public String taskId() {
        return value("task_id", "");
    }

    /** 生成的音频 URL */
    public String audioUrl() {
        return value("audio_url", "");
    }

    /** 生成的歌曲名 */
    public String songName() {
        return value("song_name", "");
    }

    /** 最终组装结果（Markdown 文本） */
    public String result() {
        return value("result", "");
    }

    /**
     * 状态工厂，供 StateGraph 构造使用。
     */
    public static AgentStateFactory<MusicWorkflowState> factory() {
        return MusicWorkflowState::new;
    }
}